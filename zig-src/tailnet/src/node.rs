use std::{
    collections::HashMap,
    net::{IpAddr, SocketAddr},
    os::fd::{FromRawFd, OwnedFd, RawFd},
    path::{Path, PathBuf},
    sync::{Arc, Condvar, Mutex, MutexGuard, OnceLock},
    time::Duration,
};

use tailscale::{AuthState, Config, Device, netstack::TcpStream};
use tokio::{runtime::Runtime, task::JoinHandle};

const AUTH_POLL_INTERVAL: Duration = Duration::from_secs(2);
const START_TIMEOUT: Duration = Duration::from_secs(30);
const CONNECT_TIMEOUT: Duration = Duration::from_secs(20);
const SHUTDOWN_TIMEOUT: Duration = Duration::from_secs(3);
const KEY_FILE: &str = "keys.json";
const AUTHORIZED_FILE: &str = "authorized";

#[derive(Clone, Copy, PartialEq, Eq)]
#[repr(i32)]
pub enum Phase {
    Stopped = 0,
    Starting = 1,
    NeedsLogin = 2,
    Running = 3,
    Failed = 4,
}

struct Shared {
    generation: u64,
    version: u64,
    phase: Phase,
    auth_url: Option<String>,
    error: Option<String>,
    self_ipv4: Option<String>,
    device: Option<Arc<Device>>,
    startup: Option<JoinHandle<()>>,
    signing_out: bool,
}

static SHARED: Mutex<Shared> = Mutex::new(Shared {
    generation: 0,
    version: 0,
    phase: Phase::Stopped,
    auth_url: None,
    error: None,
    self_ipv4: None,
    device: None,
    startup: None,
    signing_out: false,
});

static CHANGED: Condvar = Condvar::new();

fn runtime() -> &'static Runtime {
    static RUNTIME: OnceLock<Runtime> = OnceLock::new();
    RUNTIME.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .thread_name("chuchu-tailnet")
            .enable_all()
            .build()
            .expect("tailnet runtime")
    })
}

fn shared() -> MutexGuard<'static, Shared> {
    SHARED.lock().unwrap_or_else(|e| e.into_inner())
}

fn changed(mut s: MutexGuard<'static, Shared>) {
    s.version += 1;
    drop(s);
    CHANGED.notify_all();
}

pub struct Snapshot {
    pub phase: Phase,
    pub auth_url: Option<String>,
    pub error: Option<String>,
    pub self_ipv4: Option<String>,
}

pub fn snapshot() -> Snapshot {
    let s = shared();
    Snapshot {
        phase: s.phase,
        auth_url: s.auth_url.clone(),
        error: s.error.clone(),
        self_ipv4: s.self_ipv4.clone(),
    }
}

pub fn wait_change(seen: u64, timeout: Duration) -> u64 {
    let s = shared();
    let (s, _) = CHANGED
        .wait_timeout_while(s, timeout, |s| s.version == seen)
        .unwrap_or_else(|e| e.into_inner());
    s.version
}

pub fn signed_in(state_dir: &Path) -> bool {
    state_dir.join(AUTHORIZED_FILE).exists()
}

pub struct StartOptions {
    pub state_dir: PathBuf,
    pub hostname: String,
    pub auth_key: Option<String>,
}

pub fn start(options: StartOptions) {
    let mut s = shared();
    // A start during sign-out would bring the node back up on keys that are about to be deleted.
    if s.signing_out || matches!(s.phase, Phase::Starting | Phase::NeedsLogin | Phase::Running) {
        return;
    }
    s.generation += 1;
    s.phase = Phase::Starting;
    s.auth_url = None;
    s.error = None;
    s.self_ipv4 = None;
    let generation = s.generation;
    s.startup = Some(runtime().spawn(async move {
        if let Err(message) = run(generation, options).await {
            fail(generation, message);
        }
    }));
    changed(s);
    runtime().spawn(async move {
        tokio::time::sleep(START_TIMEOUT).await;
        let s = shared();
        if s.generation == generation && s.phase == Phase::Starting {
            drop(s);
            fail(generation, "Built-in tailnet took too long to connect".to_string());
        }
    });
}

/// Ends `generation` as Failed. The generation is bumped so a startup that is still waiting
/// (e.g. on sign-in after the start timeout) can't later publish Running; the startup task is
/// cancelled and its device shut down in the background, since `fail` may run on that task.
fn fail(generation: u64, message: String) {
    let (startup, device) = {
        let mut s = shared();
        if s.generation != generation {
            return;
        }
        s.generation += 1;
        s.phase = Phase::Failed;
        s.error = Some(message);
        s.auth_url = None;
        s.self_ipv4 = None;
        let taken = (s.startup.take(), s.device.take());
        changed(s);
        taken
    };
    runtime().spawn(teardown(startup, device));
}

async fn run(generation: u64, options: StartOptions) -> Result<(), String> {
    std::fs::create_dir_all(&options.state_dir).map_err(|e| format!("Could not create tailnet state: {e}"))?;
    let authorized_marker = options.state_dir.join(AUTHORIZED_FILE);
    let mut config = Config::default_with_key_file(options.state_dir.join(KEY_FILE))
        .await
        .map_err(|e| format!("Could not load tailnet keys: {e}"))?;
    config.requested_hostname = Some(options.hostname);
    config.client_name = Some("chuchu".to_string());

    let device = Arc::new(
        Device::new(&config, options.auth_key)
            .await
            .map_err(|e| format!("Could not start tailnet node: {e}"))?,
    );
    if !update(generation, |s| s.device = Some(device.clone())) {
        return Ok(());
    }

    loop {
        match device.is_authorized().await {
            Ok(AuthState::Authorized) => break,
            Ok(AuthState::NotAuthorized(url)) => {
                let _ = std::fs::remove_file(&authorized_marker);
                if !update(generation, |s| {
                    s.phase = Phase::NeedsLogin;
                    s.auth_url = Some(url.to_string());
                }) {
                    return Ok(());
                }
            }
            Err(e) => return Err(format!("Tailnet sign-in failed: {e}")),
        }
        tokio::time::sleep(AUTH_POLL_INTERVAL).await;
    }

    std::fs::write(&authorized_marker, b"").map_err(|e| format!("Could not save tailnet sign-in: {e}"))?;
    let ipv4 = device.ipv4_addr().await.ok().map(|ip| ip.to_string());
    update(generation, |s| {
        s.phase = Phase::Running;
        s.auth_url = None;
        s.self_ipv4 = ipv4;
    });
    Ok(())
}

fn update(generation: u64, apply: impl FnOnce(&mut Shared)) -> bool {
    let mut s = shared();
    if s.generation != generation {
        return false;
    }
    apply(&mut s);
    changed(s);
    true
}

pub fn stop() {
    let (startup, device) = {
        let mut s = shared();
        s.generation += 1;
        s.phase = Phase::Stopped;
        s.auth_url = None;
        s.error = None;
        s.self_ipv4 = None;
        let taken = (s.startup.take(), s.device.take());
        changed(s);
        taken
    };
    runtime().block_on(teardown(startup, device));
}

/// Cancels a startup task and shuts its device down once in-flight dials let go of it
/// (bounded by CONNECT_TIMEOUT, the longest a dial holds the device).
async fn teardown(startup: Option<JoinHandle<()>>, device: Option<Arc<Device>>) {
    if let Some(startup) = startup {
        startup.abort();
        let _ = startup.await;
    }
    let Some(mut device) = device else { return };
    let deadline = tokio::time::Instant::now() + CONNECT_TIMEOUT;
    loop {
        match Arc::try_unwrap(device) {
            Ok(device) => {
                device.shutdown(Some(SHUTDOWN_TIMEOUT)).await;
                return;
            }
            Err(shared) if tokio::time::Instant::now() < deadline => {
                device = shared;
                tokio::time::sleep(Duration::from_millis(50)).await;
            }
            Err(_) => return,
        }
    }
}

pub fn sign_out(state_dir: &Path) {
    shared().signing_out = true;
    stop();
    let _ = std::fs::remove_dir_all(state_dir);
    let mut s = shared();
    s.signing_out = false;
    changed(s);
}

fn running_device() -> Result<(Arc<Device>, u64), String> {
    let s = shared();
    if s.phase != Phase::Running {
        return Err("Tailnet is not connected".to_string());
    }
    let device = s.device.clone().ok_or_else(|| "Tailnet is not connected".to_string())?;
    Ok((device, s.generation))
}

pub fn route(host: &str) -> Option<IpAddr> {
    let (device, _) = running_device().ok()?;
    let host = host.to_string();
    runtime().block_on(async move {
        tokio::time::timeout(CONNECT_TIMEOUT, tailnet_address(&device, &host))
            .await
            .ok()
            .flatten()
    })
}

async fn tailnet_address(device: &Device, host: &str) -> Option<IpAddr> {
    if let Ok(ip) = host.parse::<IpAddr>() {
        let peers = device.peers_with_route(ip).await.ok()?;
        return (!peers.is_empty()).then_some(ip);
    }
    let node = device.peer_by_name(host).await.ok()??;
    Some(IpAddr::V4(node.tailnet_address.ipv4.addr()))
}

pub fn dial(ip: IpAddr, port: u16) -> Result<u64, String> {
    let (device, generation) = running_device()?;
    let stream = runtime().block_on(async move {
        tokio::time::timeout(CONNECT_TIMEOUT, device.tcp_connect(SocketAddr::new(ip, port)))
            .await
            .map_err(|_| format!("Timed out reaching {ip}:{port} over the tailnet"))?
            .map_err(|e| format!("Could not reach {ip}:{port} over the tailnet: {e}"))
    })?;
    if shared().generation != generation {
        return Err("Tailnet was disconnected".to_string());
    }
    let mut streams = pending();
    streams.next_id += 1;
    let id = streams.next_id;
    streams.by_id.insert(id, stream);
    Ok(id)
}

pub fn attach(id: u64, fd: RawFd) -> Result<(), String> {
    let socket = std::os::unix::net::UnixStream::from(unsafe { OwnedFd::from_raw_fd(fd) });
    let stream = pending()
        .by_id
        .remove(&id)
        .ok_or_else(|| "Tailnet stream is gone".to_string())?;
    socket.set_nonblocking(true).map_err(|e| format!("Tailnet relay failed: {e}"))?;
    let _guard = runtime().enter();
    let socket = tokio::net::UnixStream::from_std(socket).map_err(|e| format!("Tailnet relay failed: {e}"))?;
    runtime().spawn(async move {
        let (mut stream, mut socket) = (stream, socket);
        let _ = tokio::io::copy_bidirectional(&mut stream, &mut socket).await;
    });
    Ok(())
}

pub fn release(id: u64) {
    pending().by_id.remove(&id);
}

struct Pending {
    next_id: u64,
    by_id: HashMap<u64, TcpStream>,
}

fn pending() -> MutexGuard<'static, Pending> {
    static PENDING: OnceLock<Mutex<Pending>> = OnceLock::new();
    PENDING
        .get_or_init(|| Mutex::new(Pending { next_id: 0, by_id: HashMap::new() }))
        .lock()
        .unwrap_or_else(|e| e.into_inner())
}

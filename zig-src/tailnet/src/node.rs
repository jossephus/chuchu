use std::{
    collections::HashMap,
    net::{IpAddr, SocketAddr},
    os::fd::{FromRawFd, OwnedFd, RawFd},
    path::PathBuf,
    sync::{Arc, Mutex, OnceLock},
    time::Duration,
};

use tailscale::{AuthState, Config, Device, netstack::TcpStream};
use tokio::runtime::Runtime;

const AUTH_POLL_INTERVAL: Duration = Duration::from_secs(2);
const CONNECT_TIMEOUT: Duration = Duration::from_secs(20);
const SHUTDOWN_TIMEOUT: Duration = Duration::from_secs(3);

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
    phase: Phase,
    auth_url: Option<String>,
    error: Option<String>,
    self_ipv4: Option<String>,
    device: Option<Arc<Device>>,
}

static SHARED: Mutex<Shared> = Mutex::new(Shared {
    generation: 0,
    phase: Phase::Stopped,
    auth_url: None,
    error: None,
    self_ipv4: None,
    device: None,
});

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

fn shared() -> std::sync::MutexGuard<'static, Shared> {
    SHARED.lock().unwrap_or_else(|e| e.into_inner())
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

pub struct StartOptions {
    pub key_file: PathBuf,
    pub hostname: String,
    pub auth_key: Option<String>,
}

pub fn start(options: StartOptions) {
    let generation = {
        let mut s = shared();
        if matches!(s.phase, Phase::Starting | Phase::NeedsLogin | Phase::Running) {
            return;
        }
        s.generation += 1;
        s.phase = Phase::Starting;
        s.auth_url = None;
        s.error = None;
        s.self_ipv4 = None;
        s.generation
    };
    runtime().spawn(async move {
        if let Err(message) = run(generation, options).await {
            let mut s = shared();
            if s.generation == generation {
                s.phase = Phase::Failed;
                s.error = Some(message);
                s.device = None;
            }
        }
    });
}

async fn run(generation: u64, options: StartOptions) -> Result<(), String> {
    let mut config = Config::default_with_key_file(&options.key_file)
        .await
        .map_err(|e| format!("Could not load tailnet keys: {e}"))?;
    config.requested_hostname = Some(options.hostname);
    config.client_name = Some("chuchu".to_string());

    let device = Arc::new(
        Device::new(&config, options.auth_key)
            .await
            .map_err(|e| format!("Could not start tailnet node: {e}"))?,
    );
    if !publish_device(generation, &device) {
        return Ok(());
    }

    loop {
        match device.is_authorized().await {
            Ok(AuthState::Authorized) => break,
            Ok(AuthState::NotAuthorized(url)) => {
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

    let ipv4 = device.ipv4_addr().await.ok().map(|ip| ip.to_string());
    update(generation, |s| {
        s.phase = Phase::Running;
        s.auth_url = None;
        s.self_ipv4 = ipv4;
    });
    Ok(())
}

fn publish_device(generation: u64, device: &Arc<Device>) -> bool {
    update(generation, |s| s.device = Some(device.clone()))
}

fn update(generation: u64, apply: impl FnOnce(&mut Shared)) -> bool {
    let mut s = shared();
    if s.generation != generation {
        return false;
    }
    apply(&mut s);
    true
}

pub fn stop() {
    let device = {
        let mut s = shared();
        s.generation += 1;
        s.phase = Phase::Stopped;
        s.auth_url = None;
        s.error = None;
        s.self_ipv4 = None;
        s.device.take()
    };
    let Some(device) = device else { return };
    runtime().block_on(async move {
        if let Ok(device) = Arc::try_unwrap(device) {
            device.shutdown(Some(SHUTDOWN_TIMEOUT)).await;
        }
    });
}

fn running_device() -> Result<Arc<Device>, String> {
    let s = shared();
    if s.phase != Phase::Running {
        return Err("Tailnet is not connected".to_string());
    }
    s.device.clone().ok_or_else(|| "Tailnet is not connected".to_string())
}

pub fn lookup(host: &str) -> Option<IpAddr> {
    let device = running_device().ok()?;
    let host = host.to_string();
    runtime().block_on(async move {
        tokio::time::timeout(CONNECT_TIMEOUT, device.peer_by_name(&host))
            .await
            .ok()?
            .ok()?
            .map(|node| IpAddr::V4(node.tailnet_address.ipv4.addr()))
    })
}

pub fn dial(host: &str, port: u16) -> Result<u64, String> {
    let device = running_device()?;
    let host = host.to_string();
    let stream = runtime().block_on(async move { dial_stream(&device, &host, port).await })?;
    let mut streams = pending();
    streams.next_id += 1;
    let id = streams.next_id;
    streams.by_id.insert(id, stream);
    Ok(id)
}

pub fn attach(id: u64, fd: RawFd, tcp: bool) -> Result<(), String> {
    let socket = unsafe { OwnedFd::from_raw_fd(fd) };
    let stream = pending()
        .by_id
        .remove(&id)
        .ok_or_else(|| "Tailnet stream is gone".to_string())?;
    let _guard = runtime().enter();
    if tcp {
        let socket = std::net::TcpStream::from(socket);
        socket.set_nonblocking(true).map_err(|e| format!("Tailnet relay failed: {e}"))?;
        let _ = socket.set_nodelay(true);
        let socket = tokio::net::TcpStream::from_std(socket).map_err(|e| format!("Tailnet relay failed: {e}"))?;
        runtime().spawn(relay(stream, socket));
    } else {
        let socket = std::os::unix::net::UnixStream::from(socket);
        socket.set_nonblocking(true).map_err(|e| format!("Tailnet relay failed: {e}"))?;
        let socket = tokio::net::UnixStream::from_std(socket).map_err(|e| format!("Tailnet relay failed: {e}"))?;
        runtime().spawn(relay(stream, socket));
    }
    Ok(())
}

pub fn release(id: u64) {
    pending().by_id.remove(&id);
}

async fn relay<S>(mut stream: TcpStream, mut socket: S)
where
    S: tokio::io::AsyncRead + tokio::io::AsyncWrite + Unpin,
{
    let _ = tokio::io::copy_bidirectional(&mut stream, &mut socket).await;
}

struct Pending {
    next_id: u64,
    by_id: HashMap<u64, TcpStream>,
}

fn pending() -> std::sync::MutexGuard<'static, Pending> {
    static PENDING: OnceLock<Mutex<Pending>> = OnceLock::new();
    PENDING
        .get_or_init(|| Mutex::new(Pending { next_id: 0, by_id: HashMap::new() }))
        .lock()
        .unwrap_or_else(|e| e.into_inner())
}

async fn dial_stream(device: &Device, host: &str, port: u16) -> Result<TcpStream, String> {
    tokio::time::timeout(CONNECT_TIMEOUT, async {
        let ip = resolve(device, host).await?;
        device
            .tcp_connect(SocketAddr::new(ip, port))
            .await
            .map_err(|e| format!("Could not reach {host}:{port} over the tailnet: {e}"))
    })
    .await
    .map_err(|_| format!("Timed out reaching {host}:{port} over the tailnet"))?
}

async fn resolve(device: &Device, host: &str) -> Result<IpAddr, String> {
    if let Ok(ip) = host.parse::<IpAddr>() {
        return Ok(ip);
    }
    let node = device
        .peer_by_name(host)
        .await
        .map_err(|e| format!("Tailnet lookup for {host} failed: {e}"))?
        .ok_or_else(|| format!("No machine named {host} on the tailnet"))?;
    Ok(IpAddr::V4(node.tailnet_address.ipv4.addr()))
}

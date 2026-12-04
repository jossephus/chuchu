use std::{
    net::{IpAddr, SocketAddr},
    os::fd::{IntoRawFd, RawFd},
    path::PathBuf,
    sync::{Arc, Mutex, OnceLock},
    time::Duration,
};

use tailscale::{AuthState, Config, Device};
use tokio::runtime::Runtime;

use crate::log;

const AUTH_POLL_INTERVAL: Duration = Duration::from_secs(2);
const CONNECT_TIMEOUT: Duration = Duration::from_secs(20);
const SHUTDOWN_TIMEOUT: Duration = Duration::from_secs(3);
const PROXY_ACCEPT_TIMEOUT: Duration = Duration::from_secs(10);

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
            log::error(&message);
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

pub fn connect(host: &str, port: u16) -> Result<RawFd, String> {
    let device = running_device()?;
    let host = host.to_string();
    runtime().block_on(async move {
        let stream = dial(&device, &host, port).await?;
        relay_over_socketpair(stream)
    })
}

pub fn proxy(host: &str, port: u16, client_port: u16) -> Result<u16, String> {
    let device = running_device()?;
    let host = host.to_string();
    runtime().block_on(async move {
        let stream = dial(&device, &host, port).await?;
        let listener = tokio::net::TcpListener::bind((std::net::Ipv4Addr::LOCALHOST, 0))
            .await
            .map_err(|e| format!("Tailnet proxy failed: {e}"))?;
        let local_port = listener
            .local_addr()
            .map_err(|e| format!("Tailnet proxy failed: {e}"))?
            .port();
        tokio::spawn(async move {
            let accepted = tokio::time::timeout(PROXY_ACCEPT_TIMEOUT, async {
                loop {
                    match listener.accept().await {
                        Ok((socket, peer)) if peer.port() == client_port => return Some(socket),
                        Ok(_) => continue,
                        Err(_) => return None,
                    }
                }
            })
            .await;
            if let Ok(Some(mut socket)) = accepted {
                let _ = socket.set_nodelay(true);
                let mut stream = stream;
                let _ = tokio::io::copy_bidirectional(&mut stream, &mut socket).await;
            }
        });
        Ok(local_port)
    })
}

async fn dial(device: &Device, host: &str, port: u16) -> Result<tailscale::netstack::TcpStream, String> {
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

fn relay_over_socketpair(stream: tailscale::netstack::TcpStream) -> Result<RawFd, String> {
    let (local, relay) = std::os::unix::net::UnixStream::pair()
        .map_err(|e| format!("Tailnet relay socket failed: {e}"))?;
    relay
        .set_nonblocking(true)
        .map_err(|e| format!("Tailnet relay socket failed: {e}"))?;
    let mut relay = tokio::net::UnixStream::from_std(relay)
        .map_err(|e| format!("Tailnet relay socket failed: {e}"))?;
    tokio::spawn(async move {
        let mut stream = stream;
        let _ = tokio::io::copy_bidirectional(&mut stream, &mut relay).await;
    });
    Ok(local.into_raw_fd())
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

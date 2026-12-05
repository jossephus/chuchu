mod node;

use std::{
    ffi::{CStr, c_char, c_int},
    net::IpAddr,
    path::PathBuf,
    time::Duration,
};

unsafe fn read(text: *const c_char) -> Option<String> {
    if text.is_null() {
        return None;
    }
    Some(unsafe { CStr::from_ptr(text) }.to_string_lossy().into_owned())
}

unsafe fn write(text: Option<&str>, buf: *mut u8, cap: usize) -> usize {
    let Some(text) = text else { return 0 };
    if !buf.is_null() && cap > 0 {
        let len = text.len().min(cap);
        unsafe { std::ptr::copy_nonoverlapping(text.as_ptr(), buf, len) };
    }
    text.len()
}

unsafe fn write_error(message: &str, err: *mut u8, err_cap: usize, err_len: *mut usize) {
    let len = unsafe { write(Some(message), err, err_cap) };
    if !err_len.is_null() {
        unsafe { *err_len = len };
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn tailnet_rs_start(state_dir: *const c_char, hostname: *const c_char, auth_key: *const c_char) -> bool {
    let (Some(state_dir), Some(hostname)) = (unsafe { read(state_dir) }, unsafe { read(hostname) }) else {
        return false;
    };
    node::start(node::StartOptions {
        state_dir: PathBuf::from(state_dir),
        hostname,
        auth_key: unsafe { read(auth_key) }.filter(|key| !key.is_empty()),
    });
    true
}

#[unsafe(no_mangle)]
pub extern "C" fn tailnet_rs_stop() {
    node::stop();
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn tailnet_rs_sign_out(state_dir: *const c_char) {
    if let Some(state_dir) = unsafe { read(state_dir) } {
        node::sign_out(&PathBuf::from(state_dir));
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn tailnet_rs_signed_in(state_dir: *const c_char) -> bool {
    unsafe { read(state_dir) }.is_some_and(|dir| node::signed_in(&PathBuf::from(dir)))
}

#[unsafe(no_mangle)]
pub extern "C" fn tailnet_rs_wait_change(seen: u64, timeout_ms: u64) -> u64 {
    node::wait_change(seen, Duration::from_millis(timeout_ms))
}

#[unsafe(no_mangle)]
pub extern "C" fn tailnet_rs_phase() -> c_int {
    node::snapshot().phase as c_int
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn tailnet_rs_auth_url(buf: *mut u8, cap: usize) -> usize {
    unsafe { write(node::snapshot().auth_url.as_deref(), buf, cap) }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn tailnet_rs_error(buf: *mut u8, cap: usize) -> usize {
    unsafe { write(node::snapshot().error.as_deref(), buf, cap) }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn tailnet_rs_self_address(buf: *mut u8, cap: usize) -> usize {
    unsafe { write(node::snapshot().self_ipv4.as_deref(), buf, cap) }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn tailnet_rs_route(host: *const c_char, buf: *mut u8, cap: usize) -> usize {
    let address = unsafe { read(host) }.and_then(|host| node::route(&host)).map(|ip| ip.to_string());
    unsafe { write(address.as_deref(), buf, cap) }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn tailnet_rs_dial(ip: *const c_char, port: u16, err: *mut u8, err_cap: usize, err_len: *mut usize) -> u64 {
    let result = match unsafe { read(ip) }.and_then(|ip| ip.parse::<IpAddr>().ok()) {
        Some(ip) => node::dial(ip, port),
        None => Err("Invalid tailnet address".to_string()),
    };
    result.unwrap_or_else(|message| {
        unsafe { write_error(&message, err, err_cap, err_len) };
        0
    })
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn tailnet_rs_attach(id: u64, fd: c_int, err: *mut u8, err_cap: usize, err_len: *mut usize) -> bool {
    node::attach(id, fd)
        .map_err(|message| unsafe { write_error(&message, err, err_cap, err_len) })
        .is_ok()
}

#[unsafe(no_mangle)]
pub extern "C" fn tailnet_rs_release(id: u64) {
    node::release(id);
}

mod node;

use std::{
    ffi::{CStr, c_char, c_int},
    path::PathBuf,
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

#[unsafe(no_mangle)]
pub unsafe extern "C" fn tailnet_rs_start(key_file: *const c_char, hostname: *const c_char, auth_key: *const c_char) -> bool {
    let (Some(key_file), Some(hostname)) = (unsafe { read(key_file) }, unsafe { read(hostname) }) else {
        return false;
    };
    node::start(node::StartOptions {
        key_file: PathBuf::from(key_file),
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
pub unsafe extern "C" fn tailnet_rs_lookup(host: *const c_char, buf: *mut u8, cap: usize) -> usize {
    let address = unsafe { read(host) }.and_then(|host| node::lookup(&host)).map(|ip| ip.to_string());
    unsafe { write(address.as_deref(), buf, cap) }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn tailnet_rs_dial(host: *const c_char, port: u16, err: *mut u8, err_cap: usize, err_len: *mut usize) -> u64 {
    let result = match unsafe { read(host) } {
        Some(host) => node::dial(&host, port),
        None => Err("Invalid tailnet target".to_string()),
    };
    match result {
        Ok(id) => id,
        Err(message) => {
            let len = unsafe { write(Some(&message), err, err_cap) };
            if !err_len.is_null() {
                unsafe { *err_len = len };
            }
            0
        }
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn tailnet_rs_attach(id: u64, fd: c_int, tcp: bool, err: *mut u8, err_cap: usize, err_len: *mut usize) -> bool {
    match node::attach(id, fd, tcp) {
        Ok(()) => true,
        Err(message) => {
            let len = unsafe { write(Some(&message), err, err_cap) };
            if !err_len.is_null() {
                unsafe { *err_len = len };
            }
            false
        }
    }
}

#[unsafe(no_mangle)]
pub extern "C" fn tailnet_rs_release(id: u64) {
    node::release(id);
}

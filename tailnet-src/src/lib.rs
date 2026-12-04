mod log;
mod node;

use std::{
    ffi::{CStr, CString},
    path::PathBuf,
    ptr,
    sync::Mutex,
};

use jni_sys::{JNI_FALSE, JNI_TRUE, JNIEnv, jboolean, jint, jobject, jstring};

static LAST_CONNECT_ERROR: Mutex<Option<String>> = Mutex::new(None);

unsafe fn read_string(env: *mut JNIEnv, value: jstring) -> Option<String> {
    if value.is_null() {
        return None;
    }
    unsafe {
        let chars = ((**env).GetStringUTFChars?)(env, value, ptr::null_mut());
        if chars.is_null() {
            return None;
        }
        let owned = CStr::from_ptr(chars).to_string_lossy().into_owned();
        ((**env).ReleaseStringUTFChars?)(env, value, chars);
        Some(owned)
    }
}

unsafe fn new_string(env: *mut JNIEnv, value: Option<String>) -> jstring {
    let Some(value) = value else { return ptr::null_mut() };
    let Ok(text) = CString::new(value) else { return ptr::null_mut() };
    unsafe {
        match (**env).NewStringUTF {
            Some(new) => new(env, text.as_ptr()),
            None => ptr::null_mut(),
        }
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeStart(
    env: *mut JNIEnv,
    _this: jobject,
    key_file: jstring,
    hostname: jstring,
    auth_key: jstring,
) -> jboolean {
    let (Some(key_file), Some(hostname)) = (unsafe { read_string(env, key_file) }, unsafe { read_string(env, hostname) }) else {
        return JNI_FALSE;
    };
    let auth_key = unsafe { read_string(env, auth_key) }.filter(|k| !k.is_empty());
    log::info("starting tailnet node");
    node::start(node::StartOptions {
        key_file: PathBuf::from(key_file),
        hostname,
        auth_key,
    });
    JNI_TRUE
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeStop(
    _env: *mut JNIEnv,
    _this: jobject,
) {
    node::stop();
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativePhase(
    _env: *mut JNIEnv,
    _this: jobject,
) -> jint {
    node::snapshot().phase as jint
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeAuthUrl(
    env: *mut JNIEnv,
    _this: jobject,
) -> jstring {
    unsafe { new_string(env, node::snapshot().auth_url) }
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeError(
    env: *mut JNIEnv,
    _this: jobject,
) -> jstring {
    unsafe { new_string(env, node::snapshot().error) }
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeSelfAddress(
    env: *mut JNIEnv,
    _this: jobject,
) -> jstring {
    unsafe { new_string(env, node::snapshot().self_ipv4) }
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeConnect(
    env: *mut JNIEnv,
    _this: jobject,
    host: jstring,
    port: jint,
) -> jint {
    let result = match (unsafe { read_string(env, host) }, u16::try_from(port)) {
        (Some(host), Ok(port)) => node::connect(&host, port),
        _ => Err("Invalid tailnet target".to_string()),
    };
    record_connect_result(result)
}

fn record_connect_result(result: Result<i32, String>) -> jint {
    let mut last = LAST_CONNECT_ERROR.lock().unwrap_or_else(|e| e.into_inner());
    match result {
        Ok(value) => {
            *last = None;
            value
        }
        Err(message) => {
            log::error(&message);
            *last = Some(message);
            -1
        }
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeLookup(
    env: *mut JNIEnv,
    _this: jobject,
    host: jstring,
) -> jstring {
    let address = unsafe { read_string(env, host) }
        .and_then(|host| node::lookup(&host))
        .map(|ip| ip.to_string());
    unsafe { new_string(env, address) }
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeProxy(
    env: *mut JNIEnv,
    _this: jobject,
    host: jstring,
    port: jint,
    client_port: jint,
) -> jint {
    let result = match (
        unsafe { read_string(env, host) },
        u16::try_from(port),
        u16::try_from(client_port),
    ) {
        (Some(host), Ok(port), Ok(client_port)) => {
            node::proxy(&host, port, client_port).map(i32::from)
        }
        _ => Err("Invalid tailnet target".to_string()),
    };
    record_connect_result(result)
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeConnectError(
    env: *mut JNIEnv,
    _this: jobject,
) -> jstring {
    let message = LAST_CONNECT_ERROR.lock().unwrap_or_else(|e| e.into_inner()).clone();
    unsafe { new_string(env, message) }
}

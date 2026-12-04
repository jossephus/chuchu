use std::ffi::{CString, c_char, c_int};

const ANDROID_LOG_INFO: c_int = 4;
const ANDROID_LOG_ERROR: c_int = 6;

#[link(name = "log")]
unsafe extern "C" {
    fn __android_log_write(prio: c_int, tag: *const c_char, text: *const c_char) -> c_int;
}

fn write(prio: c_int, message: &str) {
    let Ok(text) = CString::new(message.replace('\0', " ")) else { return };
    unsafe {
        __android_log_write(prio, c"ChuchuTailnet".as_ptr(), text.as_ptr());
    }
}

pub fn info(message: &str) {
    write(ANDROID_LOG_INFO, message);
}

pub fn error(message: &str) {
    write(ANDROID_LOG_ERROR, message);
}

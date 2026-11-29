//! JNI bridge that hands the app Ghostty's `xterm-ghostty` terminfo source.
//!
//! Chuchu sends TERM=xterm-ghostty to SSH servers, but many servers don't ship that
//! entry, and shells then can't edit the command line (zsh prints a space on
//! Backspace). The app installs this source on such servers with `tic`. build.zig
//! encodes it from the pinned ghostty package, so it always matches the terminal
//! that interprets the output.

const std = @import("std");

const c = @import("c");
const ghostty_terminfo = @import("ghostty-terminfo");

/// Returns the terminfo source text.
export fn Java_com_jossephus_chuchu_service_ssh_NativeSshBridge_nativeGhosttyTerminfo(
    env: *c.JNIEnv,
    thiz: c.jobject,
) callconv(.c) c.jstring {
    _ = thiz;
    // @embedFile data is NUL-terminated, as NewStringUTF needs; the source is ASCII.
    return env.*.*.NewStringUTF.?(env, ghostty_terminfo.source.ptr);
}

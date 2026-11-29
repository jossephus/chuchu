//! Build-time tool: prints ghostty's xterm-ghostty terminfo source to stdout.
//! build.zig embeds the output in libchuchu_jni (see ghosttyTerminfoSource).

const std = @import("std");

const terminfo = @import("terminfo");

pub fn main(init: std.process.Init) !void {
    var buffer: [1024]u8 = undefined;
    var stdout_writer = std.Io.File.stdout().writerStreaming(init.io, &buffer);
    try terminfo.ghostty.encode(&stdout_writer.interface);
    try stdout_writer.end();
}

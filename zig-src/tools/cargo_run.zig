const std = @import("std");

pub fn main(init: std.process.Init) !void {
    const arena = init.arena.allocator();
    const io = init.io;
    const args = try init.minimal.args.toSlice(arena);
    if (args.len < 5) std.process.fatal("usage: cargo_run LIBC_FILE TARGET_DIR CRATE_DIR COMMAND...", .{});

    const cwd = std.Io.Dir.cwd();
    const libc_file = try cwd.realPathFileAlloc(io, args[1], arena);
    var target_dir = try cwd.createDirPathOpen(io, args[2], .{});
    defer target_dir.close(io);
    var target_path: [std.fs.max_path_bytes]u8 = undefined;
    const target_len = try target_dir.realPath(io, &target_path);

    try init.environ_map.put("ZIG_LIBC", libc_file);
    try init.environ_map.put("CARGO_TARGET_DIR", target_path[0..target_len]);

    var child = try std.process.spawn(io, .{
        .argv = args[4..],
        .cwd = .{ .path = args[3] },
        .environ_map = init.environ_map,
    });
    const term = try child.wait(io);
    if (!term.success()) std.process.fatal("{s} {f}", .{ args[4], term });
}

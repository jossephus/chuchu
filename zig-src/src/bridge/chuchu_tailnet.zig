const std = @import("std");

const c = @import("c");

const allocator = std.heap.c_allocator;
const LOG_TAG = "ChuchuTailnet";
const text_capacity = 1024;
const proxy_accept_timeout_ms = 10_000;

extern fn tailnet_rs_start(key_file: [*:0]const u8, hostname: [*:0]const u8, auth_key: ?[*:0]const u8) bool;
extern fn tailnet_rs_stop() void;
extern fn tailnet_rs_phase() c_int;
extern fn tailnet_rs_auth_url(buf: [*]u8, cap: usize) usize;
extern fn tailnet_rs_error(buf: [*]u8, cap: usize) usize;
extern fn tailnet_rs_self_address(buf: [*]u8, cap: usize) usize;
extern fn tailnet_rs_lookup(host: [*:0]const u8, buf: [*]u8, cap: usize) usize;
extern fn tailnet_rs_dial(host: [*:0]const u8, port: u16, err: [*]u8, err_cap: usize, err_len: *usize) u64;
extern fn tailnet_rs_attach(id: u64, fd: c_int, tcp: bool, err: [*]u8, err_cap: usize, err_len: *usize) bool;
extern fn tailnet_rs_release(id: u64) void;

const Text = struct {
    bytes: [text_capacity]u8 = undefined,
    len: usize = 0,

    fn slice(self: *const Text) []const u8 {
        return self.bytes[0..@min(self.len, self.bytes.len)];
    }

    fn set(self: *Text, comptime fmt: []const u8, args: anytype) void {
        const written = std.fmt.bufPrint(&self.bytes, fmt, args) catch &self.bytes;
        self.len = written.len;
    }
};

const Proxy = struct {
    listen_fd: c_int,
    stream_id: u64,
    client_port: u16,
};

export fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeAvailable(env: *c.JNIEnv, thiz: c.jobject) callconv(.c) c.jboolean {
    _ = env;
    _ = thiz;
    return c.JNI_TRUE;
}

export fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeStart(env: *c.JNIEnv, thiz: c.jobject, key_file: c.jstring, hostname: c.jstring, auth_key: c.jstring) callconv(.c) c.jboolean {
    _ = thiz;
    const key_file_z = dupJavaString(env, key_file) orelse return c.JNI_FALSE;
    defer allocator.free(key_file_z);
    const hostname_z = dupJavaString(env, hostname) orelse return c.JNI_FALSE;
    defer allocator.free(hostname_z);
    const auth_key_z = dupJavaString(env, auth_key);
    defer if (auth_key_z) |key| allocator.free(key);
    log(4, "starting tailnet node", .{});
    const started = tailnet_rs_start(key_file_z.ptr, hostname_z.ptr, if (auth_key_z) |key| key.ptr else null);
    return if (started) c.JNI_TRUE else c.JNI_FALSE;
}

export fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeStop(env: *c.JNIEnv, thiz: c.jobject) callconv(.c) void {
    _ = env;
    _ = thiz;
    tailnet_rs_stop();
}

export fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativePhase(env: *c.JNIEnv, thiz: c.jobject) callconv(.c) c.jint {
    _ = env;
    _ = thiz;
    return tailnet_rs_phase();
}

export fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeAuthUrl(env: *c.JNIEnv, thiz: c.jobject) callconv(.c) c.jstring {
    _ = thiz;
    var text: Text = .{};
    text.len = tailnet_rs_auth_url(&text.bytes, text.bytes.len);
    return newJavaString(env, text.slice());
}

export fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeError(env: *c.JNIEnv, thiz: c.jobject) callconv(.c) c.jstring {
    _ = thiz;
    var text: Text = .{};
    text.len = tailnet_rs_error(&text.bytes, text.bytes.len);
    return newJavaString(env, text.slice());
}

export fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeSelfAddress(env: *c.JNIEnv, thiz: c.jobject) callconv(.c) c.jstring {
    _ = thiz;
    var text: Text = .{};
    text.len = tailnet_rs_self_address(&text.bytes, text.bytes.len);
    return newJavaString(env, text.slice());
}

export fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeLookup(env: *c.JNIEnv, thiz: c.jobject, host: c.jstring) callconv(.c) c.jstring {
    _ = thiz;
    const host_z = dupJavaString(env, host) orelse return null;
    defer allocator.free(host_z);
    var text: Text = .{};
    text.len = tailnet_rs_lookup(host_z.ptr, &text.bytes, text.bytes.len);
    return newJavaString(env, text.slice());
}

export fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeConnect(env: *c.JNIEnv, thiz: c.jobject, host: c.jstring, port: c.jint) callconv(.c) c.jint {
    _ = thiz;
    var err: Text = .{};
    const fd = connectOverSocketPair(env, host, port, &err) orelse {
        throwIoException(env, err.slice());
        return -1;
    };
    return fd;
}

export fn Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeProxy(env: *c.JNIEnv, thiz: c.jobject, host: c.jstring, port: c.jint, client_port: c.jint) callconv(.c) c.jint {
    _ = thiz;
    var err: Text = .{};
    const proxy_port = startProxy(env, host, port, client_port, &err) orelse {
        throwIoException(env, err.slice());
        return -1;
    };
    return proxy_port;
}

fn dial(env: *c.JNIEnv, host: c.jstring, port: c.jint, err: *Text) ?u64 {
    const target_port = std.math.cast(u16, port) orelse {
        err.set("Invalid tailnet port {}", .{port});
        return null;
    };
    const host_z = dupJavaString(env, host) orelse {
        err.set("Invalid tailnet host", .{});
        return null;
    };
    defer allocator.free(host_z);
    const id = tailnet_rs_dial(host_z.ptr, target_port, &err.bytes, err.bytes.len, &err.len);
    return if (id == 0) null else id;
}

fn connectOverSocketPair(env: *c.JNIEnv, host: c.jstring, port: c.jint, err: *Text) ?c_int {
    const id = dial(env, host, port, err) orelse return null;
    var fds: [2]c_int = .{ -1, -1 };
    if (c.socketpair(c.AF_UNIX, c.SOCK_STREAM, 0, &fds) != 0) {
        tailnet_rs_release(id);
        err.set("Tailnet relay socketpair failed errno={}", .{c.__errno().*});
        return null;
    }
    if (!tailnet_rs_attach(id, fds[1], false, &err.bytes, err.bytes.len, &err.len)) {
        _ = c.close(fds[0]);
        return null;
    }
    return fds[0];
}

fn startProxy(env: *c.JNIEnv, host: c.jstring, port: c.jint, client_port: c.jint, err: *Text) ?c_int {
    const expected_port = std.math.cast(u16, client_port) orelse {
        err.set("Invalid tailnet client port {}", .{client_port});
        return null;
    };
    const id = dial(env, host, port, err) orelse return null;
    const listener = listenOnLoopback(err) orelse {
        tailnet_rs_release(id);
        return null;
    };
    const proxy: Proxy = .{ .listen_fd = listener.fd, .stream_id = id, .client_port = expected_port };
    const thread = std.Thread.spawn(.{ .stack_size = 64 * 1024 }, acceptClient, .{proxy}) catch |spawn_err| {
        _ = c.close(listener.fd);
        tailnet_rs_release(id);
        err.set("Tailnet proxy thread failed: {s}", .{@errorName(spawn_err)});
        return null;
    };
    thread.detach();
    return listener.port;
}

fn listenOnLoopback(err: *Text) ?struct { fd: c_int, port: u16 } {
    const fd = c.socket(c.AF_INET, c.SOCK_STREAM, 0);
    if (fd < 0) {
        err.set("Tailnet proxy socket failed errno={}", .{c.__errno().*});
        return null;
    }
    var address = loopbackAddress(0);
    var length: c.socklen_t = @sizeOf(c.struct_sockaddr_in);
    const ok = c.bind(fd, @ptrCast(&address), length) == 0 and
        c.listen(fd, 4) == 0 and
        c.getsockname(fd, @ptrCast(&address), &length) == 0;
    if (!ok) {
        err.set("Tailnet proxy listen failed errno={}", .{c.__errno().*});
        _ = c.close(fd);
        return null;
    }
    return .{ .fd = fd, .port = std.mem.bigToNative(u16, address.sin_port) };
}

fn loopbackAddress(port: u16) c.struct_sockaddr_in {
    var address = std.mem.zeroes(c.struct_sockaddr_in);
    address.sin_family = c.AF_INET;
    address.sin_port = std.mem.nativeToBig(u16, port);
    address.sin_addr.s_addr = std.mem.nativeToBig(u32, 0x7f00_0001);
    return address;
}

fn acceptClient(proxy: Proxy) void {
    defer _ = c.close(proxy.listen_fd);
    const client = acceptExpectedPeer(proxy) orelse {
        tailnet_rs_release(proxy.stream_id);
        log(6, "Tailnet proxy timed out waiting for its client", .{});
        return;
    };
    var err: Text = .{};
    if (!tailnet_rs_attach(proxy.stream_id, client, true, &err.bytes, err.bytes.len, &err.len)) {
        log(6, "{s}", .{err.slice()});
    }
}

fn acceptExpectedPeer(proxy: Proxy) ?c_int {
    const deadline = monotonicMs() + proxy_accept_timeout_ms;
    while (true) {
        const remaining = deadline - monotonicMs();
        if (remaining <= 0) return null;
        var poll_fd: c.struct_pollfd = .{ .fd = proxy.listen_fd, .events = c.POLLIN, .revents = 0 };
        const ready = c.poll(&poll_fd, 1, @intCast(remaining));
        if (ready < 0 and c.__errno().* == c.EINTR) continue;
        if (ready <= 0) return null;
        var peer = std.mem.zeroes(c.struct_sockaddr_in);
        var length: c.socklen_t = @sizeOf(c.struct_sockaddr_in);
        const client = c.accept(proxy.listen_fd, @ptrCast(&peer), &length);
        if (client < 0) continue;
        if (peer.sin_family == c.AF_INET and std.mem.bigToNative(u16, peer.sin_port) == proxy.client_port) return client;
        _ = c.close(client);
    }
}

fn monotonicMs() i64 {
    var now: c.struct_timespec = undefined;
    _ = c.clock_gettime(c.CLOCK_MONOTONIC, &now);
    return @as(i64, now.tv_sec) * 1000 + @divTrunc(@as(i64, now.tv_nsec), 1_000_000);
}

fn dupJavaString(env: *c.JNIEnv, value: c.jstring) ?[:0]u8 {
    if (value == null) return null;
    const chars = env.*.*.GetStringUTFChars.?(env, value, null);
    if (chars == null) return null;
    defer env.*.*.ReleaseStringUTFChars.?(env, value, chars);
    return allocator.dupeSentinel(u8, std.mem.span(chars), 0) catch null;
}

fn newJavaString(env: *c.JNIEnv, text: []const u8) c.jstring {
    if (text.len == 0) return null;
    const text_z = allocator.dupeSentinel(u8, text, 0) catch return null;
    defer allocator.free(text_z);
    return env.*.*.NewStringUTF.?(env, text_z.ptr);
}

fn throwIoException(env: *c.JNIEnv, message: []const u8) void {
    log(6, "{s}", .{message});
    const class = env.*.*.FindClass.?(env, "java/io/IOException");
    if (class == null) return;
    const message_z = allocator.dupeSentinel(u8, if (message.len == 0) "Tailnet connection failed" else message, 0) catch {
        _ = env.*.*.ThrowNew.?(env, class, "Tailnet connection failed");
        return;
    };
    defer allocator.free(message_z);
    _ = env.*.*.ThrowNew.?(env, class, message_z.ptr);
}

fn log(priority: c_int, comptime fmt: []const u8, args: anytype) void {
    var buf: [text_capacity]u8 = undefined;
    const line = std.fmt.bufPrint(&buf, fmt, args) catch return;
    _ = c.__android_log_print(priority, LOG_TAG, "%.*s", @as(c_int, @intCast(line.len)), line.ptr);
}

const std = @import("std");
const builtin = @import("builtin");
const ndk = @import("src/ndk.zig");
const Translator = @import("translate_c").Translator;

const default_build_targets: []const std.Target.Query = &.{
    .{ .cpu_arch = .aarch64, .os_tag = .linux, .abi = .android, .android_api_level = 24 },
    .{ .cpu_arch = .arm, .os_tag = .linux, .abi = .androideabi, .android_api_level = 24 },
    .{ .cpu_arch = .x86_64, .os_tag = .linux, .abi = .android, .android_api_level = 24 },
};

fn resolveBuildTargets(b: *std.Build) []const std.Target.Query {
    const maybe_target = b.option(
        []const u8,
        "target",
        "Android target triple (default: all supported ABIs)",
    ) orelse return default_build_targets;

    var query = std.Target.Query.parse(.{ .arch_os_abi = maybe_target }) catch |err| {
        std.debug.panic("invalid -Dtarget '{s}': {s}", .{ maybe_target, @errorName(err) });
    };
    if (query.android_api_level == null) query.android_api_level = 24;

    const targets = b.allocator.alloc(std.Target.Query, 1) catch @panic("OOM");
    targets[0] = query;
    return targets;
}

fn ndkPrebuiltTag() []const u8 {
    const os_part = switch (builtin.target.os.tag) {
        .macos => "darwin",
        .linux => "linux",
        .windows => "windows",
        else => @panic("Unsupported host OS for Android NDK prebuilt toolchain"),
    };

    // NDK only provides x86_64 prebuilt tools for macOS (works on Apple Silicon via Rosetta 2)
    const arch_part = switch (builtin.target.cpu.arch) {
        .x86_64 => "x86_64",
        .aarch64 => if (builtin.target.os.tag == .macos) "x86_64" else "aarch64",
        else => @panic("Unsupported host architecture for Android NDK prebuilt toolchain"),
    };

    return std.fmt.comptimePrint("{s}-{s}", .{ os_part, arch_part });
}

fn androidNdkRoot(b: *std.Build) ?[]const u8 {
    const option = b.option([]const u8, "android-ndk", "Android NDK root (default: $ANDROID_NDK_HOME, then $ANDROID_NDK_ROOT)");
    if (option) |path| {
        if (path.len > 0) return path;
    }
    b.graph.poisonCache();
    const env = &b.graph.environ_map;
    return env.get("ANDROID_NDK_HOME") orelse env.get("ANDROID_NDK_ROOT");
}

fn resolveNdkHome(b: *std.Build, ndk_root: []const u8) []const u8 {
    b.dependOnDirectoryContents(.{ .cwd_relative = ndk_root });
    const io = b.graph.io;
    const cwd = std.Io.Dir.cwd();

    const toolchains_path = b.pathJoin(&.{ ndk_root, "toolchains", "llvm" });
    cwd.access(io, toolchains_path, .{}) catch {
        var dir = cwd.openDir(io, ndk_root, .{ .iterate = true }) catch return ndk_root;
        defer dir.close(io);

        var iter = dir.iterate();
        while (iter.next(io) catch null) |entry| {
            if (entry.kind != .directory) continue;
            return b.pathJoin(&.{ ndk_root, entry.name });
        }
        return ndk_root;
    };

    return ndk_root;
}

fn translateBridgeHeaders(
    b: *std.Build,
    target: std.Build.ResolvedTarget,
    optimize: std.lang.Optimize,
    libc_file: std.Build.LazyPath,
    libssh2_include: std.Build.LazyPath,
) *std.Build.Module {
    const translator: Translator = .init(b.dependency("translate_c", .{}), .{
        .c_source_file = b.path("src/bridge/c.h"),
        .target = target,
        .optimize = if (optimize == .safe) .fast else optimize,
        .libc_file = libc_file,
    });
    translator.addIncludePath(b.path("src/bridge"));
    translator.addIncludePath(libssh2_include);
    translator.defineCMacro("BIONIC_IOCTL_NO_SIGNEDNESS_OVERLOAD", null);
    translator.mod.optimize = optimize;
    return translator.mod;
}

fn buildNativeLibrary(
    b: *std.Build,
    target: std.Build.ResolvedTarget,
    optimize: std.lang.Optimize,
    ndk_home: []const u8,
) *std.Build.Step.Compile {
    const ghostty_dep = b.dependency("ghostty", .{
        .target = target,
        .optimize = optimize,
        .simd = false,
    });
    const zigimg_dep = b.dependency("zigimg", .{
        .target = target,
        .optimize = optimize,
    });
    const mosh_dep = b.dependency("mosh", .{
        .target = target,
        .optimize = optimize,
    });

    const android_target = ndk.getAndroidTriple(target.result) catch {
        std.debug.panic("target must be Android", .{});
    };
    std.debug.assert(target.result.os.tag == .linux);
    const android_api_version: u32 = target.result.os.version_range.linux.android;

    const ndk_sysroot = b.pathJoin(&.{
        ndk_home,
        "toolchains",
        "llvm",
        "prebuilt",
        ndkPrebuiltTag(),
        "sysroot",
    });

    const libc_config = ndk.createLibC(
        b,
        android_target,
        android_api_version,
        ndk_sysroot,
    );

    const include_dir = b.pathJoin(&.{ ndk_sysroot, "usr", "include" });
    const target_include_dir = b.pathJoin(&.{ include_dir, android_target });

    // Build libssh2 (configured to use openssl-zig)
    const libssh2_dep = b.dependency("libssh2", .{
        .target = target,
        .optimize = optimize,
        .libc_file = libc_config,
        .@"android-ndk" = ndk_home,
    });

    const libssh2 = libssh2_dep.artifact("ssh2");

    // Get upstream libssh2 for include paths
    const libssh2_upstream = libssh2_dep.builder.dependency("libssh2_upstream", .{
        .target = target,
        .optimize = optimize,
    });

    const root_module = b.createModule(.{
        .root_source_file = b.path("src/bridge/zignal_png.zig"),
        .target = target,
        .optimize = optimize,
        .link_libc = true,
        .strip = true,
        .unwind_tables = .none,
        .omit_frame_pointer = true,
    });
    root_module.addIncludePath(b.path("src/bridge"));
    root_module.addIncludePath(libssh2_upstream.path("include"));
    root_module.addImport("c", translateBridgeHeaders(b, target, optimize, libc_config, libssh2_upstream.path("include")));
    root_module.addImport("ghostty-vt", ghostty_dep.module("ghostty-vt"));
    root_module.addImport("zigimg", zigimg_dep.module("zigimg"));

    root_module.addImport("mosh", mosh_dep.module("mosh"));

    const lib = b.addLibrary(.{
        .linkage = .dynamic,
        .name = "chuchu_jni",
        .root_module = root_module,
    });
    lib.link_function_sections = true;
    lib.link_data_sections = true;
    lib.link_gc_sections = true;
    lib.link_eh_frame_hdr = false;
    lib.lto = .thin;
    lib.use_llvm = true;
    root_module.strip = true;
    root_module.unwind_tables = .none;
    root_module.omit_frame_pointer = true;

    root_module.addIncludePath(.{ .cwd_relative = include_dir });
    root_module.addIncludePath(.{ .cwd_relative = target_include_dir });

    const api_dir = b.fmt("{d}", .{android_api_version});
    const lib_dir = b.pathJoin(&.{ ndk_sysroot, "usr", "lib", android_target, api_dir });
    root_module.addLibraryPath(.{ .cwd_relative = lib_dir });

    lib.setLibCFile(libc_config);
    root_module.linkLibrary(libssh2);
    root_module.linkSystemLibrary("log", .{});
    root_module.linkSystemLibrary("z", .{});
    lib.version_script = b.path("src/bridge/version-script.map");

    b.installArtifact(lib);
    return lib;
}

fn rustTriple(target: std.Target) []const u8 {
    return switch (target.cpu.arch) {
        .aarch64 => "aarch64-linux-android",
        .arm => "armv7-linux-androideabi",
        .x86_64 => "x86_64-linux-android",
        else => std.debug.panic("no Rust target for {s}", .{@tagName(target.cpu.arch)}),
    };
}

fn cargoEnvName(b: *std.Build, comptime prefix: []const u8, triple: []const u8) []const u8 {
    const name = b.fmt(prefix ++ "{s}", .{triple});
    for (name[prefix.len..]) |*char| {
        if (char.* == '-') char.* = '_';
    }
    return name;
}

const tailnet_jni_symbols = [_][]const u8{
    "Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeStart",
    "Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeStop",
    "Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativePhase",
    "Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeAuthUrl",
    "Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeError",
    "Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeSelfAddress",
    "Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeConnect",
    "Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeConnectError",
    "Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeLookup",
    "Java_com_jossephus_chuchu_service_tailnet_NativeTailnetBridge_nativeProxy",
};

fn zigCcTarget(b: *std.Build, target: std.Target) []const u8 {
    const triple = ndk.getAndroidTriple(target) catch unreachable;
    return b.fmt("{s}.{d}", .{ triple, target.os.version_range.linux.android });
}

fn linkTailnetLibrary(
    b: *std.Build,
    target: std.Build.ResolvedTarget,
    optimize: std.lang.Optimize,
    libc_file: std.Build.LazyPath,
    ndk_lib_dir: []const u8,
    unwind_archive: []const u8,
) *std.Build.Step.Compile {
    const rust_triple = rustTriple(target.result);
    const zig_cc = b.fmt("{s} cc -target {s}", .{ b.graph.zig_exe, zigCcTarget(b, target.result) });

    const cargo = b.addSystemCommand(&.{
        "sh",
        "-c",
        "libc=\"$1\"; shift; export ZIG_LIBC=\"$(cd \"$(dirname \"$libc\")\" && pwd)/$(basename \"$libc\")\"; exec \"$@\"",
        "sh",
    });
    cargo.addFileArg(libc_file);
    cargo.addArgs(&.{ "cargo", "rustc", "--release", "--locked", "--lib", "--crate-type", "staticlib", "--target", rust_triple });
    cargo.setCwd(b.path("../tailnet-src"));
    cargo.has_side_effects = true;
    cargo.setEnvironmentVariable("CRATE_CC_NO_DEFAULTS", "1");
    cargo.setEnvironmentVariable(cargoEnvName(b, "CC_", rust_triple), zig_cc);
    cargo.setEnvironmentVariable(cargoEnvName(b, "AR_", rust_triple), b.fmt("{s} ar", .{b.graph.zig_exe}));
    cargo.setEnvironmentVariable(
        cargoEnvName(b, "CFLAGS_", rust_triple),
        "-Os -fPIC -fno-sanitize=undefined -ffunction-sections -fdata-sections",
    );

    const archive = b.path(b.fmt("../tailnet-src/target/{s}/release/libchuchu_tailnet.a", .{rust_triple}));
    const module = b.createModule(.{
        .target = target,
        .optimize = optimize,
        .link_libc = true,
        .strip = true,
    });
    module.addObjectFile(archive);
    module.addObjectFile(.{ .cwd_relative = unwind_archive });
    module.addLibraryPath(.{ .cwd_relative = ndk_lib_dir });
    module.linkSystemLibrary("log", .{});
    module.linkSystemLibrary("dl", .{});
    module.linkSystemLibrary("m", .{});

    const lib = b.addLibrary(.{
        .linkage = .dynamic,
        .name = "chuchu_tailnet",
        .root_module = module,
    });
    lib.step.dependOn(&cargo.step);
    lib.setLibCFile(libc_file);
    lib.link_gc_sections = true;
    lib.version_script = b.path("src/bridge/tailnet-version-script.map");
    for (tailnet_jni_symbols) |symbol| lib.forceUndefinedSymbol(symbol);
    return lib;
}

fn ndkUnwindArchive(b: *std.Build, ndk_home: []const u8, target: std.Target) []const u8 {
    const clang_dir = b.pathJoin(&.{ ndk_home, "toolchains", "llvm", "prebuilt", ndkPrebuiltTag(), "lib", "clang" });
    const io = b.graph.io;
    var dir = std.Io.Dir.cwd().openDir(io, clang_dir, .{ .iterate = true }) catch |err| {
        std.debug.panic("cannot open {s}: {s}", .{ clang_dir, @errorName(err) });
    };
    defer dir.close(io);
    var iter = dir.iterate();
    const version = while (iter.next(io) catch null) |entry| {
        if (entry.kind == .directory) break b.graph.dupeString(entry.name);
    } else std.debug.panic("no clang runtime in {s}", .{clang_dir});
    const arch = switch (target.cpu.arch) {
        .aarch64 => "aarch64",
        .arm => "arm",
        .x86_64 => "x86_64",
        else => unreachable,
    };
    return b.pathJoin(&.{ clang_dir, version, "lib", "linux", arch, "libunwind.a" });
}

fn buildTailnetLibrary(
    b: *std.Build,
    target: std.Build.ResolvedTarget,
    optimize: std.lang.Optimize,
    ndk_home: []const u8,
) *std.Build.Step.Compile {
    const android_target = ndk.getAndroidTriple(target.result) catch unreachable;
    const api: u32 = target.result.os.version_range.linux.android;
    const ndk_sysroot = b.pathJoin(&.{ ndk_home, "toolchains", "llvm", "prebuilt", ndkPrebuiltTag(), "sysroot" });
    const libc_file = ndk.createLibC(b, android_target, api, ndk_sysroot);
    const lib_dir = b.pathJoin(&.{ ndk_sysroot, "usr", "lib", android_target, b.fmt("{d}", .{api}) });
    return linkTailnetLibrary(b, target, optimize, libc_file, lib_dir, ndkUnwindArchive(b, ndk_home, target.result));
}

pub fn build(b: *std.Build) void {
    const optimize = b.standardOptimizeOption(.{});
    const build_targets = resolveBuildTargets(b);
    const build_tailnet = b.option(bool, "tailnet", "Build the built-in tailnet library (default: true)") orelse true;
    const ndk_root = androidNdkRoot(b);

    const native_step = b.step("native", "Build native JNI library");
    const jni_step = b.step("jni", "Build native library and copy to jniLibs");

    if (ndk_root) |root| {
        const ndk_home = resolveNdkHome(b, root);

        for (build_targets) |target_query| {
            const resolved_target = b.resolveTargetQuery(target_query);
            const native_lib = buildNativeLibrary(b, resolved_target, optimize, ndk_home);
            native_step.dependOn(&native_lib.step);

            const abi_name = ndk.getOutputDir(resolved_target.result) catch unreachable;
            const update_jni_libs = b.addUpdateSourceFiles();
            jni_step.dependOn(&update_jni_libs.step);
            update_jni_libs.addCopyFileToSource(
                native_lib.getEmittedBin(),
                b.fmt("../android/app/src/main/jniLibs/{s}/libchuchu_jni.so", .{abi_name}),
            );

            if (build_tailnet) {
                const tailnet = buildTailnetLibrary(b, resolved_target, optimize, ndk_home);
                native_step.dependOn(&tailnet.step);
                update_jni_libs.addCopyFileToSource(
                    tailnet.getEmittedBin(),
                    b.fmt("../android/app/src/main/jniLibs/{s}/libchuchu_tailnet.so", .{abi_name}),
                );
            }
        }
    }

    // Test: try building openssl for aarch64 android
    const openssl_test_step = b.step("test-openssl", "Test building OpenSSL for Android aarch64");
    if (ndk_root) |root| {
        const test_target = b.resolveTargetQuery(.{
            .cpu_arch = .aarch64,
            .os_tag = .linux,
            .abi = .android,
            .android_api_level = 24,
        });
        const openssl_dep = b.dependency("openssl", .{
            .target = test_target,
            .optimize = .small,
            .@"android-ndk" = resolveNdkHome(b, root),
        });
        const crypto = openssl_dep.artifact("crypto");
        const ssl = openssl_dep.artifact("ssl");
        openssl_test_step.dependOn(&crypto.step);
        openssl_test_step.dependOn(&ssl.step);
    }

    const fmt_check = b.addFmt(.{ .paths = &.{ b.path("src"), b.path("build.zig"), b.path("build.zig.zon") } });
    const fmt_step = b.step("fmt", "Format Zig files");
    fmt_step.dependOn(&fmt_check.step);
}

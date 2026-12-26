<p align="center">
  <img src="./assets/logo.png" alt="Chuchu logo" width="48" height="48" />
</p>

<h1 align="center">Chuchu</h1>

<p align="center">
 A Modern, Better, Native Android SSH client powered by libghostty
</p>

<p align="center">
  <a href="https://github.com/jossephus/chuchu/releases/latest">Download Latest</a> ·
  <a href="https://github.com/jossephus/chuchu/releases/">ChangeLog</a> ·
</p>

---


<table align="center" cellpadding="10">
  <tr>
    <td><img src="./assets/sample-3.jpg" alt="Chuchu sample 3" height="420" /></td>
    <td><img src="./assets/sample-2.jpg" alt="Chuchu sample 2" height="420" /></td>
    <td><img src="./assets/sample-1.jpg" alt="Chuchu sample 1" height="420" /></td>
    <td><img src="./assets/sample-4.jpg" alt="Chuchu sample 4" height="420" /></td>
</table>

Chuchu is a native Android SSH client powered by libghostty, a terminal-first Compose UI, and has support for both standard SSH and Tailscale SSH workflows.

### Features 
- tailscale, ssh password + key authentication
- image display using libghostty's kitty image protocol support
- more than 400 themes from the official ghostty repository
- configurable accessory keys and custom terminal actions
- per-host post-connect actions that autorun a selected custom action after SSH/Mosh connects or reconnects
- encrypted local import/export backups for SSH keys and server profiles
- beautiful and working terminal renderer with fully working resize, scrollback, focus, modifier keys, mouse actions 

### Custom accessory characters

Open **Settings → terminal → accessory keys → customize**, enter a character in
**custom character**, choose **add character**, then **save**. For example, add a
backtick (`` ` ``) for a custom tmux prefix, or `?` for help shortcuts.

Each custom key sends one Unicode code point without appending Enter. Whitespace,
control characters, and multi-code-point sequences are not accepted; use the
existing Space and Enter keys when needed. Custom keys can be toggled in the
chooser and reordered by long-pressing and dragging their preview. Changes are
saved only when you choose **save**.

## Status

Chuchu is in active development. I am daily driving it and improving any issues i found in the way. Join the journey and report any bugs you find. And I welcome any contributions.


### Getting Started

Checkout our [releases](https://github.com/jossephus/chuchu/releases) and download the APK from there.

- **Stable:** the latest non-prerelease build
- **Nightly:** every push to `main` publishes a rolling prerelease at the [`nightly`](https://github.com/jossephus/chuchu/releases/tag/nightly) tag

I don't have a personal Play Store account right now (and I can't open one because of the payment limitation in my country, feel free to contact me if you want to publish it.)


## Stack

- Kotlin + Jetpack Compose for the Android app
- Zig for native build orchestration and JNI/native bridge code
- Ghostty VT for terminal emulation
- `libssh2` + `openssl` for the current native SSH path
- Room for local data storage


### Development - Prerequisites

If you have nix installed, the following three steps will get you started

1. nix develop - will set you up with everything you will need.
2. running 'make build' will build the native code needed 
3. running 'make app' will build the apk and install it in a connected device. 

If you don't have nix installed, you will need

1. setup tools
- Android Studio - This will set up the needed Android SDK, Android NDK and Java runtime (JDK 17+).
- Zig 0.17.0
2. build the native library

Set `ANDROID_NDK_HOME` or `ANDROID_NDK_ROOT`, then build the JNI library for Android arm64:

```sh
zig build jni -Dtarget=aarch64-linux-android
```

That copies `libchuchu_jni.so` into `app/src/main/jniLibs/arm64-v8a/`.

3. From android studio run 
```sh
./gradlew assembleDebug
```

For a manual debug APK, run the native build first, then assemble the app:

```sh
make build
cd android && ./gradlew assembleDebug
```

The APK should include `lib/arm64-v8a/libchuchu_jni.so`; without it native SSH/key generation will fail on device.

## Inspiration

I have been using [vvterm](https://github.com/vivy-company/vvterm) on iOS for the past few weeks and i really liked it.  This project came from my desire to have native ssh client but for android.

## Project Name
chuchu is one of my favorite characters from the amharic book [Yesinbit Kelemat](https://www.goodreads.com/book/show/30759971) [translated to colors of adios]. 

## Demo

<p align="center">
  <img src="./assets/chuchu_demo.gif" width="400" alt="Chuchu demo" />
</p>


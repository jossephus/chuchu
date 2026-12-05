package com.jossephus.chuchu.service.ssh

class NativeSshBridge {
    companion object {
        private val loadError: Throwable? =
            runCatching { System.loadLibrary("chuchu_jni") }.exceptionOrNull()
    }

    fun isLoaded(): Boolean = loadError == null

    fun nativeStatus(): String {
        return if (loadError == null) {
            "loaded"
        } else {
            val message = loadError.message?.takeIf { it.isNotBlank() } ?: "unknown"
            "not loaded (${loadError::class.simpleName}: $message)"
        }
    }

    external fun nativeCreateSession(): Long

    external fun nativeDestroySession(handle: Long)

    external fun nativeConnect(
        handle: Long,
        host: String,
        port: Int,
        username: String,
        ipv4Only: Boolean,
    ): Boolean

    external fun nativeConnectViaJump(
        handle: Long,
        jumpHandle: Long,
        host: String,
        port: Int,
        username: String,
    ): Boolean

    external fun nativeConnectFd(
        handle: Long,
        fd: Int,
        host: String,
        port: Int,
        username: String,
    ): Boolean

    external fun nativeGetLastError(handle: Long): String?

    external fun nativeAddPortForward(
        handle: Long,
        kind: Int,
        bindPort: Int,
        targetHost: String,
        targetPort: Int,
    ): Boolean

    external fun nativeStartPortForwarding(handle: Long): Boolean

    external fun nativeIsPortForwardingRunning(handle: Long): Boolean

    external fun nativeGetPeerAddress(handle: Long): String?

    external fun nativeGetHostKey(handle: Long): ByteArray?

    external fun nativeGetHostKeyAlgorithm(handle: Long): String?

    external fun nativeGetServerBanner(handle: Long): String?

    external fun nativeAuthenticateNone(handle: Long): Boolean

    external fun nativeAuthenticatePassword(handle: Long, password: String): Boolean

    external fun nativeAuthenticatePublicKeyMemory(
        handle: Long,
        publicKeyOpenSsh: String?,
        privateKeyPem: String,
        passphrase: String?,
    ): Boolean

    external fun nativeOpenShell(
        handle: Long,
        cols: Int,
        rows: Int,
        widthPx: Int,
        heightPx: Int,
        term: String,
    ): Boolean

    external fun nativeOpenExec(handle: Long, command: String): Boolean

    external fun nativeOpenExecPty(
        handle: Long,
        command: String,
        cols: Int,
        rows: Int,
        widthPx: Int,
        heightPx: Int,
        term: String,
    ): Boolean

    external fun nativeChannelEof(handle: Long): Boolean

    external fun nativeResize(
        handle: Long,
        cols: Int,
        rows: Int,
        widthPx: Int,
        heightPx: Int,
    ): Boolean

    external fun nativeIpcExchange(handle: Long, request: ByteArray): ByteArray?

    external fun nativeSftpInit(handle: Long): Boolean

    external fun nativeSftpListDirectory(handle: Long, path: String): Array<String>?

    external fun nativeSftpRealpath(handle: Long, path: String): String?

    external fun nativeSftpOpenWrite(handle: Long, path: String): Boolean

    external fun nativeSftpWriteChunk(handle: Long, data: ByteArray): Int

    external fun nativeSftpCloseWrite(handle: Long): Boolean

    external fun nativeSftpReadFile(handle: Long, path: String, maxBytes: Int): ByteArray?

    external fun nativeSftpDeleteFile(handle: Long, path: String): Boolean

    external fun nativeSftpDeleteDirectory(handle: Long, path: String): Boolean

    external fun nativeClose(handle: Long)

    external fun nativeGenerateEd25519Key(comment: String, passphrase: String?): Array<String>?

    external fun nativeDerivePublicKey(privateKeyPem: String): Array<String>?
}

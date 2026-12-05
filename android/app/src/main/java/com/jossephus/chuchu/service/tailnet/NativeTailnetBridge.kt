package com.jossephus.chuchu.service.tailnet

import java.io.IOException

class NativeTailnetBridge {
    companion object {
        private val available: Boolean =
            runCatching {
                System.loadLibrary("chuchu_jni")
                NativeTailnetBridge().nativeAvailable()
            }.getOrDefault(false)
    }

    fun isLoaded(): Boolean = available

    private external fun nativeAvailable(): Boolean

    external fun nativeStart(stateDir: String, hostname: String, authKey: String?): Boolean

    external fun nativeStop()

    external fun nativeSignOut(stateDir: String)

    external fun nativeSignedIn(stateDir: String): Boolean

    external fun nativeAwaitChange(seen: Long, timeoutMs: Long): Long

    external fun nativePhase(): Int

    external fun nativeAuthUrl(): String?

    external fun nativeError(): String?

    external fun nativeSelfAddress(): String?

    external fun nativeRoute(host: String): String?

    @Throws(IOException::class)
    external fun nativeConnect(ip: String, port: Int): Int

    @Throws(IOException::class)
    external fun nativeProxy(ip: String, port: Int, clientPort: Int): Int
}

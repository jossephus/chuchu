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

    external fun nativeStart(keyFile: String, hostname: String, authKey: String?): Boolean

    external fun nativeStop()

    external fun nativePhase(): Int

    external fun nativeAuthUrl(): String?

    external fun nativeError(): String?

    external fun nativeSelfAddress(): String?

    external fun nativeLookup(host: String): String?

    @Throws(IOException::class)
    external fun nativeConnect(host: String, port: Int): Int

    @Throws(IOException::class)
    external fun nativeProxy(host: String, port: Int, clientPort: Int): Int
}

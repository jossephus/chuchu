package com.jossephus.chuchu.service.tailnet

class NativeTailnetBridge {
    companion object {
        private val loadError: Throwable? =
            runCatching { System.loadLibrary("chuchu_tailnet") }.exceptionOrNull()
    }

    fun isLoaded(): Boolean = loadError == null

    external fun nativeStart(keyFile: String, hostname: String, authKey: String?): Boolean

    external fun nativeStop()

    external fun nativePhase(): Int

    external fun nativeAuthUrl(): String?

    external fun nativeError(): String?

    external fun nativeSelfAddress(): String?

    external fun nativeConnect(host: String, port: Int): Int

    external fun nativeLookup(host: String): String?

    external fun nativeProxy(host: String, port: Int, clientPort: Int): Int

    external fun nativeConnectError(): String?
}

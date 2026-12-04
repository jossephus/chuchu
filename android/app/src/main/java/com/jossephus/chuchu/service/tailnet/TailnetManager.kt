package com.jossephus.chuchu.service.tailnet

import android.content.Context
import android.os.Build
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class TailnetPhase { Stopped, Starting, NeedsLogin, Running, Failed }

data class TailnetState(
    val phase: TailnetPhase = TailnetPhase.Stopped,
    val authUrl: String? = null,
    val error: String? = null,
    val address: String? = null,
    val hostname: String = "",
    val signedIn: Boolean = false,
)

class TailnetManager private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val bridge = NativeTailnetBridge()
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val stateDir = File(appContext.filesDir, "tailnet")
    private val keyFile = File(stateDir, "keys.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null

    private val _state =
        MutableStateFlow(TailnetState(hostname = hostname(), signedIn = prefs.getBoolean(KEY_SIGNED_IN, false)))
    val state: StateFlow<TailnetState> = _state.asStateFlow()

    fun isAvailable(): Boolean = bridge.isLoaded()

    @Synchronized
    fun start() {
        if (!bridge.isLoaded()) {
            _state.value = _state.value.copy(phase = TailnetPhase.Failed, error = "Tailnet library unavailable")
            return
        }
        stateDir.mkdirs()
        bridge.nativeStart(keyFile.absolutePath, hostname(), null)
        startPolling()
    }

    @Synchronized
    fun stop() {
        pollJob?.cancel()
        pollJob = null
        if (bridge.isLoaded()) bridge.nativeStop()
        refresh()
    }

    @Synchronized
    fun signOut() {
        stop()
        keyFile.delete()
        prefs.edit().putBoolean(KEY_SIGNED_IN, false).apply()
        _state.value = TailnetState(hostname = hostname())
    }

    fun openSocket(host: String, port: Int): Int {
        check(bridge.isLoaded()) { "Built-in tailnet is unavailable on this device" }
        awaitRunning()
        val fd = bridge.nativeConnect(host, port)
        check(fd >= 0) { bridge.nativeConnectError() ?: "Could not reach $host:$port over the tailnet" }
        return fd
    }

    fun isRunning(): Boolean = bridge.isLoaded() && bridge.nativePhase() == TailnetPhase.Running.ordinal

    fun lookupAddress(host: String): String? = if (isRunning()) bridge.nativeLookup(host) else null

    fun openProxy(address: String, port: Int, clientPort: Int): Int {
        val proxyPort = bridge.nativeProxy(address, port, clientPort)
        if (proxyPort < 0) throw IOException(bridge.nativeConnectError() ?: "Could not reach $address:$port over the tailnet")
        return proxyPort
    }

    fun awaitRunning() {
        if (refresh().phase != TailnetPhase.Running) start()
        val deadline = System.currentTimeMillis() + START_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val current = refresh()
            when (current.phase) {
                TailnetPhase.Running -> return
                TailnetPhase.NeedsLogin ->
                    throw IllegalStateException("Sign in to the built-in tailnet in Settings first")
                TailnetPhase.Failed ->
                    throw IllegalStateException(current.error ?: "Built-in tailnet failed to start")
                TailnetPhase.Stopped, TailnetPhase.Starting -> Thread.sleep(POLL_INTERVAL_MS)
            }
        }
        throw IllegalStateException("Built-in tailnet took too long to connect")
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (isActive) {
                val current = refresh()
                if (current.phase == TailnetPhase.Stopped || current.phase == TailnetPhase.Failed) break
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun refresh(): TailnetState {
        val phase = TailnetPhase.entries.getOrElse(bridge.nativePhase()) { TailnetPhase.Failed }
        if (phase == TailnetPhase.Running && !prefs.getBoolean(KEY_SIGNED_IN, false)) {
            prefs.edit().putBoolean(KEY_SIGNED_IN, true).apply()
        }
        val next =
            TailnetState(
                phase = phase,
                authUrl = bridge.nativeAuthUrl(),
                error = bridge.nativeError(),
                address = bridge.nativeSelfAddress(),
                hostname = hostname(),
                signedIn = prefs.getBoolean(KEY_SIGNED_IN, false),
            )
        _state.value = next
        return next
    }

    private fun hostname(): String {
        val model = Build.MODEL.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        return if (model.isEmpty()) "chuchu" else "chuchu-$model"
    }

    companion object {
        private const val PREFS = "chuchu_tailnet"
        private const val KEY_SIGNED_IN = "signed_in"
        private const val POLL_INTERVAL_MS = 500L
        private const val START_TIMEOUT_MS = 30_000L

        @Volatile private var instance: TailnetManager? = null

        fun existing(): TailnetManager? = instance

        fun getInstance(context: Context): TailnetManager =
            instance ?: synchronized(this) {
                instance ?: TailnetManager(context).also { instance = it }
            }
    }
}

package com.jossephus.chuchu.plugins.rex

import com.jossephus.chuchu.plugin.api.HostNetwork
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.Dns
import okhttp3.OkHttpClient

/**
 * Servers are shared per address and reference-counted. One stays open briefly after
 * its last user leaves, so going from a pane back to the list (or the reverse) reuses
 * the connection instead of reconnecting.
 */
internal class RexServers(network: HostNetwork) {
    private class Entry(val server: RexServer) {
        var users = 0
        var closing: Job? = null
    }

    private val entries = mutableMapOf<String, Entry>()
    private val poolScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val http: OkHttpClient =
        OkHttpClient.Builder()
            .dns(
                object : Dns {
                    override fun lookup(hostname: String): List<InetAddress> = network.lookup(hostname)
                },
            )
            .socketFactory(network.socketFactory)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(30, TimeUnit.SECONDS)
            .build()

    @Synchronized
    fun acquire(endpoint: RexEndpoint): RexServer {
        val entry =
            entries[endpoint.url]?.takeUnless { it.server.isEnded }
                ?: Entry(RexServer(endpoint, http)).also { fresh ->
                    entries.remove(endpoint.url)?.server?.close()
                    entries[endpoint.url] = fresh
                }
        entry.closing?.cancel()
        entry.closing = null
        entry.users++
        return entry.server
    }

    @Synchronized
    fun release(server: RexServer) {
        val entry = entries[server.endpoint.url]?.takeIf { it.server === server } ?: return server.close()
        entry.users--
        if (entry.users > 0) return
        if (server.isEnded) {
            entries.remove(server.endpoint.url)
            server.close()
            return
        }
        entry.closing =
            poolScope.launch {
                delay(LINGER_MS)
                closeIfStillUnused(entry)
            }
    }

    suspend fun probeSessionCount(endpoint: RexEndpoint): Int {
        val control = RexControlConnection(http)
        try {
            control.open(endpoint)
            return control.call("server.status").optInt("session_count")
        } finally {
            control.close()
        }
    }

    @Synchronized
    private fun closeIfStillUnused(entry: Entry) {
        if (entry.users > 0 || entries[entry.server.endpoint.url] !== entry) return
        entries.remove(entry.server.endpoint.url)
        entry.server.close()
    }

    private companion object {
        const val LINGER_MS = 30_000L
    }
}

package com.jossephus.chuchu.service.tailnet

import com.jossephus.chuchu.plugin.api.HostNetwork
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.UnknownHostException
import javax.net.SocketFactory

object TailnetHostNetwork : HostNetwork {
    override fun lookup(hostname: String): List<InetAddress> {
        val manager = TailnetManager.existing() ?: return HostNetwork.System.lookup(hostname)
        tailnetLookup(manager, hostname)?.let { return it }
        try {
            return HostNetwork.System.lookup(hostname)
        } catch (e: UnknownHostException) {
            if (!manager.state.value.signedIn || manager.isRunning()) throw e
            try {
                manager.awaitRunning()
            } catch (start: IllegalStateException) {
                throw UnknownHostException("$hostname: ${start.message}")
            }
            return tailnetLookup(manager, hostname) ?: throw e
        }
    }

    override val socketFactory: SocketFactory = TailnetSocketFactory

    private fun tailnetLookup(manager: TailnetManager, hostname: String): List<InetAddress>? {
        val address = manager.lookupAddress(hostname) ?: return null
        return listOf(InetAddress.getByAddress(hostname, InetAddress.getByName(address).address))
    }
}

private object TailnetSocketFactory : SocketFactory() {
    override fun createSocket(): Socket = TailnetRoutedSocket()

    override fun createSocket(host: String, port: Int): Socket =
        TailnetRoutedSocket().apply { connect(InetSocketAddress(host, port)) }

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        TailnetRoutedSocket().apply {
            bind(InetSocketAddress(localHost, localPort))
            connect(InetSocketAddress(host, port))
        }

    override fun createSocket(host: InetAddress, port: Int): Socket =
        TailnetRoutedSocket().apply { connect(InetSocketAddress(host, port)) }

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
        TailnetRoutedSocket().apply {
            bind(InetSocketAddress(localAddress, localPort))
            connect(InetSocketAddress(address, port))
        }
}

private class TailnetRoutedSocket : Socket() {
    override fun connect(endpoint: SocketAddress?, timeout: Int) {
        val target = endpoint as? InetSocketAddress
        val address = target?.address
        val manager = TailnetManager.existing()
        if (address == null || manager == null || !isTailnetAddress(address) || !manager.isRunning()) {
            super.connect(endpoint, timeout)
            return
        }
        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        if (!isBound) bind(InetSocketAddress(loopback, 0))
        val proxyPort =
            try {
                manager.openProxy(address.hostAddress ?: throw IOException("Bad tailnet address"), target.port, localPort)
            } catch (e: IOException) {
                close()
                throw e
            }
        super.connect(InetSocketAddress(loopback, proxyPort), timeout)
    }

    private fun isTailnetAddress(address: InetAddress): Boolean {
        if (address !is Inet4Address) return false
        val bytes = address.address
        val first = bytes[0].toInt() and 0xff
        val second = bytes[1].toInt() and 0xff
        return first == 100 && second in 64..127
    }
}

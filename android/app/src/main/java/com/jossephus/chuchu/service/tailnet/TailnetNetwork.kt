package com.jossephus.chuchu.service.tailnet

import com.jossephus.chuchu.plugin.api.HostNetwork
import com.jossephus.chuchu.service.ssh.SocketDialer
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import javax.net.SocketFactory

class TailnetNetwork internal constructor(private val tailnet: TailnetManager) : HostNetwork, SocketDialer {
    override fun lookup(hostname: String): List<InetAddress> {
        val ip = tailnet.route(hostname) ?: return HostNetwork.System.lookup(hostname)
        return listOf(InetAddress.getByAddress(hostname, InetAddress.getByName(ip).address))
    }

    override val socketFactory: SocketFactory = TailnetSocketFactory(tailnet)

    override fun dial(host: String, port: Int): Int? {
        val ip = tailnet.route(host) ?: return null
        return tailnet.connect(ip, port)
    }
}

private class TailnetSocketFactory(private val tailnet: TailnetManager) : SocketFactory() {
    override fun createSocket(): Socket = TailnetRoutedSocket(tailnet)

    override fun createSocket(host: String, port: Int): Socket =
        createSocket().apply { connect(InetSocketAddress(host, port)) }

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        createSocket().apply {
            bind(InetSocketAddress(localHost, localPort))
            connect(InetSocketAddress(host, port))
        }

    override fun createSocket(host: InetAddress, port: Int): Socket =
        createSocket().apply { connect(InetSocketAddress(host, port)) }

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
        createSocket().apply {
            bind(InetSocketAddress(localAddress, localPort))
            connect(InetSocketAddress(address, port))
        }
}

private class TailnetRoutedSocket(private val tailnet: TailnetManager) : Socket() {
    override fun connect(endpoint: SocketAddress?, timeout: Int) {
        val target = endpoint as? InetSocketAddress
        val ip = target?.address?.hostAddress?.let(tailnet::route)
        if (ip == null) {
            super.connect(endpoint, timeout)
            return
        }
        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        if (!isBound) bind(InetSocketAddress(loopback, 0))
        val proxyPort =
            try {
                tailnet.proxy(ip, target.port, localPort)
            } catch (e: IOException) {
                close()
                throw e
            }
        super.connect(InetSocketAddress(loopback, proxyPort), timeout)
    }
}

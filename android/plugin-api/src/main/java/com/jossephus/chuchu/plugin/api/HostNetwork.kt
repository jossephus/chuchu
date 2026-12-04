package com.jossephus.chuchu.plugin.api

import java.net.InetAddress
import javax.net.SocketFactory

interface HostNetwork {
    fun lookup(hostname: String): List<InetAddress>

    val socketFactory: SocketFactory

    object System : HostNetwork {
        override fun lookup(hostname: String): List<InetAddress> = InetAddress.getAllByName(hostname).toList()

        override val socketFactory: SocketFactory = SocketFactory.getDefault()
    }
}

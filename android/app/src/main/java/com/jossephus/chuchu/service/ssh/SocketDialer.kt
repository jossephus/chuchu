package com.jossephus.chuchu.service.ssh

fun interface SocketDialer {
    fun dial(host: String, port: Int): Int?

    companion object {
        val Direct = SocketDialer { _, _ -> null }
    }
}

package com.jossephus.chuchu.service.tailnet

/**
 * Whether [address] is recognisably a tailnet host: a Tailscale CGNAT IP (100.64.0.0/10) or a
 * MagicDNS name under ts.net. Short MagicDNS names ("my-box") can't be told apart from LAN
 * names, so they are not matched. Accepts bare hosts, host:port and URLs (Rex addresses).
 */
fun looksLikeTailnetHost(address: String): Boolean {
    val host =
        address.trim()
            .substringAfter("://")
            .substringBefore('/')
            .substringAfterLast('@')
            .substringBefore(':')
            .trimEnd('.')
            .lowercase()
    if (host.endsWith(".ts.net")) return true
    val octets = host.split('.').map { it.toIntOrNull() ?: return false }
    return octets.size == 4 && octets[0] == 100 && octets[1] in 64..127 && octets.all { it in 0..255 }
}

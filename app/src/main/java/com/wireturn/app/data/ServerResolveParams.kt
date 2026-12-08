package com.wireturn.app.data

import com.google.common.net.InetAddresses

/**
 * Resolving the server's domain through DNS-over-HTTPS instead of the system resolver
 * (XraySettings.serverResolve): vless-client's -server-resolve-doh and -server-resolve-ip - the
 * DoH server's address, and its IP so its own name isn't looked up the usual way. SNI and Host
 * stay the domain; with no answer from DoH, the system resolver takes over.
 */
object ServerResolveParams {
    // Yandex's - reachable where the usual public resolvers aren't, as Happ's docs suggest.
    const val DEFAULT_DOH = "https://common.dot.dns.yandex.net/dns-query"
    const val DEFAULT_IP = "77.88.8.8"

    fun isValidDoh(url: String): Boolean {
        val trimmed = url.trim()
        return trimmed.startsWith("https://", ignoreCase = true) && trimmed.none { it.isWhitespace() } &&
                runCatching { java.net.URI(trimmed).host }.getOrNull() != null
    }

    /** Blank (none - the DoH server's name is looked up) or an IP address. */
    fun isValidIp(ip: String): Boolean = ip.isBlank() || InetAddresses.isInetAddress(ip.trim())
}

package com.wireturn.app.data.kernel

import com.google.common.net.HostAndPort
import com.google.common.net.InetAddresses
import java.net.URI

/**
 * qWDTT's resolver for its own VK requests (QwdttConfig.goDns, the core's -go-dns): one of its
 * named [PRESETS], or the user's own servers - "custom:IP[:port],..." or "doh:https://...,...",
 * which the user types without the prefix ([custom] / [fromCustom]).
 */
object GoDns {
    const val DEFAULT = "yandex"

    // The core's names (go_client: goDNSServersForPreset, goDoHEndpointsForPreset, "operator").
    val PRESETS = listOf(
        "yandex", "cloudflare", "google",
        "doh-yandex", "doh-cloudflare", "doh-google",
        "operator"
    )

    /** The preset [value] names, if it names one (the core reads them case-insensitively). */
    fun preset(value: String): String? = PRESETS.firstOrNull { it.equals(value.trim(), ignoreCase = true) }

    /**
     * The user's own servers in [value], as typed - without the prefix. Null for a preset or
     * nothing. A value of no known form (hand-edited JSON) is shown as it is.
     */
    fun custom(value: String): String? {
        val v = value.trim()
        if (v.isEmpty() || preset(v) != null) return null
        return when {
            v.startsWith(CUSTOM, ignoreCase = true) -> v.substring(CUSTOM.length).trim()
            v.startsWith(DOH, ignoreCase = true) -> v.substring(DOH.length).trim()
            else -> v
        }
    }

    /** -go-dns for servers the user typed: DoH for https links, plain DNS for addresses. */
    fun fromCustom(text: String): String {
        val parts = parts(text)
        if (parts.all(::isDohUrl)) return DOH + parts.joinToString(",")
        return CUSTOM + parts.joinToString(",") { part ->
            // The core adds port 53 only to a server without a colon - a bare IPv6 gets it here.
            val hp = runCatching { HostAndPort.fromString(part) }.getOrNull()
            if (hp != null && !hp.hasPort() && ':' in hp.host) hp.withDefaultPort(53).toString() else part
        }
    }

    /** Addresses (IP, optional port) or https links, comma-separated - not a mix of the two. */
    fun isValidCustom(text: String): Boolean {
        val parts = parts(text)
        return parts.isNotEmpty() && (parts.all(::isDohUrl) || parts.all(::isAddress))
    }

    private const val CUSTOM = "custom:"
    private const val DOH = "doh:"

    private fun parts(text: String) = text.split(',').map(String::trim).filter(String::isNotEmpty)

    // An IP, since nothing resolves a name before the resolver itself; the port defaults to 53.
    private fun isAddress(part: String): Boolean = try {
        val hp = HostAndPort.fromString(part)
        InetAddresses.isInetAddress(hp.host) && (!hp.hasPort() || hp.port in 1..65535)
    } catch (_: IllegalArgumentException) {
        false
    }

    private fun isDohUrl(part: String): Boolean = try {
        val uri = URI(part)
        uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrEmpty()
    } catch (_: Exception) {
        false
    }
}

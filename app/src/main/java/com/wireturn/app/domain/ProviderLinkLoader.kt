package com.wireturn.app.domain

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

/**
 * Fetches a setting a provider shares as a link rather than inline - a routing profile
 * ([RoutingProfile.linkOf]), INCY's per-app list - through the tunnel while it runs, directly if
 * that fails, as subscriptions are. Blocking: call off the main thread.
 */
object ProviderLinkLoader {
    // A setting is a few KB at most; anything far past that isn't one.
    private const val MAX_BYTES = 1 shl 20
    private const val TIMEOUT_MS = 10_000

    /** The text at [link] when it's what [accept] takes, or null - no answer, or not that. */
    fun fetch(link: String, userAgent: String? = null, accept: (String) -> Boolean): String? {
        val proxy = activeLocalSocksProxy()
        val viaProxy = runCatching { get(link, proxy, userAgent, accept) }
        if (viaProxy.isSuccess || proxy == Proxy.NO_PROXY) return viaProxy.getOrNull()
        return runCatching { get(link, Proxy.NO_PROXY, userAgent, accept) }.getOrNull()
    }

    /** A routing profile's text at [link] - see [fetch]. */
    fun fetchRoutingProfile(link: String, userAgent: String? = null): String? =
        fetch(link, userAgent) { RoutingProfile.parse(it) != null }

    // Null for an answer that isn't accepted; throws when there's no answer at all.
    private fun get(link: String, proxy: Proxy, userAgent: String?, accept: (String) -> Boolean): String? {
        // HttpURLConnection follows no redirect from https to http, so it stays HTTPS.
        val conn = (URL(link).openConnection(proxy) as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            userAgent?.let { setRequestProperty("User-Agent", it) }
            setRequestProperty("Accept", "application/json, text/plain, */*")
        }
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val out = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > MAX_BYTES) return null
                }
            }
            val text = out.toString(Charsets.UTF_8.name()).trim()
            return text.takeIf(accept)
        } finally {
            conn.disconnect()
        }
    }
}

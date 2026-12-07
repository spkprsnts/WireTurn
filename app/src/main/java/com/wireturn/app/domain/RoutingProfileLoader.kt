package com.wireturn.app.domain

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

/**
 * Fetches a routing profile that's shared as a link ([RoutingProfile.linkOf]) - through the
 * tunnel while it runs, directly if that fails, as subscriptions are. Blocking: call off the main
 * thread.
 */
object RoutingProfileLoader {
    // A profile is a few KB of lists; anything far past that isn't one.
    private const val MAX_BYTES = 1 shl 20
    private const val TIMEOUT_MS = 10_000

    /** The profile's text at [link], or null when it doesn't answer with one. */
    fun fetch(link: String, userAgent: String? = null): String? {
        val proxy = activeLocalSocksProxy()
        val viaProxy = runCatching { get(link, proxy, userAgent) }
        if (viaProxy.isSuccess || proxy == Proxy.NO_PROXY) return viaProxy.getOrNull()
        return runCatching { get(link, Proxy.NO_PROXY, userAgent) }.getOrNull()
    }

    // Null for an answer that isn't a profile; throws when there's no answer at all.
    private fun get(link: String, proxy: Proxy, userAgent: String?): String? {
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
            return text.takeIf { RoutingProfile.parse(it) != null }
        } finally {
            conn.disconnect()
        }
    }
}

package com.wireturn.app.kernel

import com.wireturn.app.VkTurnCreds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * A subscription's TURN credentials service (QwdttConfig.credsUrl - TURNPLUS's): a GET with the
 * subscription's bearer token answers the TURN servers of the calls the service sits in, in the
 * core's own -vk-creds-file shape:
 * `{"hashes": {"<call ID>": {"u": "...", "p": "...", "urls": ["turn:..."], "exp": <unix s>}}}`.
 * The profile then runs in account mode on those calls - no VK sign-in, no call IDs of its own.
 *
 * Kept in memory until the first of them expires: the core asks for a call's again every 9
 * minutes (go_client/vk_account.go's accountCredsLifetime), the service gives them for hours.
 */
object TurnCredsService {

    /** The service refused the token - the subscription ran out or was revoked. */
    class DeniedException : IOException("creds service denied the token")

    internal class Fetched(
        val byCall: Map<String, VkTurnCreds>,
        val expiresAtMs: Long,
        val fetchedAtMs: Long = System.currentTimeMillis()
    ) {
        // Also for MIN_REFETCH_MS after the fetch: credentials the service gives for less than
        // EXPIRY_MARGIN_MS would otherwise be expired from the start and fetched on every ask.
        fun usable(now: Long) = now < expiresAtMs || now - fetchedAtMs < MIN_REFETCH_MS
    }

    // Kept past expiry, replaced only by a fetch that succeeds: its calls are also what a run joins
    // when the service can't be reached and the profile has none of its own (knownCalls). In memory only.
    private val cache = ConcurrentHashMap<String, Fetched>()
    private val mutex = Mutex()

    // When each service last couldn't be reached: within RETRY_AFTER_FAILURE_MS a start doesn't
    // wait on it again (on a restricted network every restart would sit out the timeout).
    private val failedAt = ConcurrentHashMap<String, Long>()
    private const val RETRY_AFTER_FAILURE_MS = 3 * 60_000L

    // The least time between two fetches that succeed - see Fetched.usable.
    private const val MIN_REFETCH_MS = 60_000L

    // Fetched again this long before the earliest expiry, so a call's never handed out stale.
    private const val EXPIRY_MARGIN_MS = 5 * 60_000L

    // When the service sends no "exp".
    private const val DEFAULT_LIFETIME_MS = 10 * 60_000L

    // Short: an unreachable service (a network that lets only some sites through) falls back to
    // the profile's own mode, and a start waits this long for it.
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 10_000

    /** The calls' credentials, by call ID - cached, or fetched. Throws [IOException]. */
    suspend fun credentials(url: String, token: String, userAgent: String): Map<String, VkTurnCreds> =
        mutex.withLock {
            val key = cacheKey(url, token)
            val now = System.currentTimeMillis()
            cache[key]?.takeIf { it.usable(now) }?.let { return it.byCall }
            failedAt[key]?.takeIf { now - it < RETRY_AFTER_FAILURE_MS }?.let {
                throw IOException("creds service unreachable a moment ago")
            }
            val fetched = try {
                parse(fetch(url, token, userAgent))
            } catch (e: IOException) {
                // When it gave up, not when it started: the wait counts in.
                if (e !is DeniedException) failedAt[key] = System.currentTimeMillis()
                throw e
            }
            if (fetched.byCall.isEmpty()) throw IOException("creds service gave no calls")
            failedAt.remove(key)
            cache[key] = fetched
            fetched.byCall
        }

    /** The calls the service last gave, even with their credentials expired - or null. */
    fun knownCalls(url: String, token: String): List<String>? =
        cache[cacheKey(url, token)]?.byCall?.keys?.toList()

    /** What [credentials] last got for these, still valid - without asking the service. */
    fun cached(url: String, token: String): Map<String, VkTurnCreds>? =
        cache[cacheKey(url, token)]?.takeIf { it.usable(System.currentTimeMillis()) }?.byCall

    private fun cacheKey(url: String, token: String) = url + "\n" + token

    // Cancellable: a stopped or switched run doesn't sit out the timeouts - dropping the
    // connection ends the blocking read under it. Whatever HttpURLConnection throws besides
    // (a header value it refuses) comes out as an IOException.
    private suspend fun fetch(url: String, token: String, userAgent: String): String =
        coroutineScope {
            val conn = asIoFailure {
                (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = true
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", userAgent)
                }
            }
            val reading = async(Dispatchers.IO) {
                try {
                    asIoFailure { read(conn) }
                } finally {
                    conn.disconnect()
                }
            }
            try {
                reading.await()
            } catch (e: CancellationException) {
                conn.disconnect()
                throw e
            }
        }

    private fun read(conn: HttpURLConnection): String = when (val code = conn.responseCode) {
        HttpURLConnection.HTTP_OK -> conn.inputStream.bufferedReader().use { it.readText() }
        HttpURLConnection.HTTP_UNAUTHORIZED, HttpURLConnection.HTTP_FORBIDDEN -> throw DeniedException()
        else -> throw IOException("creds service answered HTTP $code")
    }

    private inline fun <T> asIoFailure(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (e: RuntimeException) {
        throw IOException("creds service request failed: ${e.javaClass.simpleName}", e)
    }

    // Internal for the tests: entries without a user, a password or a TURN address are left out.
    internal fun parse(body: String): Fetched {
        val hashes = try {
            JSONObject(body).optJSONObject("hashes")
        } catch (e: Exception) {
            throw IOException("creds service answer isn't JSON", e)
        } ?: throw IOException("creds service answer has no calls")
        val byCall = LinkedHashMap<String, VkTurnCreds>()
        var earliestExp = Long.MAX_VALUE
        for (call in hashes.keys()) {
            val entry = hashes.optJSONObject(call) ?: continue
            val user = entry.optString("u").trim()
            val pass = entry.optString("p").trim()
            val urls = entry.optJSONArray("urls")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it).trim() }.filter(String::isNotEmpty)
            }.orEmpty()
            if (call.isBlank() || user.isEmpty() || pass.isEmpty() || urls.isEmpty()) continue
            byCall[call.trim()] = VkTurnCreds(user, pass, urls)
            entry.optLong("exp", 0L).takeIf { it > 0 }?.let { earliestExp = minOf(earliestExp, it) }
        }
        val now = System.currentTimeMillis()
        val expiresAt = if (earliestExp == Long.MAX_VALUE) now + DEFAULT_LIFETIME_MS
        else earliestExp * 1000 - EXPIRY_MARGIN_MS
        return Fetched(byCall, expiresAt, now)
    }
}

package com.wireturn.app

import android.content.Context
import android.os.SystemClock
import android.webkit.CookieManager
import android.webkit.WebSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/**
 * Joins a VK call through VK's and OK's APIs instead of its page - the official qWDTT app's way
 * since 1.4.6 (VkApiJoin), about a second instead of a page load:
 *  1. login.vk.ru/?act=web_token - the web version's own access token, from the app WebViews' VK
 *     session cookies (VkLoginActivity), no window involved; or the profile's own access token
 *     (qWDTT's "by token", QwdttConfig.vkToken);
 *  2. messages.getCallToken - a calls token for that account;
 *  3. OK auth.anonymLogin with it as session_data's auth_token - a session;
 *  4. OK vchat.joinConversationByLink - whose answer has the turn_server.
 * A failure leaves the call page (VkCallJoin) to try - with the session's token only. Blocking
 * network, off the main thread.
 */
internal object VkApiJoin {
    /** VK refused the profile's own token (API error 5): it was revoked, or never was one. */
    class TokenRejectedException(message: String) : Exception(message)

    // VK's "User authorization failed".
    private const val AUTH_FAILED = 5

    private const val WEB_APP_ID = "6287487"
    private const val API_VERSION = "5.275"
    private const val OK_APP_KEY = "CGMMEJLGDIHBABABA"
    private const val DEFAULT_OK_BASE = "https://calls.okcdn.ru/"
    private const val TIMEOUT_MS = 10_000
    private const val TOKEN_TTL_MS = 30 * 60_000L
    private const val TOKEN_RETRY_MS = 5 * 60_000L

    // The web token, kept for a while - every call link and every refresh would ask for it again.
    @Volatile
    private var cachedToken: String? = null
    @Volatile
    private var cachedTokenAt = 0L
    @Volatile
    private var tokenFailedAt = 0L

    /** Drops the cached web token and the retry gap - the WebViews' VK account changed. */
    fun forgetToken() {
        cachedToken = null
        tokenFailedAt = 0L
    }

    /**
     * [hash]'s TURN server. [ownToken]: the profile's access token, used as is - otherwise the
     * session's web token. Fails with [TokenRejectedException] when VK refuses [ownToken].
     */
    suspend fun join(context: Context, hash: String, ownToken: String? = null): Result<VkTurnCreds> =
        withContext(Dispatchers.IO) {
            runCatching {
                val ua = WebSettings.getDefaultUserAgent(context).replace("; wv)", ")")
                val token = ownToken ?: token(ua) ?: error("no VK web token - signed out of VK?")

                val call = post(
                    "https://api.vk.ru/method/messages.getCallToken?v=$API_VERSION",
                    mapOf("access_token" to token), ua
                )
                apiError(call)?.let {
                    if (ownToken != null) {
                        if (apiErrorCode(call) == AUTH_FAILED) {
                            throw TokenRejectedException("getCallToken: $it")
                        }
                    } else {
                        // A token VK no longer takes: the next ask gets a fresh one.
                        cachedToken = null
                    }
                    error("getCallToken: $it")
                }
                val callResp = call.optJSONObject("response") ?: error("getCallToken: no response")
                val callToken =
                    callResp.optString("token").ifBlank { error("getCallToken: no token") }
                val endpoint = okEndpoint(callResp.optString("api_base_url"))

                val sessionData = JSONObject()
                    .put("version", 3)
                    .put("device_id", deviceId(context, hash))
                    .put("client_version", 1.1)
                    .put("client_type", "SDK_JS")
                    .put("auth_token", callToken)
                    .toString()
                val login = post(
                    endpoint,
                    mapOf(
                        "session_data" to sessionData,
                        "method" to "auth.anonymLogin",
                        "format" to "JSON",
                        "application_key" to OK_APP_KEY
                    ),
                    ua
                )
                apiError(login)?.let { error("anonymLogin: $it") }
                val sessionKey =
                    login.optString("session_key").ifBlank { error("anonymLogin: no session_key") }

                val joined = post(
                    endpoint,
                    mapOf(
                        "joinLink" to hash,
                        "isVideo" to "false",
                        "protocolVersion" to "5",
                        "capabilities" to "2F7F",
                        "method" to "vchat.joinConversationByLink",
                        "format" to "JSON",
                        "application_key" to OK_APP_KEY,
                        "session_key" to sessionKey
                    ),
                    ua
                )
                apiError(joined)?.let { error("join: $it") }
                parseTurn(joined.optJSONObject("turn_server")) ?: error("join: no turn_server")
            }
        }

    private fun token(ua: String): String? {
        val now = SystemClock.elapsedRealtime()
        cachedToken?.let { if (now - cachedTokenAt < TOKEN_TTL_MS) return it }
        // Failed lately: no waiting out the same failure on every call link.
        if (tokenFailedAt != 0L && now - tokenFailedAt < TOKEN_RETRY_MS) return null
        val fresh = runCatching { webToken(ua) }.getOrNull()
        if (fresh != null) {
            cachedToken = fresh
            cachedTokenAt = SystemClock.elapsedRealtime()
        } else {
            tokenFailedAt = SystemClock.elapsedRealtime()
        }
        return fresh
    }

    // What vk.ru itself does for its token: a POST to login.<domain>/?act=web_token with the
    // session's cookies - those a browser would send there. The session is on vk.ru (newer
    // sign-ins) or vk.com.
    private fun webToken(ua: String): String? {
        val cookies = CookieManager.getInstance()
        for (domain in listOf("vk.ru", "vk.com")) {
            val jar = cookies.getCookie("https://login.$domain/").orEmpty()
            if (jar.isBlank()) continue
            val json = post(
                "https://login.$domain/?act=web_token",
                mapOf("version" to "1", "app_id" to WEB_APP_ID, "access_token" to ""),
                ua,
                origin = "https://$domain",
                cookie = jar
            )
            json.optJSONObject("data")?.optString("access_token")?.takeIf { it.isNotBlank() }
                ?.let { return it }
        }
        return null
    }

    /**
     * One device id per device and call: a credentials refresh is the same device to VK, not a
     * new one every 9 minutes.
     */
    @android.annotation.SuppressLint("HardwareIds")
    private fun deviceId(context: Context, hash: String): String {
        val androidId = runCatching {
            android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ANDROID_ID
            )
        }.getOrNull() ?: "unknown"
        return UUID.nameUUIDFromBytes("wireturn:$androidId:$hash".toByteArray()).toString()
    }

    /** OK's API address from VK's answer - known call hosts only, otherwise the default one. */
    fun okEndpoint(apiBaseUrl: String): String {
        val host = runCatching { URL(apiBaseUrl).host }.getOrNull().orEmpty()
        val trusted = host.endsWith(".okcdn.ru") || host.endsWith(".ok.ru") || host == "ok.ru"
        val base = if (apiBaseUrl.startsWith("https://") && trusted) apiBaseUrl else DEFAULT_OK_BASE
        return base.trimEnd('/') + "/fb.do"
    }

    private fun post(
        url: String,
        form: Map<String, String>,
        ua: String,
        origin: String = "https://vk.ru",
        cookie: String? = null
    ): JSONObject {
        val body = form.entries.joinToString("&") { (k, v) ->
            URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8")
        }.toByteArray()
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            connection.setRequestProperty("User-Agent", ua)
            connection.setRequestProperty("Origin", origin)
            connection.setRequestProperty("Referer", "$origin/")
            cookie?.let { connection.setRequestProperty("Cookie", it) }
            connection.outputStream.use { it.write(body) }
            val stream =
                if (connection.responseCode < 400) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            return runCatching { JSONObject(text) }.getOrElse { error("not JSON (HTTP ${connection.responseCode})") }
        } finally {
            connection.disconnect()
        }
    }

    /** VK's error code, or null. */
    fun apiErrorCode(json: JSONObject): Int? =
        json.optJSONObject("error")?.optInt("error_code")?.takeIf { it != 0 }

    /** VK's or OK's error as "code message", with any token in it cut out. */
    fun apiError(json: JSONObject): String? {
        val raw = json.optJSONObject("error")
            ?.let { "${it.optInt("error_code")} ${it.optString("error_msg")}" }
            ?: if (json.has("error_code")) "${json.optInt("error_code")} ${json.optString("error_msg")}" else null
        return raw?.let { scrub(it).take(120) }
    }

    private val LONG_TOKEN = Regex("""[A-Za-z0-9_$-]{32,}""")

    // OK tends to echo the session_data it got (auth_token included) in its error text.
    fun scrub(text: String): String = LONG_TOKEN.replace(text, "<…>")

    /** OK's "turn_server": {"username", "credential" (or "password"), "urls" and/or "url"}. */
    fun parseTurn(ts: JSONObject?): VkTurnCreds? {
        ts ?: return null
        val user = ts.optString("username")
        val pass = ts.optString("credential").ifBlank { ts.optString("password") }
        val urls = buildList {
            ts.optJSONArray("urls")?.let { arr ->
                for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }
                    ?.let(::add)
            }
            ts.optString("url").takeIf { it.isNotBlank() }?.let(::add)
        }
        if (user.isBlank() || pass.isBlank() || urls.isEmpty()) return null
        return VkTurnCreds(user, pass, urls)
    }
}

package com.wireturn.app.data.kernel

import android.net.Uri

/**
 * Getting a VK account's access token by signing in - the quick way to fill a CSQTT profile's VK
 * token (CsqttConfig.vkToken) instead of pasting one. The token is the official CSQTTR app's: an
 * implicit-flow OAuth token of VK app 7793118 with its scope, asked for after signing in to VK in
 * a WebView (VkLoginActivity), which hands it back to the profile screen - nothing keeps it here.
 */
object VkOAuth {
    const val APP_ID = 7793118
    private const val REDIRECT_URI = "https://oauth.vk.ru/blank.html"
    const val LOGIN_URL = "https://m.vk.ru/login"

    // CsqttConstants.VkAutoHash.VK_OAUTH_AUTH_URL: revoke=1 asks for the grant even when the app
    // already has one, so a new account's token is never the previous one's.
    val AUTHORIZE_URL: String = "https://oauth.vk.ru/authorize?client_id=$APP_ID" +
            "&scope=1073737727&redirect_uri=${Uri.encode(REDIRECT_URI)}" +
            "&display=page&response_type=token&revoke=1&v=5.199"

    /** The cookie that marks a signed-in VK web session (the official app's isVkLoggedIn). */
    const val SESSION_COOKIE = "remixsid"

    /** Every host VK's sign-in sets cookies on - the session cookie is looked up on all of them. */
    val COOKIE_URLS = listOf(
        "https://vk.com/", "https://vk.ru/", "https://m.vk.com/", "https://m.vk.ru/",
        "https://id.vk.com/", "https://id.vk.ru/", "https://login.vk.com/", "https://login.vk.ru/"
    )

    private val REDIRECT_REGEX =
        Regex("""^https://oauth\.vk\.(?:ru|com)/blank\.html""", RegexOption.IGNORE_CASE)
    private val TOKEN_REGEX = Regex("""[#?&]access_token=([^&#\s]+)""")

    /** Whether [url] is the OAuth redirect - VK may send it to either of its domains. */
    fun isRedirect(url: String?): Boolean = url != null && REDIRECT_REGEX.containsMatchIn(url)

    /** The access token in an OAuth redirect ("...blank.html#access_token=...&user_id=1"), or null. */
    fun tokenFromRedirect(url: String): String? =
        TOKEN_REGEX.find(url)?.groupValues?.get(1)?.let(Uri::decode)?.trim()
            ?.takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) }
}

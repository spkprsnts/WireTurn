package com.wireturn.app.ui.activities.kernel

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wireturn.app.R
import com.wireturn.app.VkApiJoin
import com.wireturn.app.data.kernel.VkOAuth
import com.wireturn.app.ui.AppTopAppBar
import com.wireturn.app.ui.showExclusiveToast
import com.wireturn.app.ui.theme.WireturnTheme
import com.wireturn.app.viewmodel.MainViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.io.ByteArrayInputStream
import kotlin.time.Duration.Companion.milliseconds

/**
 * Signs in to VK in a WebView and hands the account's access token back as [EXTRA_TOKEN] - the
 * official CSQTTR app's way (see VkOAuth): VK's own mobile pages do the signing in, then VK's
 * OAuth page gives the token in its redirect to blank.html, once the account owner allows it there.
 * A VK session the WebView still holds goes straight to that page, as in the official app; "Other
 * account" signs it out first.
 *
 * With [EXTRA_SESSION_ONLY] it stops at the sign-in: the WebViews' VK session is all qWDTT's account
 * mode needs (VkCallJoin). A session already there is shown rather than closed on at once, so it can
 * be switched; a new sign-in closes with RESULT_OK.
 */
class VkLoginActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val sessionOnly = intent.getBooleanExtra(EXTRA_SESSION_ONLY, false)
        val signedInMessage = getString(R.string.qwdtt_vk_signin_done)

        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val dynamicTheme by viewModel.dynamicTheme.collectAsStateWithLifecycle()
            var isLoading by remember { mutableStateOf(true) }
            var webView by remember { mutableStateOf<WebView?>(null) }
            // Past the sign-in: the OAuth page is open (or opening), only its redirect is awaited.
            var authorizing by remember { mutableStateOf(false) }
            var finished by remember { mutableStateOf(false) }
            val deniedMessage = stringResource(R.string.vk_signin_denied)
            // Session-only: signed in before this screen opened - see the class comment.
            var signedInAtStart by remember {
                mutableStateOf(isSignedIn())
            }

            // Past the sign-in: on to the OAuth page for the token, or done if only the session was wanted.
            fun authorize(view: WebView) {
                if (authorizing) return
                if (sessionOnly) {
                    if (signedInAtStart || finished) return
                    finished = true
                    VkApiJoin.forgetToken()
                    showExclusiveToast(signedInMessage)
                    setResult(RESULT_OK)
                    finish()
                    return
                }
                authorizing = true
                view.stopLoading()
                view.loadUrl(VkOAuth.AUTHORIZE_URL)
            }

            // The redirect's URL, whichever callback sees it first - nothing loads it for real
            // (shouldInterceptRequest serves blank.html itself).
            fun handleUrl(url: String?) {
                if (finished || url == null || !VkOAuth.isRedirect(url)) return
                val token = VkOAuth.tokenFromRedirect(url)
                if (token == null) {
                    if (url.contains("error=")) {
                        finished = true
                        showExclusiveToast(deniedMessage)
                        finish()
                    }
                    return
                }
                finished = true
                setResult(RESULT_OK, Intent().putExtra(EXTRA_TOKEN, token))
                finish()
            }

            // Signs the WebView out of VK and starts over on the login page.
            fun switchAccount(view: WebView) {
                if (finished) return
                signOut()
                authorizing = false
                signedInAtStart = false
                view.stopLoading()
                view.clearHistory()
                view.loadUrl(VkOAuth.LOGIN_URL)
            }

            // The sign-in ends on whichever VK page its flow lands on, so it's told by any of the
            // official app's signs: the session cookie, a VK page past the login pages (the feed,
            // usually), or one whose text has the signed-in menu. The token phase is also watched
            // through the WebView's URL, for a redirect no callback reported.
            LaunchedEffect(webView) {
                val view = webView ?: return@LaunchedEffect
                val cookies = CookieManager.getInstance()
                while (isActive && !finished) {
                    // First, then each round: a sign-out ("Other account") gets to land before the
                    // jar is read.
                    delay(500.milliseconds)
                    if (!authorizing) {
                        if (isVkSessionPresent(cookies) || isPastSignIn(view.url)) {
                            authorize(view)
                        } else if (view.progress == 100) {
                            view.evaluateJavascript(SIGNED_IN_PAGE_JS) { result ->
                                if (result == "true") authorize(view)
                            }
                        }
                    } else {
                        handleUrl(view.url)
                    }
                }
            }

            BackHandler {
                val view = webView
                if (view != null && view.canGoBack() && !authorizing) view.goBack() else finish()
            }

            WireturnTheme(themeMode = themeMode, dynamicColor = dynamicTheme) {
                Scaffold(
                    topBar = {
                        AppTopAppBar(
                            title = stringResource(R.string.vk_signin_title),
                            onBack = ::finish,
                            actions = {
                                TextButton(onClick = { webView?.let(::switchAccount) }) {
                                    Text(stringResource(R.string.vk_signin_other_account))
                                }
                            }
                        )
                    },
                    contentWindowInsets = WindowInsets(0, 0, 0, 0)
                ) { padding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .consumeWindowInsets(padding)
                            .navigationBarsPadding()
                            .imePadding()
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.allowFileAccess = false
                                    settings.allowContentAccess = false
                                    settings.userAgentString =
                                        settings.userAgentString.replace("; wv)", ")")
                                    CookieManager.getInstance().setAcceptCookie(true)
                                    CookieManager.getInstance()
                                        .setAcceptThirdPartyCookies(this, true)
                                    webViewClient = object : WebViewClient() {
                                        // The page's renderer crashed or was killed for memory: this WebView is dead,
                                        // and unhandled that takes the app down too. The sign-in is left as it was.
                                        override fun onRenderProcessGone(
                                            view: WebView,
                                            detail: RenderProcessGoneDetail
                                        ): Boolean {
                                            finish()
                                            return true
                                        }

                                        // Sign-in stays here; VK's app links (intent://, vk://
                                        // - "sign in with the VK app") go out to that app.
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView,
                                            request: WebResourceRequest
                                        ): Boolean {
                                            val url = request.url.toString()
                                            if (VkOAuth.isRedirect(url)) {
                                                handleUrl(url)
                                                return true
                                            }
                                            if (request.url.scheme in setOf(
                                                    "https",
                                                    "http"
                                                )
                                            ) return false
                                            openAppLink(view, url)
                                            return true
                                        }

                                        override fun shouldInterceptRequest(
                                            view: WebView,
                                            request: WebResourceRequest
                                        ): WebResourceResponse? {
                                            if (!VkOAuth.isRedirect(request.url.toString())) return null
                                            return WebResourceResponse(
                                                "text/html", "utf-8",
                                                ByteArrayInputStream(ByteArray(0))
                                            )
                                        }

                                        override fun onPageStarted(
                                            view: WebView?,
                                            url: String?,
                                            favicon: Bitmap?
                                        ) {
                                            isLoading = true
                                            handleUrl(url)
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            isLoading = false
                                            handleUrl(url)
                                        }
                                    }
                                    loadUrl(VkOAuth.LOGIN_URL)
                                    webView = this
                                }
                            },
                            onRelease = { it.destroy() },
                            modifier = Modifier.fillMaxSize()
                        )
                        if (isLoading) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.TopCenter)
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * A link the sign-in page hands to an app - VK's own, for signing in with it: started as the
     * browser would, only as a browsable activity with no component of the page's choosing. No app
     * for it: the fallback page the link names, if any, opens here instead.
     */
    private fun openAppLink(view: WebView, url: String) {
        val intent = try {
            if (url.startsWith("intent:", ignoreCase = true)) {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
            } else {
                Intent(Intent.ACTION_VIEW, url.toUri())
            }
        } catch (_: Exception) {
            return
        }
        val fallback = intent.getStringExtra("browser_fallback_url")
            ?.takeIf { it.startsWith("https://", ignoreCase = true) }
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        intent.component = null
        intent.selector = null
        // A page's link grants no access to this app's files (an intent: link can set any flags).
        intent.flags = intent.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                Intent.FLAG_GRANT_PREFIX_URI_PERMISSION).inv()
        // Its scheme and app only: the rest of the link may carry the sign-in's own keys.
        com.wireturn.app.AppLogsState.addLog(
            "VK sign-in: opening ${intent.data?.scheme ?: "intent"}:// in ${intent.`package` ?: "an app"}"
        )
        try {
            startActivity(intent)
        } catch (_: android.content.ActivityNotFoundException) {
            com.wireturn.app.AppLogsState.addLog("VK sign-in: no app for it")
            fallback?.let(view::loadUrl)
        } catch (_: SecurityException) {
            fallback?.let(view::loadUrl)
        }
    }

    companion object {
        /** The access token, in the result's data. */
        const val EXTRA_TOKEN = "vk_token"

        /** Boolean: only sign in, no token - see the class comment. */
        const val EXTRA_SESSION_ONLY = "vk_session_only"

        private val VK_PAGE_HOST = Regex("""^(?:m\.)?vk\.(?:ru|com)$""", RegexOption.IGNORE_CASE)
        private val SIGN_IN_PATHS =
            listOf("/login", "/join", "/restore", "/challenge", "/auth", "/blank")

        // A page of VK itself (not id./login./oauth.vk) outside its sign-in flow - where a finished
        // sign-in lands. An unsigned visitor taken for signed in only meets the sign-in again, on
        // the OAuth page.
        private fun isPastSignIn(url: String?): Boolean {
            val uri = runCatching { (url ?: return false).toUri() }.getOrNull()
                ?: return false
            if (!VK_PAGE_HOST.matches(uri.host.orEmpty())) return false
            val path = uri.path.orEmpty()
            return SIGN_IN_PATHS.none { path.startsWith(it) }
        }

        // The official app's last check: the signed-in mobile site's menu.
        private const val SIGNED_IN_PAGE_JS =
            "(function(){var t=document.body&&document.body.innerText||'';" +
                    "return t.indexOf('Мессенджер')>=0||t.indexOf('Лента')>=0;})();"

        /** Whether the app WebViews hold a VK session - see VkSignInItem. */
        fun isSignedIn(): Boolean = isVkSessionPresent(CookieManager.getInstance())

        private fun isVkSessionPresent(cookies: CookieManager): Boolean =
            VkOAuth.COOKIE_URLS.any { url ->
                cookies.getCookie(url).orEmpty().split(';').any {
                    val cookie = it.trim()
                    cookie.startsWith("${VkOAuth.SESSION_COOKIE}=") &&
                            cookie.length > VkOAuth.SESSION_COOKIE.length + 1
                }
            }

        /**
         * Signs the WebViews out of VK. The shared CookieManager also holds Mail.ru's sign-in, so
         * only VK's cookies go, expired one by one - as host cookies and as domain-wide ones,
         * whichever they were. VkApiJoin's web token was the old account's, so it goes too.
         */
        fun signOut() {
            VkApiJoin.forgetToken()
            val cookies = CookieManager.getInstance()
            for (url in VkOAuth.COOKIE_URLS) {
                val domain = if (url.contains("vk.ru")) ".vk.ru" else ".vk.com"
                val names = cookies.getCookie(url).orEmpty().split(';')
                    .map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }
                for (name in names) {
                    cookies.setCookie(url, "$name=; Max-Age=0; Path=/")
                    cookies.setCookie(url, "$name=; Max-Age=0; Path=/; Domain=$domain")
                }
            }
            cookies.flush()
        }
    }
}

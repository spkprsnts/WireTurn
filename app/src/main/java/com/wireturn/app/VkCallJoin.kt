package com.wireturn.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.net.toUri
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** TURN server credentials VK hands a call's participant. */
data class VkTurnCreds(val username: String, val password: String, val urls: List<String>)

/** How joining a VK call as the signed-in account went - see [VkCallJoin]. */
sealed interface VkCallJoinResult {
    data class Joined(val creds: VkTurnCreds) : VkCallJoinResult

    /** VK's pages asked to sign in: the WebView holds no VK session. */
    data object SignInNeeded : VkCallJoinResult

    /** VK refused the profile's own token (qWDTT's "by token"). */
    data object TokenRejected : VkCallJoinResult

    data class Failed(val reason: String) : VkCallJoinResult
}

/**
 * Joins a VK call as the account the app's WebViews are signed in to (VkLoginActivity) and takes
 * the TURN server VK gives it there - qWDTT's account mode, where the core asks for these per call
 * link instead of joining anonymously. With the profile's own token, through VK's API (VkApiJoin)
 * only - nothing of the session is used. Otherwise first through the API; failing that, in a
 * WebView that's never shown - the official qWDTT app's silent join (VkAuthWebViewManager): VK's
 * call page does the joining, a script in it reads "turn_server" out of VK's API responses. Owned
 * by CoreService, so it works with the app in the background.
 */
internal class VkCallJoin(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // One call at a time: each join is a whole VK page, and VK takes many at once for a bot.
    private val mutex = Mutex()

    // Joins under way by call link, main thread only: the core asks again for a link while the
    // first ask is still running (each stream group asks on its own), all of them get that answer.
    private val inFlight = HashMap<String, Deferred<VkCallJoinResult>>()

    /**
     * Joins [link]'s call and gives the outcome to [onResult], on the main thread. [token]: the
     * profile's access token to join with, instead of the WebViews' session.
     */
    fun join(link: String, token: String?, onResult: (VkCallJoinResult) -> Unit) {
        scope.launch {
            // A run has one way in: a link asked again while a join is under way gets its answer.
            val join = inFlight[link] ?: scope.async(start = CoroutineStart.LAZY) {
                try {
                    if (token != null) joinWithToken(link, token)
                    else mutex.withLock { joinOnce(link) }
                } finally {
                    inFlight.remove(link)
                }
            }.also { inFlight[link] = it }
            onResult(join.await())
        }
    }

    /** Drops every join under way - the run they were for ended. Their callers get nothing. */
    fun cancelAll() {
        scope.coroutineContext.cancelChildren()
    }

    // No page to fall back on: the call page would join as the session, not the token's account.
    private suspend fun joinWithToken(link: String, token: String): VkCallJoinResult {
        val hash = callHash(link) ?: return VkCallJoinResult.Failed("not a VK call link")
        return VkApiJoin.join(context, hash, token).fold(
            onSuccess = {
                AppLogsState.addLog("VK: joined the call with the token")
                VkCallJoinResult.Joined(it)
            },
            onFailure = {
                if (it is VkApiJoin.TokenRejectedException) VkCallJoinResult.TokenRejected
                else VkCallJoinResult.Failed(it.message ?: it.javaClass.simpleName)
            }
        )
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private suspend fun joinOnce(link: String): VkCallJoinResult {
        val hash = callHash(link) ?: return VkCallJoinResult.Failed("not a VK call link")

        // The quick way first: VK's API, about a second; the call page is the fallback.
        VkApiJoin.join(context, hash).fold(
            onSuccess = {
                AppLogsState.addLog("VK: joined the call through the API")
                return VkCallJoinResult.Joined(it)
            },
            onFailure = {
                AppLogsState.addLog("VK: the API didn't let the account into the call (${it.message}) - trying the call page")
            }
        )

        val pages = JOIN_PAGES.map { it + hash }
        var page = 0
        val result = CompletableDeferred<VkCallJoinResult>()

        val view = WebView(context)
        // Set once the page's renderer is gone: the WebView is dead then, only destroy() is left.
        var rendererGone = false
        val clicks = scope.launch {
            // VK's single-page app draws its buttons late, and a join can take two of them
            // ("continue in browser", then "join") - so a click is tried throughout.
            delay(1.seconds)
            while (isActive && !rendererGone) {
                view.evaluateJavascript(AUTO_JOIN_JS, null)
                delay(1500.milliseconds)
            }
        }
        try {
            view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, false)
            view.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mediaPlaybackRequiresUserGesture = false
                // The page is VK's: a WebView marker in the UA ("; wv") is one more thing to look like a bot by.
                userAgentString = userAgentString.replace("; wv)", ")")
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
            view.addJavascriptInterface(object {
                @JavascriptInterface
                fun onTurnServer(json: String) {
                    parseTurnServer(json)?.let { result.complete(VkCallJoinResult.Joined(it)) }
                }
            }, BRIDGE)
            // Ahead of VK's own scripts where the WebView can; otherwise as soon as a page starts.
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(view, INTERCEPTOR_JS, VK_ORIGINS)
            }
            view.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                    view.evaluateJavascript(INTERCEPTOR_JS, null)
                    if (isSignInPage(url)) result.complete(VkCallJoinResult.SignInNeeded)
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    view.evaluateJavascript(INTERCEPTOR_JS, null)
                    if (isSignInPage(url)) {
                        result.complete(VkCallJoinResult.SignInNeeded)
                        return
                    }
                    view.evaluateJavascript(PAGE_STATE_JS) { state ->
                        when (state?.trim('"')) {
                            "signin" -> result.complete(VkCallJoinResult.SignInNeeded)
                            // The official app tries the other VK hosts' join pages on a 404.
                            "404" -> if (page < pages.lastIndex) view.loadUrl(pages[++page])
                            else result.complete(VkCallJoinResult.Failed("VK says the call link doesn't exist"))
                        }
                    }
                }

                // The renderer crashed or was killed for memory - unhandled, that takes the app
                // down too.
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    rendererGone = true
                    result.complete(VkCallJoinResult.Failed("the call page's renderer went away"))
                    return true
                }

                // VK's app links (intent://, vk://) stay unopened.
                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest
                ): Boolean =
                    request.url.scheme !in setOf("https", "http")
            }
            // Never attached to a window: laid out at a phone's size so the page renders its buttons.
            view.measure(
                View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY)
            )
            view.layout(0, 0, 360, 640)
            view.onResume()
            view.loadUrl(pages[page])

            return withTimeoutOrNull(JOIN_TIMEOUT) { result.await() }
                ?: VkCallJoinResult.Failed("VK gave no TURN server in ${JOIN_TIMEOUT.inWholeSeconds}s")
        } finally {
            clicks.cancel()
            // Leaving the page leaves the call; the TURN credentials stay good for their lifetime.
            if (!rendererGone) {
                view.stopLoading()
                view.loadUrl("about:blank")
                view.onPause()
            }
            view.destroy()
        }
    }

    companion object {
        private const val BRIDGE = "WireTurnVkCall"
        private val JOIN_TIMEOUT = 30.seconds

        private val JOIN_PAGES = listOf(
            "https://m.vk.ru/call/join/",
            "https://vk.ru/call/join/",
            "https://m.vk.com/call/join/",
            "https://vk.com/call/join/"
        )
        private val VK_ORIGINS =
            setOf("https://m.vk.ru", "https://vk.ru", "https://m.vk.com", "https://vk.com")

        private val CALL_HASH = Regex("""^[A-Za-z0-9_-]{8,}$""")

        /** The call's id in [link]: a bare id, or the id at the end of a call/join address. */
        fun callHash(link: String): String? {
            val id =
                link.trim().substringAfterLast("/join/").substringBefore('?').substringBefore('#')
                    .trimEnd('/')
            return id.takeIf { CALL_HASH.matches(it) }
        }

        /** VK's sign-in pages - where a call page sends a WebView with no VK session. */
        fun isSignInPage(url: String?): Boolean {
            val uri = runCatching { (url ?: return false).toUri() }.getOrNull()
                ?: return false
            val host = uri.host.orEmpty().lowercase()
            return !(!host.endsWith("vk.ru") && !host.endsWith("vk.com")) && (host.startsWith("id.") || host.startsWith(
                "login."
            ) ||
                    uri.path.orEmpty().startsWith("/login"))
        }

        /** The "turn_server" object of a VK API response: {"username", "credential", "urls"}. */
        fun parseTurnServer(json: String): VkTurnCreds? = runCatching {
            val obj = JSONObject(json)
            val urls = when (val raw: Any? = obj.opt("urls")) {
                is JSONArray -> (0 until raw.length()).map { raw.optString(it) }
                is String -> listOf(raw)
                else -> emptyList()
            }.map(String::trim).filter(String::isNotEmpty)
            val user = obj.optString("username")
            val pass = obj.optString("credential")
            if (user.isBlank() || pass.isBlank() || urls.isEmpty()) null
            else VkTurnCreds(user, pass, urls)
        }.getOrNull()

        // Hands the "turn_server" of any of the page's fetch/XHR responses to the bridge.
        private val INTERCEPTOR_JS = """
            (function() {
              if (window.__wireturnVkCall) return;
              window.__wireturnVkCall = true;
              function emit(text) {
                if (!text || text.indexOf('turn_server') < 0) return;
                try {
                  var data = JSON.parse(text);
                  var ts = data.turn_server || (data.response && data.response.turn_server);
                  if (ts && ts.username && ts.credential && ts.urls) $BRIDGE.onTurnServer(JSON.stringify(ts));
                } catch (e) {}
              }
              var origFetch = window.fetch;
              if (origFetch) window.fetch = function() {
                return origFetch.apply(this, arguments).then(function(response) {
                  try { response.clone().text().then(emit, function() {}); } catch (e) {}
                  return response;
                });
              };
              var origSend = XMLHttpRequest.prototype.send;
              XMLHttpRequest.prototype.send = function() {
                var xhr = this;
                xhr.addEventListener('load', function() {
                  try { if (xhr.responseType === '' || xhr.responseType === 'text') emit(xhr.responseText); } catch (e) {}
                });
                return origSend.apply(this, arguments);
              };
            })();
        """.trimIndent()

        // Clicks the call page's join button - "continue in browser" first where VK offers its app.
        private const val AUTO_JOIN_JS = """
            (function() {
              var wanted = ['продолжить в браузере', 'continue in browser', 'присоединиться', 'войти в звонок', 'join'];
              var refused = ['приложени', ' app'];
              var nodes = document.querySelectorAll('button, a, [role="button"]');
              for (var w = 0; w < wanted.length; w++) {
                for (var i = 0; i < nodes.length; i++) {
                  var el = nodes[i];
                  var t = (el.innerText || el.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim().toLowerCase();
                  if (!t || t.length > 60 || t.indexOf(wanted[w]) < 0) continue;
                  if (refused.some(function(r) { return (' ' + t).indexOf(r) >= 0; })) continue;
                  el.click();
                  return t;
                }
              }
              return '';
            })();
        """

        // "signin" for a sign-in form, "404" for VK's page-not-found, "" otherwise.
        private const val PAGE_STATE_JS = """
            (function() {
              if (document.querySelector('input[type="password"]')) return 'signin';
              var t = document.body ? document.body.innerText : '';
              if (t.indexOf('Такой страницы нет') >= 0 || t.indexOf('Страница не найдена') >= 0) return '404';
              return '';
            })();
        """
    }
}

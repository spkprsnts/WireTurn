package com.wireturn.app.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.SystemClock
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wireturn.app.AppLogsState
import com.wireturn.app.R
import com.wireturn.app.data.kernel.OpenFluxCookieStore
import kotlinx.coroutines.delay

/**
 * OpenFlux's Yandex check (kernel/OpenFluxChecks): the carrier's document, opened from the core's
 * address (the app stays out of its own VPN) as the core, for the user to pass the SmartCaptcha
 * Yandex shows there. Passed once the page settles on a regular page with a new "spravka" - the
 * cookie Yandex leaves for a passed check, which is what gets the core through: [onCookies] gets
 * the document's cookies, passed. A page Yandex let through without a check may still hold one
 * the core lacks (one from the other Yandex carrier's check - the core keeps a store per carrier,
 * seen live), so those go too, once, not passed: the dialog stays, for a check to come or the
 * carrier to come up (which ends it) - closing then only had the core ask again, the dialog
 * coming and going (seen live). The core asking on after that has OpenFluxChecks load it anew. A
 * check page Yandex keeps answering with a bare 403 ends the same way.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YandexCheckDialog(
    docUrl: String,
    onCookies: (jar: Map<String, String>, passed: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var loading by remember { mutableStateOf(true) }
    var pageUrl by remember { mutableStateOf("") }
    var gaveUp by remember { mutableStateOf(false) }
    val currentOnCookies by rememberUpdatedState(onCookies)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val spravkaBefore = remember(docUrl) { spravka(docUrl) }

    LaunchedEffect(docUrl) {
        var settledSince = 0L
        var offered = false
        while (true) {
            delay(300)
            val url = pageUrl
            val now = SystemClock.elapsedRealtime()
            if (gaveUp) {
                currentOnCookies(cookies(docUrl, url), false)
                break
            }
            if (loading || !url.startsWith("https://") || isCheckpoint(url)) {
                settledSince = 0L
                continue
            }
            if (settledSince == 0L) settledSince = now
            if (now - settledSince < SETTLE_MS) continue
            if (spravka(docUrl).let { it != null && it != spravkaBefore }) {
                currentOnCookies(cookies(docUrl, url), true)
                break
            }
            if (!offered) {
                offered = true
                currentOnCookies(cookies(docUrl, url), false)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.yandex_check_title),
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = stringResource(R.string.yandex_check_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            painter = painterResource(R.drawable.close_24px),
                            contentDescription = stringResource(R.string.btn_close)
                        )
                    }
                }
                if (loading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                // The core's agent, for the whole check: one passed as the WebView
                                // itself didn't get the core through (seen live).
                                settings.userAgentString = CORE_USER_AGENT
                                var retries = 0

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        loading = newProgress < 100
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        super.onPageStarted(view, url, favicon)
                                        loading = true
                                        pageUrl = url.orEmpty()
                                    }

                                    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                        super.doUpdateVisitedHistory(view, url, isReload)
                                        pageUrl = url.orEmpty()
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        loading = false
                                        pageUrl = url.orEmpty()
                                    }

                                    // The check page now and then comes as a bare 403, whichever
                                    // the agent (seen live) - the next load of the document mostly
                                    // gets a check that opens.
                                    override fun onReceivedHttpError(
                                        view: WebView,
                                        request: WebResourceRequest,
                                        errorResponse: WebResourceResponse
                                    ) {
                                        if (!request.isForMainFrame || !isCheckpoint(request.url.toString())) return
                                        if (retries >= CHECK_RETRIES) {
                                            gaveUp = true
                                            return
                                        }
                                        retries++
                                        AppLogsState.addLog(
                                            "Yandex check: HTTP ${errorResponse.statusCode} on the check page, loading the document again ($retries/$CHECK_RETRIES)"
                                        )
                                        view.postDelayed({ view.loadUrl(docUrl) }, RETRY_DELAY_MS)
                                    }

                                    // The renderer crashed or was killed for memory: this WebView is
                                    // dead, and unhandled that takes the app down too.
                                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                                        currentOnDismiss()
                                        return true
                                    }

                                    // Web pages only - no intents or app links out of here.
                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                                        request.url.scheme !in setOf("http", "https")
                                }
                                loadUrl(docUrl)
                            }
                        },
                        onRelease = { it.destroy() }
                    )
                }
            }
        }
    }
}

// How long the page has to stay on a regular page to count as passed (OpenFlux's CaptchaBrowser).
private const val SETTLE_MS = 1_500L

// See onReceivedHttpError.
private const val CHECK_RETRIES = 3
private const val RETRY_DELAY_MS = 1_500L

// The agent the core's Yandex carriers ask with (yandex.go's fetchDocInfo, vyandex.go's
// volgaUserAgent), which OpenFlux's own apps give their Yandex pages too.
private const val CORE_USER_AGENT =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10.15; rv:153.0) Gecko/20100101 Firefox/153.0"

// The SmartCaptcha (its page, and the answer's), or the sign-in a document closed to guests sends to.
private fun isCheckpoint(url: String) =
    "showcaptcha" in url || "checkcaptcha" in url || "passport.yandex" in url

// WebView doesn't say a cookie's domain: the document's host first, as the core asks it.
private fun cookies(docUrl: String, pageUrl: String): Map<String, String> {
    val cookies = CookieManager.getInstance()
    val jar = linkedMapOf<String, String>()
    for (url in listOf(docUrl, pageUrl).distinct()) {
        OpenFluxCookieStore.parseHeader(cookies.getCookie(url))
            .forEach { (name, value) -> jar.putIfAbsent(name, value) }
    }
    return jar
}

// What Yandex leaves (on .yandex.ru) once its check is passed.
private fun spravka(docUrl: String): String? =
    OpenFluxCookieStore.parseHeader(CookieManager.getInstance().getCookie(docUrl))["spravka"]

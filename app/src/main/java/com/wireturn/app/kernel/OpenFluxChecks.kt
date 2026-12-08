package com.wireturn.app.kernel

import android.os.SystemClock
import com.wireturn.app.CaptchaSession
import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.data.kernel.OpenFluxCookieStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * OpenFlux's Yandex check: Yandex answering a document carrier with a SmartCaptcha (the PoW one
 * the core gets through itself). The user passes it as the document page in the app's browser
 * (YandexCheckDialog), and the cookies it leaves go to the core: a live one takes them over
 * --ipc-socket and goes on at once (yandex.go waits for them, a Session retries vyandex's start),
 * one already gone (vyandex without a key fails Start() with it) finds them in its cookie store on
 * the next start. Either way the core keeps them there for the runs after.
 *
 * Only the client's own check: the exit's would have to be passed from the exit's address, through
 * a tunnel that isn't up without it.
 */
object OpenFluxChecks {
    /** The carriers that raise one (boards only knows the PoW captcha, the rest none). */
    val TRANSPORTS = setOf("yandex", "vyandex")

    /** Their sentinel error (yandex.go's ErrCaptchaRequired), in every line that reports it. */
    private const val CAPTCHA_REQUIRED = "yandex docs: captcha required"

    /**
     * The PoW captcha Yandex didn't take from the core (captcha.go: "captcha solve: captcha POST
     * unexpected status 403", seen live) - a browser gets through it on its own, so it's a check
     * too, as the core's own node wizard counts it.
     */
    private const val CAPTCHA_REJECTED = "captcha solve:"

    /** Whether a (lowercased) log line of one of [TRANSPORTS] asks for a check. */
    fun asksForCheck(lower: String): Boolean = CAPTCHA_REQUIRED in lower || CAPTCHA_REJECTED in lower

    // Unique across runs: a check outlives its run, and CaptchaActivity keys its page by the id.
    private val ids = AtomicLong(System.currentTimeMillis())

    @Volatile
    private var live: OpenFluxIpc? = null

    // The check whose page settled without a pass (submit's passed = false), and when.
    @Volatile
    private var unpassed: Pair<Long, Long>? = null

    /** Holds this run's IPC connection while its core is up (Kernel.onStarted). */
    suspend fun serve(socketName: String) = withContext(Dispatchers.IO) {
        val ipc = OpenFluxIpc.connect(socketName) ?: return@withContext
        live = ipc
        try {
            ipc.drain()
        } finally {
            if (live === ipc) live = null
            ipc.close()
        }
    }

    /**
     * Asks the user to pass the check on [docUrl] - unless one is waiting already. One whose page
     * already settled without a pass, the core still asking a while after, is done with: what it
     * gave didn't get the core through, and left up it held off every check after - a network
     * change (Yandex's pass is bound to the address) found no dialog to pass it in (seen live).
     * The new one loads the page again, for the check Yandex shows now.
     */
    fun request(ctx: KernelLogContext, transport: String, docUrl: String) {
        val pending = CoreServiceState.captchaSession.value
        if (pending?.yandexCheckTransport != null && !settledLongAgo(pending.sessionId)) return
        if (CoreServiceState.status.value is CoreStatus.Suppressed) return
        requestCaptcha(
            ctx,
            CaptchaSession(docUrl, ids.incrementAndGet(), yandexCheckTransport = transport)
        )
    }

    /**
     * What [session]'s check left: to the live core, else into its store. Blocking. Not [passed]:
     * cookies from a page let through without a check, which may get the core through or not - the
     * check stays up until the carrier comes up (OpenFluxKernel's connectedAfterCheck).
     */
    fun submit(filesDir: File, session: CaptchaSession, jar: Map<String, String>, passed: Boolean = true) {
        val transport = session.yandexCheckTransport ?: return
        if (!passed) {
            unpassed = session.sessionId to SystemClock.elapsedRealtime()
        } else if (CoreServiceState.captchaSession.value?.sessionId == session.sessionId) {
            CoreServiceState.setCaptchaSession(null)
        }
        if (jar.isEmpty() || live?.offerCookies(transport, jar) == true) return
        OpenFluxCookieStore.merge(OpenFluxCookieStore.file(filesDir, transport), session.url, jar)
    }

    // Long enough for the core to try what the page gave (yandex.go asks again every 30s).
    private const val RENEW_AFTER_MS = 30_000L

    private fun settledLongAgo(sessionId: Long): Boolean {
        val (id, at) = unpassed ?: return false
        return id == sessionId && SystemClock.elapsedRealtime() - at >= RENEW_AFTER_MS
    }
}

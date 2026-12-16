package com.wireturn.app

import com.wireturn.app.data.ClientConfig
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Сессия ручной капчи. sessionId позволяет диалогу различать соседние
 * капча-сессии с одинаковым URL и пересоздавать WebView через `key(sessionId)`.
 *
 * needsResultToken: qWDTT and CSQTT - the solved token has to be forwarded back to the core over
 * stdin, so the dialog must reliably capture it even across a same-webview navigation (VK's own
 * completion redirect) - see CaptchaWebViewDialog's useNativeBridge doc.
 *
 * partial: the tunnel still carries traffic over its other worker groups (a group asks for a
 * captcha while re-fetching credentials) - the status stays as it is and nothing pops up on its
 * own; HomeScreen's card and the captcha notification lead to the dialog instead.
 */
data class CaptchaSession(
    val url: String,
    val sessionId: Long,
    val needsResultToken: Boolean = false,
    val partial: Boolean = false,
    // OpenFlux's Yandex check on this carrier: [url] is its document, passed in YandexCheckDialog.
    // It outlives its run - see kernel/OpenFluxChecks.
    val yandexCheckTransport: String? = null
)

sealed class CoreStatus {
    data object Idle : CoreStatus()
    data object Starting : CoreStatus()
    data object Connecting : CoreStatus()
    data object Connected : CoreStatus()
    data object Suppressed : CoreStatus()
    /** [turningOff]: the tunnel is being turned off, not stopped to come straight back (a
     *  profile or network switch, a planned restart). */
    data class Stopping(val turningOff: Boolean = false) : CoreStatus()
    data object WaitingForNetwork : CoreStatus()
    data class CaptchaRequired(val session: CaptchaSession) : CoreStatus()
    data class Error(val message: String) : CoreStatus()
}

/**
 * Централизованное состояние прокси-сервиса.
 * Публичный API — только read-only Flow, мутация через явные методы.
 */
object CoreServiceState {

    data class RunningSession(
        val clientConfig: ClientConfig,
        val profileName: String
    )

    private val scope =
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)

    private val _status = MutableStateFlow<CoreStatus>(CoreStatus.Idle)
    val status: StateFlow<CoreStatus> = _status.asStateFlow()

    private val _coreFailed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val coreFailed: SharedFlow<Unit> = _coreFailed.asSharedFlow()

    private val _captchaSession = MutableStateFlow<CaptchaSession?>(null)
    val captchaSession: StateFlow<CaptchaSession?> = _captchaSession.asStateFlow()

    // Solved-captcha token, tagged by sessionId so a kernel that needs the token back (qWDTT,
    // CSQTT, over stdin) can match it to the request it actually made.
    private val _captchaResult = MutableSharedFlow<Pair<Long, String>>(extraBufferCapacity = 1)
    val captchaResult: SharedFlow<Pair<Long, String>> = _captchaResult.asSharedFlow()

    private val _session = MutableStateFlow<RunningSession?>(null)
    val session: StateFlow<RunningSession?> = _session.asStateFlow()

    private val _statusText = MutableStateFlow<String?>(null)
    val statusText: StateFlow<String?> = _statusText.asStateFlow()

    // Non-null only while the watchdog is backing off between crash retries - this is the ONLY
    // thing "Restarting" means. Hot-reload, dual-route wake, profile/kernel switch and
    // network-loss recovery are deliberate, not a failure being retried, so they just show
    // Connecting/Starting like any other connection attempt.
    // max: null with the eternal watchdog (WatchdogSettings.eternal) - no limit to show.
    data class RestartAttempt(val attempt: Int, val max: Int?) {
        fun label(context: android.content.Context): String =
            if (max != null) context.getString(
                R.string.notification_restart,
                attempt,
                max
            )
            else context.getString(R.string.notification_restart_eternal, attempt)
    }

    private val _restartAttempt = MutableStateFlow<RestartAttempt?>(null)
    val restartAttempt: StateFlow<RestartAttempt?> = _restartAttempt.asStateFlow()

    // The running session's WatchdogSettings.eternal (CoreService keeps it current): an Error is
    // then a failed attempt the watchdog retries, not the end of the session - nothing should stop
    // the service, Xray or the VPN over it. False while no session runs.
    private val _errorsRetried = MutableStateFlow(false)
    val errorsRetried: StateFlow<Boolean> = _errorsRetried.asStateFlow()

    fun setErrorsRetried(retried: Boolean) {
        _errorsRetried.value = retried
    }

    // Kernel TUN mode (usesNativeTun) has no hev to read traffic counters from - they come from
    // the kernel's own periodic stats line instead. Null outside that mode; `at` (elapsedRealtime
    // of the sample) is 0 until the first one arrives.
    data class NativeTunTraffic(val rxBytes: Long, val txBytes: Long, val at: Long)

    private val _nativeTunTraffic = MutableStateFlow<NativeTunTraffic?>(null)
    val nativeTunTraffic: StateFlow<NativeTunTraffic?> = _nativeTunTraffic.asStateFlow()

    val isRunning: StateFlow<Boolean> = _status.map { it !is CoreStatus.Idle }
        .stateIn(scope, kotlinx.coroutines.flow.SharingStarted.Eagerly, false)

    val isWorking: StateFlow<Boolean> =
        _status.map { it is CoreStatus.Connected || it is CoreStatus.Suppressed }
            .stateIn(scope, kotlinx.coroutines.flow.SharingStarted.Eagerly, false)

    fun setStatus(newStatus: CoreStatus) {
        // A watchdog attempt ends with any final status - turning off mid-backoff included, or
        // the button would read "Restarting" over Stopping until the service is gone.
        if (newStatus is CoreStatus.Idle || newStatus is CoreStatus.Error ||
            newStatus is CoreStatus.Connected || newStatus is CoreStatus.Suppressed ||
            (newStatus is CoreStatus.Stopping && newStatus.turningOff)
        ) {
            _restartAttempt.value = null
        }
        if (newStatus is CoreStatus.Idle) {
            _session.value = null
            _statusText.value = null
            _captchaSession.value = null
            _nativeTunTraffic.value = null
        }
        if (newStatus is CoreStatus.CaptchaRequired) {
            _captchaSession.value = newStatus.session
        }
        _status.value = newStatus
    }

    fun setRestartAttempt(attempt: RestartAttempt?) {
        _restartAttempt.value = attempt
    }

    fun setNativeTunTraffic(traffic: NativeTunTraffic?) {
        _nativeTunTraffic.value = traffic
    }

    fun setStatusText(text: String?) {
        _statusText.value = text
    }

    fun setSession(session: RunningSession?) {
        _session.value = session
    }

    fun emitFailed(message: String) {
        _coreFailed.tryEmit(Unit)
        setStatus(CoreStatus.Error(message))
    }

    fun submitCaptchaResult(sessionId: Long, token: String) {
        _captchaResult.tryEmit(sessionId to token)
    }

    fun setCaptchaSession(session: CaptchaSession?) {
        _captchaSession.value = session
        when {
            session == null -> if (_status.value is CoreStatus.CaptchaRequired) setStatus(CoreStatus.Connecting)
            // Partial means the tunnel is up - a blocking captcha it replaces gives way to that.
            session.partial -> if (_status.value is CoreStatus.CaptchaRequired) setStatus(CoreStatus.Connected)
            else -> setStatus(CoreStatus.CaptchaRequired(session))
        }
    }
}

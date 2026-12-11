package com.wireturn.app.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.wireturn.app.AppLogsState
import com.wireturn.app.CoreService
import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.CoreTileService
import com.wireturn.app.HevSocks5Tunnel
import com.wireturn.app.LogLevel
import com.wireturn.app.R
import com.wireturn.app.VpnServiceState
import com.wireturn.app.XrayService
import com.wireturn.app.XrayServiceState
import com.wireturn.app.data.AppPreferences
import com.wireturn.app.data.AutoLaunchSettings
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.Profile
import com.wireturn.app.data.ThemeMode
import com.wireturn.app.data.VlessConfig
import com.wireturn.app.data.VpnSettings
import com.wireturn.app.data.WatchdogSettings
import com.wireturn.app.data.WgConfig
import com.wireturn.app.data.XrayConfig
import com.wireturn.app.data.XraySettings
import com.wireturn.app.data.kernel.FreeTurnConfig
import com.wireturn.app.data.kernel.OlcrtcConfig
import com.wireturn.app.data.kernel.OpenFluxConfig
import com.wireturn.app.data.kernel.QwdttConfig
import com.wireturn.app.data.kernel.TurnableConfig
import com.wireturn.app.data.kernel.WebdavConfig
import com.wireturn.app.domain.AppUpdater
import com.wireturn.app.domain.CoreManager
import com.wireturn.app.domain.ProfileManager
import com.wireturn.app.domain.activeLocalSocksProxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.Proxy
import kotlin.system.measureTimeMillis
import kotlin.time.Duration.Companion.milliseconds

@OptIn(kotlinx.coroutines.FlowPreview::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = AppPreferences(application)
    private val coreManager = CoreManager(application)
    private val appUpdater = AppUpdater(application)
    private val geoAssetsManager = com.wireturn.app.domain.GeoAssetsManager(application)
    private val profileManager = ProfileManager.get(application)
    private val onAutoSelect: (Profile) -> Unit = { selectProfileAndRestart(it.id, it) }

    init {
        profileManager.addAutoSelectListener(onAutoSelect)
    }

    val coreState: StateFlow<CoreState> = coreManager.coreState
    val logs: StateFlow<List<AppLogsState.LogEntry>> = AppLogsState.logs
    val updateState: StateFlow<UpdateState> = appUpdater.state
    val updateProgress: StateFlow<Int> = appUpdater.downloadProgress
    val geoAssetsState: StateFlow<GeoAssetsState> = geoAssetsManager.state
    val geoAssetsProgress: StateFlow<Int> = geoAssetsManager.downloadProgress
    val geoAssetsInstalledTick: StateFlow<Int> = geoAssetsManager.installedTick

    private val _isInitialized = MutableStateFlow(false)
    val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    private val _onboardingDone = MutableStateFlow(false)
    val onboardingDone: StateFlow<Boolean> = _onboardingDone.asStateFlow()

    private val _themeMode = MutableStateFlow(ThemeMode.SYSTEM)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _dynamicTheme = MutableStateFlow(true)
    val dynamicTheme: StateFlow<Boolean> = _dynamicTheme.asStateFlow()

    private val _clientConfig = MutableStateFlow(ClientConfig())
    val clientConfig: StateFlow<ClientConfig> = _clientConfig.asStateFlow()

    private val _batteryNotificationDismissed = MutableStateFlow(false)
    val batteryNotificationDismissed: StateFlow<Boolean> =
        _batteryNotificationDismissed.asStateFlow()

    private val _appsExclusionHintShown = MutableStateFlow(false)
    val appsExclusionHintShown: StateFlow<Boolean> = _appsExclusionHintShown.asStateFlow()

    private val _allowUnstableUpdates = MutableStateFlow(false)
    val allowUnstableUpdates: StateFlow<Boolean> = _allowUnstableUpdates.asStateFlow()

    private val _waitForNetwork = MutableStateFlow(true)
    val waitForNetwork: StateFlow<Boolean> = _waitForNetwork.asStateFlow()

    private val _restartOnNetworkChange = MutableStateFlow(false)
    val restartOnNetworkChange: StateFlow<Boolean> = _restartOnNetworkChange.asStateFlow()

    private val _captchaStyleMod = MutableStateFlow(true)
    val captchaStyleMod: StateFlow<Boolean> = _captchaStyleMod.asStateFlow()

    private val _captchaForceTint = MutableStateFlow(true)
    val captchaForceTint: StateFlow<Boolean> = _captchaForceTint.asStateFlow()

    private val _partialCaptchaAlerts = MutableStateFlow(true)
    val partialCaptchaAlerts: StateFlow<Boolean> = _partialCaptchaAlerts.asStateFlow()

    private val _intentApiEnabled = MutableStateFlow(false)
    val intentApiEnabled: StateFlow<Boolean> = _intentApiEnabled.asStateFlow()

    val privacyMode: StateFlow<Boolean> = prefs.privacyModeFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = false
    )

    val logsMinLevel: StateFlow<LogLevel> = prefs.logsMinLevelFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = LogLevel.INFO
    )

    val profilesGestureEnabled: StateFlow<Boolean> = prefs.profilesGestureEnabledFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = true
    )

    private val _appLanguage = MutableStateFlow("system")
    val appLanguage: StateFlow<String> = _appLanguage.asStateFlow()

    // Blank = DEFAULT_PING_URL (see checkProxyPing()).
    private val _pingUrl = MutableStateFlow("")
    val pingUrl: StateFlow<String> = _pingUrl.asStateFlow()

    // "auto" (default, tries them all in order), "ipwhois", "ipsb", "ipapico", "ipinfo", or
    // "cloudflare" - see checkExitCountry()/resolveCountryViaMethod().
    private val _countryDetectionMethod = MutableStateFlow("auto")
    val countryDetectionMethod: StateFlow<String> = _countryDetectionMethod.asStateFlow()

    private val _wgConfig = MutableStateFlow(WgConfig())
    val wgConfig: StateFlow<WgConfig> = _wgConfig.asStateFlow()

    private val _xrayConfig = MutableStateFlow(XrayConfig())
    val xrayConfig: StateFlow<XrayConfig> = _xrayConfig.asStateFlow()

    private val _vpnSettings = MutableStateFlow(VpnSettings())
    val vpnSettings: StateFlow<VpnSettings> = _vpnSettings.asStateFlow()

    private val _xraySettings = MutableStateFlow(XraySettings())
    val xraySettings: StateFlow<XraySettings> = _xraySettings.asStateFlow()

    private val _vlessConfig = MutableStateFlow(VlessConfig())
    val vlessConfig: StateFlow<VlessConfig> = _vlessConfig.asStateFlow()

    private val _autoLaunchSettings = MutableStateFlow(AutoLaunchSettings())
    val autoLaunchSettings: StateFlow<AutoLaunchSettings> = _autoLaunchSettings.asStateFlow()

    private val _watchdogSettings = MutableStateFlow(WatchdogSettings())
    val watchdogSettings: StateFlow<WatchdogSettings> = _watchdogSettings.asStateFlow()

    val profiles: StateFlow<List<Profile>> = profileManager.profiles
    val currentProfileId: StateFlow<String> = profileManager.currentProfileId
    val subscriptions: StateFlow<List<com.wireturn.app.data.Subscription>> =
        profileManager.subscriptions
    val updatingSubIds: StateFlow<Set<String>> = profileManager.updatingSubIds

    // The selected profile's subscription's settings in effect - the screens note what it sets
    // (see SubscriptionSettings). The settings flows above stay the user's own.
    val activeSubscriptionSettings: StateFlow<com.wireturn.app.data.ActiveSubscriptionSettings?> =
        prefs.activeSubscriptionSettingsFlow.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // The selected profile, when it's a full Xray config (a JSON subscription's) - the settings
    // its config overrides are shown as such.
    val activeXrayConfigProfile: StateFlow<com.wireturn.app.data.kernel.ActiveXrayConfigProfile?> =
        combine(currentProfileId, profiles) { id, list ->
            val profile = list.find { it.id == id }
            val config = (profile?.kernelConfig as? KernelConfig.Xray)?.config?.takeIf { it.isJson }
            config?.let { profile.name to it.json }
        }.distinctUntilChanged().map { selected ->
            // Parsed only when the selected config changes - not on every refresh or rename -
            // and off the main thread: it can be hundreds of KB.
            val (name, json) = selected ?: return@map null
            val config = com.wireturn.app.data.kernel.XrayJsonConfig.parse(json) ?: return@map null
            com.wireturn.app.data.kernel.ActiveXrayConfigProfile(
                profileName = name,
                hasDns = com.wireturn.app.data.kernel.XrayJsonConfig.hasDns(config),
                needsGeo = com.wireturn.app.data.kernel.XrayJsonConfig.needsGeo(json)
            )
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // Geo categories the last Xray run went without (see XrayServiceState.MissingGeo).
    val missingGeo: StateFlow<XrayServiceState.MissingGeo?> =
        XrayServiceState.missingGeo

    // What runs - the user's VPN settings with the subscription's over them: what the home screen
    // shows and what the VPN consent before a start goes by. vpnSettings is what the screens edit.
    val effectiveVpnSettings: StateFlow<VpnSettings> =
        prefs.vpnSettingsFlow.stateIn(viewModelScope, SharingStarted.Eagerly, VpnSettings())

    val vpnStopOnRevoke: StateFlow<Boolean> =
        prefs.vpnStopOnRevokeFlow.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    // A subscription that sends app settings the user hasn't answered about yet - the home screen asks.
    val subscriptionAskingForSettings: StateFlow<com.wireturn.app.data.Subscription?> =
        profileManager.subscriptions
            .map { subs -> subs.firstOrNull { !it.settingsAsked && !it.settings.isEmpty } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun answerSubscriptionSettings(id: String, allowed: Boolean) {
        profileManager.updateSubscription(id) {
            it.copy(
                settingsAllowed = allowed,
                settingsAsked = true
            )
        }
    }

    val profileCountries: StateFlow<Map<String, String>> = profileManager.profileCountries
    val profilePings: StateFlow<Map<String, Long>> = profileManager.profilePings

    private val xrayLinkTester = com.wireturn.app.domain.XrayLinkTester(application)
    private val pingTestJobs = mutableMapOf<String, Job>()
    private val _testingSubIds = MutableStateFlow<Set<String>>(emptySet())

    /** Subscriptions whose Xray profiles are being pinged right now - see [testSubscriptionPings]. */
    val testingSubIds: StateFlow<Set<String>> = _testingSubIds.asStateFlow()
    private val _pingingProfileIds = MutableStateFlow<Set<String>>(emptySet())

    /** Profiles still waiting for their result in a running check - the list shows them as such. */
    val pingingProfileIds: StateFlow<Set<String>> = _pingingProfileIds.asStateFlow()

    /**
     * Pings every Xray-only profile of subscription [subId] straight through its server (see
     * XrayLinkTester) and records each result like a ping measured through the tunnel - a
     * failure as ProfileManager.PING_FAILED. Profiles on a kernel need their tunnel up to be
     * tested at all, so they are left as they are.
     */
    fun testSubscriptionPings(subId: String) {
        val targets = xrayPingTargets(profiles.value.filter { it.subscriptionId == subId })
        val subName = subscriptions.value.find { it.id == subId }?.name.orEmpty()
        runPingCheck(
            jobKey = subId,
            targets = targets,
            label = subName,
            subId = subId,
            settingsSubId = subId
        )
    }

    /** One Xray-only profile's ping, from its own menu - the same check as for a subscription. */
    fun testProfilePing(profileId: String) {
        val profile = profiles.value.find { it.id == profileId } ?: return
        // Already in a running check (its subscription's, or its own) - that one answers it.
        if (profileId in _pingingProfileIds.value) return
        runPingCheck(
            jobKey = "profile:$profileId",
            targets = xrayPingTargets(listOf(profile)),
            label = profile.name,
            subId = null,
            settingsSubId = profile.subscriptionId
        )
    }

    private fun xrayPingTargets(list: List<Profile>): List<Pair<String, com.wireturn.app.domain.XrayLinkTester.Target>> =
        list.mapNotNull { p ->
            val config = (p.kernelConfig as? KernelConfig.Xray)?.config ?: return@mapNotNull null
            when {
                config.isJson -> p.id to com.wireturn.app.domain.XrayLinkTester.Target.Config(config.json)
                config.link.isNotBlank() -> p.id to com.wireturn.app.domain.XrayLinkTester.Target.Link(
                    config.link
                )

                else -> null
            }
        }

    private fun runPingCheck(
        jobKey: String,
        targets: List<Pair<String, com.wireturn.app.domain.XrayLinkTester.Target>>,
        label: String,
        subId: String?,
        settingsSubId: String?
    ) {
        if (pingTestJobs[jobKey]?.isActive == true || targets.isEmpty()) return
        // The settings these profiles connect with: their subscription's over the user's, whichever
        // profile is selected now (its fragmentation can be what lets them through at all).
        val settings = subscriptions.value.find { it.id == settingsSubId }?.settingsInEffect
            ?.applyTo(xraySettings.value) ?: xraySettings.value
        if (subId != null) _testingSubIds.update { it + subId }
        _pingingProfileIds.update { it + targets.map { t -> t.first } }
        AppLogsState.addLog("Availability check: ${targets.size} profile(s) of \"$label\"")
        pingTestJobs[jobKey] = viewModelScope.launch {
            val pending = mutableMapOf<String, Long>()
            var lastFlush = System.currentTimeMillis()
            var ok = 0
            var failed = 0
            try {
                xrayLinkTester.test(
                    targets = targets.map { it.second },
                    pingUrl = _pingUrl.value.ifBlank { DEFAULT_PING_URL },
                    settings = settings,
                    useCustomCerts = clientConfig.value.useCustomCerts,
                    concurrency = settings.pingCheckConcurrency
                ) { index, result ->
                    val ms = when (result) {
                        is com.wireturn.app.domain.XrayLinkTester.Result.Ok -> {
                            ok++; result.ms
                        }

                        is com.wireturn.app.domain.XrayLinkTester.Result.Failed -> {
                            failed++; ProfileManager.PING_FAILED
                        }
                    }
                    synchronized(pending) { pending[targets[index].first] = ms }
                    // A write about once a second, so the list fills in as results come.
                    if (System.currentTimeMillis() - lastFlush >= 1_000) {
                        lastFlush = System.currentTimeMillis()
                        val batch =
                            synchronized(pending) { pending.toMap().also { pending.clear() } }
                        launch {
                            profileManager.saveProfilePings(batch)
                            // Its indicator gives way only once the result is there to replace it.
                            _pingingProfileIds.update { it - batch.keys }
                        }
                    }
                }
                AppLogsState.addLog("Availability check of \"$label\" done: $ok available, $failed unavailable")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) {
                    AppLogsState.addLog("Availability check of \"$label\" stopped")
                } else {
                    AppLogsState.addLog("Availability check of \"$label\" failed: ${e.message}")
                }
            } finally {
                withContext(kotlinx.coroutines.NonCancellable) {
                    profileManager.saveProfilePings(synchronized(pending) { pending.toMap() })
                }
                pingTestJobs.remove(jobKey)
                if (subId != null) _testingSubIds.update { it - subId }
                // Finished or stopped: whatever didn't answer by now keeps its previous ping.
                _pingingProfileIds.update { it - targets.map { t -> t.first }.toSet() }
            }
        }
    }

    fun stopSubscriptionPingTest(subId: String) {
        pingTestJobs[subId]?.cancel()
    }

    val isArchitectureSupported: Boolean = Build.SUPPORTED_ABIS.any {
        it == "arm64-v8a" || it == "x86_64" || it == "armeabi-v7a" || it == "x86"
    }
    val deviceArchitecture: String = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"

    private val _proxyPing = MutableStateFlow<PingResult?>(null)
    val proxyPing: StateFlow<PingResult?> = _proxyPing.asStateFlow()

    private val _proxyTransfer = MutableStateFlow<TransferResult?>(null)
    val proxyTransfer: StateFlow<TransferResult?> = _proxyTransfer.asStateFlow()

    // Kernel TUN mode: no local SOCKS5 to measure ping through (see activeLocalSocksProxy).
    val isNativeTun: StateFlow<Boolean> = CoreServiceState.nativeTunTraffic
        .map { it != null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _isHomeScreenActive = MutableStateFlow(false)

    private var pingJob: Job? = null
    private var countryJob: Job? = null
    private var metricsJob: Job? = null

    sealed class PingResult {
        object Loading : PingResult()
        data class Success(val ms: Long) : PingResult()
        object Error : PingResult()
    }

    data class TransferResult(
        val rx: Long,
        val tx: Long,
        val rxSpeed: Long = 0,
        val txSpeed: Long = 0
    )

    private var lastRx = 0L
    private var lastTx = 0L
    private var lastMetricsTime = 0L
    private var lastNativeSampleAt = 0L

    // Used to read hev-socks5-tunnel's own traffic counters when VPN mode is active without Xray -
    // native state is process-global, so any instance works regardless of which service created it.
    private val hevTunnel by lazy { HevSocks5Tunnel() }


    init {
        viewModelScope.launch {
            _onboardingDone.value = prefs.onboardingDoneFlow.first()
            _themeMode.value = prefs.themeModeFlow.first()
            _dynamicTheme.value = prefs.dynamicThemeFlow.first()
            _clientConfig.value = prefs.clientConfigFlow.first()
            _xrayConfig.value = prefs.xrayConfigFlow.first()
            _wgConfig.value = prefs.wgConfigFlow.first()
            _vlessConfig.value = prefs.vlessConfigFlow.first()
            // The user's own: what the settings screens show and save (see AppPreferences).
            _xraySettings.value = prefs.userXraySettingsFlow.first()
            _vpnSettings.value = prefs.userVpnSettingsFlow.first()
            _batteryNotificationDismissed.value = prefs.batteryNotificationDismissedFlow.first()
            _appsExclusionHintShown.value = prefs.appsExclusionHintShownFlow.first()
            _allowUnstableUpdates.value = prefs.allowUnstableUpdatesFlow.first()
            _waitForNetwork.value = prefs.userWaitForNetworkFlow.first()
            _restartOnNetworkChange.value = prefs.restartOnNetworkChangeFlow.first()
            _captchaStyleMod.value = prefs.captchaStyleModFlow.first()
            _captchaForceTint.value = prefs.captchaForceTintFlow.first()
            _partialCaptchaAlerts.value = prefs.partialCaptchaAlertsFlow.first()
            _intentApiEnabled.value = prefs.intentApiEnabledFlow.first()
            prefs.clearLegacyVlessLinkHistory()
            prefs.removeDiscontinuedKernelProfiles().takeIf { it > 0 }?.let {
                AppLogsState.addLog("PaperFlux is no longer supported: removed $it profile(s)")
            }
            _appLanguage.value = prefs.appLanguageFlow.first()
            _autoLaunchSettings.value = prefs.autoLaunchSettingsFlow.first()
            _watchdogSettings.value = prefs.userWatchdogSettingsFlow.first()

            updateAutoLaunchJob(_autoLaunchSettings.value)
            applyLanguage(_appLanguage.value)

            _isInitialized.value = true

            // Migration: if ACTIVE keys are empty but we have profiles, activate current
            val currentProfiles = prefs.profilesFlow.first()
            if (currentProfiles.isNotEmpty()) {
                if (!prefs.hasActiveProfile()) {
                    val currentId = currentProfileId.value
                    val toActivate =
                        currentProfiles.find { it.id == currentId } ?: currentProfiles.first()
                    prefs.saveFullProfile(toActivate.id, toActivate)
                }
            }

            launch { prefs.onboardingDoneFlow.collect { _onboardingDone.value = it } }
            launch { prefs.themeModeFlow.collect { _themeMode.value = it } }
            launch { prefs.userVpnSettingsFlow.collect { _vpnSettings.value = it } }
            launch { prefs.dynamicThemeFlow.collect { _dynamicTheme.value = it } }
            launch { prefs.clientConfigFlow.collect { _clientConfig.value = it } }
            launch { prefs.xrayConfigFlow.collect { _xrayConfig.value = it } }
            launch { prefs.wgConfigFlow.collect { _wgConfig.value = it } }
            launch { prefs.vlessConfigFlow.collect { _vlessConfig.value = it } }
            launch { prefs.userXraySettingsFlow.collect { _xraySettings.value = it } }
            launch {
                prefs.batteryNotificationDismissedFlow.collect {
                    _batteryNotificationDismissed.value = it
                }
            }
            launch {
                prefs.appsExclusionHintShownFlow.collect {
                    _appsExclusionHintShown.value = it
                }
            }
            launch { prefs.allowUnstableUpdatesFlow.collect { _allowUnstableUpdates.value = it } }
            launch { prefs.userWaitForNetworkFlow.collect { _waitForNetwork.value = it } }
            launch {
                prefs.restartOnNetworkChangeFlow.collect {
                    _restartOnNetworkChange.value = it
                }
            }
            launch { prefs.captchaStyleModFlow.collect { _captchaStyleMod.value = it } }
            launch { prefs.captchaForceTintFlow.collect { _captchaForceTint.value = it } }
            launch { prefs.partialCaptchaAlertsFlow.collect { _partialCaptchaAlerts.value = it } }
            launch { prefs.intentApiEnabledFlow.collect { _intentApiEnabled.value = it } }
            launch { prefs.appLanguageFlow.collect { _appLanguage.value = it } }
            launch { prefs.pingUrlFlow.collect { _pingUrl.value = it } }
            launch {
                prefs.countryDetectionMethodFlow.collect {
                    _countryDetectionMethod.value = it
                }
            }
            launch {
                prefs.autoLaunchSettingsFlow.collect {
                    _autoLaunchSettings.value = it; updateAutoLaunchJob(it)
                }
            }
            launch { prefs.userWatchdogSettingsFlow.collect { _watchdogSettings.value = it } }

            launch {
                var isFirstEmission = true
                allowUnstableUpdates
                    .debounce(2_000.milliseconds)
                    .collect {
                        appUpdater.checkForUpdate(
                            silent = true,
                            allowUnstable = it,
                            force = !isFirstEmission
                        )
                        isFirstEmission = false
                    }
            }

        }

        viewModelScope.launch { coreManager.observeCoreLifecycle() }
        viewModelScope.launch { coreManager.observeCoreServiceStatus() }
        viewModelScope.launch { coreManager.observeCaptchaEvents() }
        viewModelScope.launch {
            delay(1_500.milliseconds)
            // Ping/stats work off Xray when it's running, or off VPN mode's own hev-socks5-tunnel
            // counters when VPN is up without Xray (e.g. straight OLCRTC/WEBDAV). Either source
            // switching mid-flight is handled per-tick inside startMetricsPoller()/checkProxyPing(),
            // so this only needs to fire on the false->true / true->false edge.
            combine(XrayServiceState.state, VpnServiceState.state) { xrayState, vpnState ->
                xrayState == XrayState.Running || xrayState == XrayState.DirectRoute || vpnState == VpnState.Running
            }.distinctUntilChanged().collect { active ->
                if (active) {
                    checkProxyPing(delayFirst = true)
                    startMetricsPoller()
                } else {
                    stopMetricsPoller()
                }
            }
        }
        viewModelScope.launch {
            coreState.map { it is CoreState.Connected || it is CoreState.Suppressed }
                .distinctUntilChanged()
                .collect { active -> if (active) checkExitCountry() }
        }
        coreManager.syncInitialState()
    }

    fun setHomeScreenActive(active: Boolean) {
        _isHomeScreenActive.value = active
    }

    private fun startMetricsPoller() {
        metricsJob?.cancel()
        metricsJob = viewModelScope.launch {
            while (true) {
                if (_isHomeScreenActive.value) {
                    val xrayState = XrayServiceState.state.value
                    val nativeTunTraffic = CoreServiceState.nativeTunTraffic.value
                    when {
                        // Same "Xray in the picture" test as activeLocalSocksProxy()/startVpnSupervisor() -
                        // Xray keeps priority from Starting onward, not just once fully Running, so the
                        // stats don't briefly attribute to VPN's own counters while Xray is still coming up.
                        xrayState != XrayState.Idle ->
                            XrayServiceState.statsSocketName.value?.let { updateXrayMetrics(it) }
                        // Kernel TUN mode: no hev in the path, the kernel's own counters instead.
                        nativeTunTraffic != null -> updateNativeTunMetrics(nativeTunTraffic)
                        VpnServiceState.state.value == VpnState.Running -> updateHevMetrics()
                        else -> _proxyTransfer.value = null
                    }
                }
                delay(1_000.milliseconds)
            }
        }
    }

    private fun stopMetricsPoller() {
        metricsJob?.cancel()
        metricsJob = null
        _proxyTransfer.value = null
        lastRx = 0L
        lastTx = 0L
        lastMetricsTime = 0L
        lastNativeSampleAt = 0L
    }

    /** rx/tx are cumulative byte counters; this turns a new sample into a TransferResult with speed. */
    private fun applyTransferSample(rx: Long, tx: Long) {
        // Monotonic: a wall-clock jump (NTP sync after a network change) would skew the speed.
        val now = android.os.SystemClock.elapsedRealtime()
        var rxSpeed = 0L
        var txSpeed = 0L
        if (lastMetricsTime in 1..<now) {
            val dt = (now - lastMetricsTime) / 1000.0
            if (dt > 0) {
                rxSpeed = ((rx - lastRx).coerceAtLeast(0) / dt).toLong()
                txSpeed = ((tx - lastTx).coerceAtLeast(0) / dt).toLong()
            }
        }
        lastRx = rx
        lastTx = tx
        lastMetricsTime = now
        _proxyTransfer.value = TransferResult(rx, tx, rxSpeed, txSpeed)
    }

    private suspend fun updateXrayMetrics(socketName: String) = withContext(Dispatchers.IO) {
        try {
            val socket = LocalSocket()
            socket.connect(LocalSocketAddress(socketName, LocalSocketAddress.Namespace.ABSTRACT))
            socket.outputStream.write("stats\n".toByteArray())
            val content = socket.inputStream.bufferedReader().readLine() ?: ""
            socket.close()
            if (content.isBlank()) return@withContext
            val json = com.google.gson.JsonParser.parseString(content).asJsonObject
            val rx = json.get("rx_bytes")?.asLong ?: 0L
            val tx = json.get("tx_bytes")?.asLong ?: 0L
            applyTransferSample(rx, tx)
        } catch (_: Exception) {
        }
    }

    /** TProxyGetStats() -> [tx_packets, tx_bytes, rx_packets, rx_bytes], see hev-jni.c. */
    private suspend fun updateHevMetrics() = withContext(Dispatchers.IO) {
        try {
            val stats = hevTunnel.TProxyGetStats()
            if (stats.size < 4) return@withContext
            applyTransferSample(rx = stats[3], tx = stats[1])
        } catch (_: Exception) {
        }
    }

    // The kernel logs a sample every ~3s - each is applied once, or the 1s polls in between would
    // read as zero speed. Until the first one, the last shown values just stay.
    private fun updateNativeTunMetrics(sample: CoreServiceState.NativeTunTraffic) {
        if (sample.at == 0L || sample.at == lastNativeSampleAt) return
        lastNativeSampleAt = sample.at
        applyTransferSample(rx = sample.rxBytes, tx = sample.txBytes)
    }

    override fun onCleared() {
        profileManager.removeAutoSelectListener(onAutoSelect)
        coreManager.destroy()
    }

    fun setDynamicTheme(enabled: Boolean) {
        viewModelScope.launch { prefs.setDynamicTheme(enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefs.setThemeMode(mode) }
    }

    fun setLogsMinLevel(level: LogLevel) {
        // Right away rather than via WireTurnApp's prefs collector, so the open Logs screen
        // updates without waiting on the DataStore write.
        AppLogsState.setMinLevel(level)
        viewModelScope.launch { prefs.setLogsMinLevel(level) }
    }

    fun setPrivacyMode(enabled: Boolean) {
        viewModelScope.launch { prefs.setPrivacyMode(enabled) }
    }

    fun setProfilesGestureEnabled(enabled: Boolean) {
        viewModelScope.launch { prefs.setProfilesGestureEnabled(enabled) }
    }

    fun updateWatchdogSettings(settings: WatchdogSettings) {
        viewModelScope.launch { prefs.updateWatchdogSettings(settings) }
    }

    fun updateAutoLaunchSettings(settings: AutoLaunchSettings) {
        viewModelScope.launch {
            prefs.updateAutoLaunchSettings(settings)
            CoreTileService.requestUpdate(getApplication())
        }
    }

    private fun isNetworkAvailable(): Boolean {
        val cm =
            getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private suspend fun isUrlReachable(url: String): Boolean {
        if (!isNetworkAvailable()) return true
        repeat(3) {
            try {
                val code = withContext(Dispatchers.IO) {
                    val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                    conn.connectTimeout = 2500
                    conn.readTimeout = 2500
                    conn.requestMethod = "HEAD"
                    conn.useCaches = false
                    conn.responseCode
                }
                if (code in 200..399) return true
            } catch (_: Exception) {
            }
            if (it < 2) delay(300.milliseconds)
        }
        return false
    }

    private fun updateAutoLaunchJob(settings: AutoLaunchSettings) {
        autoLaunchJob?.cancel()
        if (settings.enabled) {
            autoLaunchJob = ProcessLifecycleOwner.get().lifecycleScope.launch(Dispatchers.IO) {
                while (true) {
                    val isReachable = isUrlReachable(settings.checkUrl)
                    val isRunning = CoreServiceState.isRunning.value
                    if (!isReachable && !isRunning) {
                        withContext(Dispatchers.Main) { startCore() }
                    } else if (isReachable && isRunning) {
                        withContext(Dispatchers.Main) {
                            CoreService.stop(getApplication(), byUser = false)
                        }
                    }
                    delay((settings.intervalMinutes * 60 * 1_000L).milliseconds)
                }
            }
        }
    }

    fun startCore() {
        ProcessLifecycleOwner.get().lifecycleScope.launch { startCoreInternal() }
    }

    private suspend fun startCoreInternal(forceRestart: Boolean = false) {
        coreManager.startCore(clientConfig.value, forceRestart)
    }

    fun stopCore() {
        coreManager.stopCore()
    }

    fun submitCaptchaResult(sessionId: Long, token: String) {
        CoreServiceState.submitCaptchaResult(sessionId, token)
    }

    // Past this screen's own scope: CaptchaActivity closes right after.
    fun submitYandexCheck(session: com.wireturn.app.CaptchaSession, jar: Map<String, String>, passed: Boolean) {
        val filesDir = getApplication<Application>().filesDir
        ProcessLifecycleOwner.get().lifecycleScope.launch(Dispatchers.IO) {
            com.wireturn.app.kernel.OpenFluxChecks.submit(filesDir, session, jar, passed)
        }
    }

    fun clearLogs() {
        AppLogsState.clearLogs()
    }

    fun saveClientConfig(config: ClientConfig) {
        viewModelScope.launch {
            prefs.saveClientConfig(config)
            val profile = profiles.value.find { it.id == currentProfileId.value } ?: return@launch
            val updatedProfile = profile.copy(kernelConfig = config.kernelConfig)
            prefs.saveActiveProfilePart(updatedProfile)
            updateCurrentProfileInList()
        }
    }

    fun setOnboardingDone() {
        viewModelScope.launch { prefs.setOnboardingDone(true) }
    }

    fun setBatteryNotificationDismissed(v: Boolean) {
        viewModelScope.launch { prefs.setBatteryNotificationDismissed(v) }
    }

    fun setAppsExclusionHintShown(v: Boolean) {
        viewModelScope.launch { prefs.setAppsExclusionHintShown(v) }
    }

    fun setAllowUnstableUpdates(v: Boolean) {
        viewModelScope.launch { prefs.setAllowUnstableUpdates(v) }
    }

    fun setWaitForNetwork(v: Boolean) {
        viewModelScope.launch { prefs.setWaitForNetwork(v) }
    }

    fun setRestartOnNetworkChange(v: Boolean) {
        viewModelScope.launch { prefs.setRestartOnNetworkChange(v) }
    }

    fun setVpnEnabled(v: Boolean) {
        viewModelScope.launch { prefs.setVpnEnabled(v) }
    }

    /** Consent given after the VPN already failed without it: started again now, not on the supervisor's next retry. */
    fun retryVpnAfterConsent() {
        // Idle again - the supervisor (VpnSupervisor) establishes it on its current target.
        if (VpnServiceState.state.value is VpnState.Error) VpnServiceState.updateStatus(VpnState.Idle)
    }

    fun setCaptchaStyleMod(v: Boolean) {
        viewModelScope.launch { prefs.setCaptchaStyleMod(v) }
    }

    fun setCaptchaForceTint(v: Boolean) {
        viewModelScope.launch { prefs.setCaptchaForceTint(v) }
    }

    fun setPartialCaptchaAlerts(v: Boolean) {
        viewModelScope.launch { prefs.setPartialCaptchaAlerts(v) }
    }

    fun setIntentApiEnabled(v: Boolean) {
        viewModelScope.launch { prefs.setIntentApiEnabled(v) }
    }

    fun setAppLanguage(l: String) {
        _appLanguage.value = l
        viewModelScope.launch {
            prefs.setAppLanguage(l)
            applyLanguage(l)
        }
    }

    fun setPingUrl(url: String) {
        viewModelScope.launch { prefs.setPingUrl(url) }
    }

    fun setCountryDetectionMethod(method: String) {
        viewModelScope.launch { prefs.setCountryDetectionMethod(method) }
    }

    private fun applyLanguage(lang: String) {
        val loc =
            if (lang == "system") LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(
                lang
            )
        AppCompatDelegate.setApplicationLocales(loc)
    }

    fun checkProxyPing(delayFirst: Boolean = false) {
        pingJob?.cancel()
        // The profile this measurement belongs to - switching profiles restarts the tunnel and
        // calls this again, cancelling the job before its result could land on the wrong one.
        val targetProfileId = currentProfileId.value
        pingJob = viewModelScope.launch {
            _proxyPing.value = PingResult.Loading
            var sawProxy = false
            val target = _pingUrl.value.ifBlank { DEFAULT_PING_URL }
            repeat(10) { attempt ->
                // Re-resolved every attempt: works for Xray or VPN-mode-without-Xray alike, and
                // naturally follows the active source if it changes mid-sequence (Xray priority).
                // NO_PROXY isn't treated as final here - Xray reports non-Idle (and so counts as the
                // active source) from Starting onward, before its local socks listener is actually up,
                // so a NO_PROXY blip right as it's coming up should retry like any other failed attempt
                // rather than permanently parking the ping indicator on "unknown".
                val proxy = activeLocalSocksProxy()
                if (proxy != Proxy.NO_PROXY) {
                    sawProxy = true
                    if (delayFirst && attempt == 0) delay(1_000.milliseconds)
                    val res = withContext(Dispatchers.IO) {
                        try {
                            val conn = java.net.URL(target)
                                .openConnection(proxy) as java.net.HttpURLConnection
                            conn.connectTimeout = 3000
                            conn.readTimeout = 3000
                            conn.instanceFollowRedirects = false
                            val elapsed = measureTimeMillis { conn.responseCode }
                            conn.disconnect()
                            PingResult.Success(elapsed)
                        } catch (_: Exception) {
                            null
                        }
                    }
                    if (res != null) {
                        _proxyPing.value = res
                        if (targetProfileId != "default") profileManager.saveProfilePing(
                            targetProfileId,
                            res.ms
                        )
                        return@launch
                    }
                }
                delay(1_000.milliseconds)
            }
            _proxyPing.value = if (sawProxy) PingResult.Error else null
            // The tunnel was up and every attempt through it failed: remembered too, so the list
            // shows the profile as broken. No proxy at all is no measurement - nothing to record.
            if (sawProxy && targetProfileId != "default") {
                profileManager.saveProfilePing(targetProfileId, ProfileManager.PING_FAILED)
            }
        }
    }

    fun checkExitCountry() {
        countryJob?.cancel()
        val targetProfileId = currentProfileId.value
        countryJob = viewModelScope.launch {
            repeat(2) { pass ->
                if (pass > 0) delay(10_000.milliseconds)
                resolveExitCountryOnce(targetProfileId)
            }
        }
    }

    private suspend fun resolveExitCountryOnce(profileId: String) {
        repeat(10) { attempt ->
            val proxy = activeLocalSocksProxy()
            if (proxy != Proxy.NO_PROXY) {
                if (attempt == 0) delay(1_000.milliseconds)
                val method = _countryDetectionMethod.value
                // "auto" tries every real method in order until one succeeds, same fallback-chain
                // idea Hiddify's ProxyRepositoryImpl uses (ipwho.is -> ip.sb -> ipapi.co -> ipinfo.io)
                // - useful since any single one of these can be blocked/down in a given region.
                val methodsToTry =
                    if (method == "auto") COUNTRY_DETECTION_AUTO_ORDER else listOf(method)
                val country = withContext(Dispatchers.IO) {
                    methodsToTry.firstNotNullOfOrNull { m ->
                        try {
                            resolveCountryViaMethod(m, proxy)
                        } catch (_: Exception) {
                            null
                        }
                    }
                }
                if (country != null) {
                    profileManager.saveProfileCountry(profileId, country)
                    return
                }
            }
            delay(1_000.milliseconds)
        }
    }

    // All of these geolocate the *connecting* IP (i.e. the exit, once dialed through `proxy`) -
    // none take an explicit IP argument, so none need a prior "what's my IP" round trip.
    private fun resolveCountryViaMethod(method: String, proxy: Proxy): String? = when (method) {
        // Plain-text body, just the ISO-3166 code (e.g. "US\n") - no JSON parsing needed beyond
        // trimming and a sanity check on shape.
        "ipinfo" -> {
            val body = httpGetThroughProxy("https://ipinfo.io/country", proxy).trim()
            body.takeIf { Regex("^[A-Z]{2}$").matches(it) }
        }
        // ipwho.is / api.ip.sb / ipapi.co all happen to share the same top-level JSON field name.
        "ipwhois" -> COUNTRY_CODE_JSON_REGEX.find(
            httpGetThroughProxy(
                "https://ipwho.is/",
                proxy
            )
        )?.groupValues?.get(1)

        "ipsb" -> COUNTRY_CODE_JSON_REGEX.find(
            httpGetThroughProxy(
                "https://api.ip.sb/geoip/",
                proxy
            )
        )?.groupValues?.get(1)

        "ipapico" -> COUNTRY_CODE_JSON_REGEX.find(
            httpGetThroughProxy(
                "https://ipapi.co/json/",
                proxy
            )
        )?.groupValues?.get(1)
        // Cloudflare's trace endpoint echoes the connecting IP's geolocation back as a
        // "loc=XX" (ISO-3166) line in the body - the fallback for "cloudflare" and anything
        // unrecognized.
        else -> {
            val body = httpGetThroughProxy("https://1.1.1.1/cdn-cgi/trace", proxy)
            Regex("(?m)^loc=([A-Z]{2})$").find(body)?.groupValues?.get(1)
        }
    }

    private fun httpGetThroughProxy(url: String, proxy: Proxy): String {
        val conn = java.net.URL(url).openConnection(proxy) as java.net.HttpURLConnection
        conn.connectTimeout = 3000
        conn.readTimeout = 3000
        conn.instanceFollowRedirects = false
        conn.responseCode
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        return body
    }

    fun checkForUpdate() {
        viewModelScope.launch {
            appUpdater.checkForUpdate(silent = false, allowUnstable = _allowUnstableUpdates.value)
        }
    }

    // Past this screen's lifetime: the download goes on when it's left.
    fun downloadUpdate() {
        ProcessLifecycleOwner.get().lifecycleScope.launch { appUpdater.downloadUpdate() }
    }

    fun cancelUpdateDownload() {
        appUpdater.cancelDownload()
    }

    // launcher: the screen's Activity - see AppUpdater.installUpdate.
    fun installUpdate(launcher: Context) {
        appUpdater.installUpdate(launcher)
    }

    fun resumePendingInstall(launcher: Context) {
        appUpdater.resumePendingInstall(launcher)
    }

    // Past this screen's own scope: the download goes on after leaving the geo screen.
    fun downloadGeoAssets(variant: com.wireturn.app.domain.GeoResourceSet) {
        ProcessLifecycleOwner.get().lifecycleScope.launch { downloadGeoAssetsNow(variant) }
    }

    // The user's set: another source already cached is switched to at once; the current one is
    // downloaded again (its update), one not cached downloaded.
    private suspend fun downloadGeoAssetsNow(variant: com.wireturn.app.domain.GeoResourceSet) {
        if (!geoAssetsManager.isActive(variant) && geoAssetsManager.activate(variant)) {
            setGeoVariant(variant.id)
            return
        }
        geoAssetsManager.download(variant)
        if (geoAssetsManager.state.value is GeoAssetsState.Success) setGeoVariant(variant.id)
    }

    // Read fresh: this screen may be gone by then, its copy of the settings stale.
    private suspend fun setGeoVariant(id: String) {
        updateXraySettings(prefs.userXraySettingsFlow.first().copy(geoVariant = id))
    }

    val customGeoSources: StateFlow<List<com.wireturn.app.domain.GeoResourceSet>> =
        prefs.customGeoSourcesFlow
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // A subscription's routing profile with geosite:/geoip: entries runs only with geo files that
    // have them: downloaded as the import in the Xray settings does it - the source it names, or
    // the default one when it names none and nothing is installed. Each source tried once per
    // run, so a failing download isn't retried in a loop (XrayService skips the geo entries
    // meanwhile).
    private val triedSubscriptionGeo = mutableSetOf<String>()

    // One automatic download at a time: the two checks below could otherwise both start one
    // before either shows as Downloading - writing the same files. Its end runs them again.
    private val autoGeoBusy = MutableStateFlow(false)

    private fun autoDownloadGeo(
        source: com.wireturn.app.domain.GeoResourceSet,
        log: String,
        asUsersSet: Boolean = true,
        before: suspend () -> Unit = {}
    ) {
        val key = "${source.geoipUrl}|${source.geositeUrl}"
        if (key in triedSubscriptionGeo || !autoGeoBusy.compareAndSet(
                expect = false,
                update = true
            )
        ) return
        triedSubscriptionGeo += key
        AppLogsState.addLog(log)
        viewModelScope.launch {
            try {
                before()
                if (asUsersSet) downloadGeoAssetsNow(source)
                else geoAssetsManager.download(source, asUsersSet = false)
            } finally {
                autoGeoBusy.value = false
            }
        }
    }

    /**
     * The geo files [routing] needs, when they aren't there (GeoRules.neededFor): a subscription's
     * cached for it, a settings link's ([forUser]) as the user's set. [download] gets the need and
     * what saves a new custom source first - only one that becomes the user's set goes in the list.
     */
    private suspend fun ensureGeoFor(
        routing: com.wireturn.app.domain.RoutingProfile?,
        forUser: Boolean,
        download: (com.wireturn.app.domain.GeoRules.Need, suspend () -> Unit) -> Unit
    ) {
        val custom = prefs.customGeoSourcesFlow.first()
        val need = com.wireturn.app.domain.GeoRules.neededFor(
            routing,
            custom,
            userHasSet = geoAssetsManager.installedFilesExist(),
            forUser = forUser,
            ready = if (forUser) geoAssetsManager::isActive else geoAssetsManager::has
        ) ?: return
        download(need) { if (need.isNew && need.asUsersSet) prefs.saveCustomGeoSources(custom + need.source) }
    }

    init {
        viewModelScope.launch {
            combine(
                activeSubscriptionSettings,
                geoAssetsInstalledTick,
                geoAssetsState,
                autoGeoBusy
            ) { active, _, state, busy ->
                Triple(active, state, busy)
            }.collect { (active, state, busy) ->
                if (state is GeoAssetsState.Downloading || busy) return@collect
                val settings = active?.settings ?: return@collect
                ensureGeoFor(settings.effectiveRouting, forUser = false) { need, saveSource ->
                    autoDownloadGeo(
                        need.source,
                        "Subscription routing needs geo files: downloading them",
                        need.asUsersSet,
                        saveSource
                    )
                }
            }
        }
        // The geo cache: files from before it moved in, then what nothing uses any more dropped -
        // the user's set, the subscriptions' and a couple used last stay.
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val custom = prefs.customGeoSourcesFlow.first()
                geoAssetsManager.migrateLegacy(
                    com.wireturn.app.domain.GeoResourceSet.find(prefs.userXraySettingsFlow.first().geoVariant, custom)
                )
            }
            combine(
                prefs.subscriptionsFlow,
                prefs.customGeoSourcesFlow,
                geoAssetsInstalledTick,
                geoAssetsState
            ) { subs, custom, _, state -> Triple(subs, custom, state) }
                .collect { (subs, custom, state) ->
                    if (state is GeoAssetsState.Downloading) return@collect
                    val keep = subs.mapNotNull {
                        com.wireturn.app.domain.GeoRules.namedSource(it.settingsInEffect?.effectiveRouting, custom)
                    }
                    withContext(Dispatchers.IO) { geoAssetsManager.prune(keep) }
                }
        }
        // A profile's full Xray config with geosite:/geoip: entries won't start without geo files
        // at all. Full configs are written for complete files - every v2fly category (INCY's
        // docs) - so Loyalsoldier's, built from those, rather than the default source.
        viewModelScope.launch {
            combine(
                activeXrayConfigProfile,
                geoAssetsInstalledTick,
                geoAssetsState,
                autoGeoBusy
            ) { active, _, state, busy ->
                Triple(active, state, busy)
            }.collect { (active, state, busy) ->
                if (state is GeoAssetsState.Downloading || busy || active?.needsGeo != true) return@collect
                if (geoAssetsManager.installedFilesExist()) return@collect
                autoDownloadGeo(
                    com.wireturn.app.domain.GeoResourceSet.LOYALSOLDIER,
                    "Profile's Xray config needs geo files: downloading them"
                )
            }
        }
    }

    /** Adds [source], or replaces the custom source with its id. */
    fun saveCustomGeoSource(source: com.wireturn.app.domain.GeoResourceSet) {
        val current = customGeoSources.value
        val updated =
            if (current.any { it.id == source.id }) current.map { if (it.id == source.id) source else it }
            else current + source
        viewModelScope.launch { prefs.saveCustomGeoSources(updated) }
    }

    /** Only removes it from the list: files already downloaded from it stay installed. */
    val routingPresets: StateFlow<List<com.wireturn.app.domain.SavedRoutingPreset>> =
        prefs.routingPresetsFlow.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Saves [preset] - in place of the one with its id, or of one with its name. */
    fun saveRoutingPreset(preset: com.wireturn.app.domain.SavedRoutingPreset) {
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            val current = prefs.routingPresetsFlow.first()
            val at = current.indexOfFirst { it.id == preset.id }.takeIf { it != -1 }
                ?: current.indexOfFirst { it.name.equals(preset.name, ignoreCase = true) }.takeIf { it != -1 }
            val updated = if (at != null) current.toMutableList().apply { this[at] = preset } else current + preset
            prefs.saveRoutingPresets(updated)
        }
    }

    fun deleteRoutingPreset(id: String) {
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            prefs.saveRoutingPresets(prefs.routingPresetsFlow.first().filter { it.id != id })
        }
    }

    fun deleteCustomGeoSource(id: String) {
        viewModelScope.launch { prefs.saveCustomGeoSources(customGeoSources.value.filter { it.id != id }) }
    }

    fun cancelGeoAssetsDownload() = geoAssetsManager.cancelDownload()

    fun deleteGeoAssets() {
        viewModelScope.launch { geoAssetsManager.delete() }
    }

    fun geoAssetsInstalledAt(): Long = geoAssetsManager.installedUpdatedAt()
    fun geoAssetsInstalled(): Boolean = geoAssetsManager.installedFilesExist()
    fun geoAssetsCached(source: com.wireturn.app.domain.GeoResourceSet): Boolean = geoAssetsManager.has(source)

    fun updateWgConfig(c: WgConfig) {
        _wgConfig.value = c
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            prefs.saveWgConfig(c)
            updateCurrentProfileInList()
        }
    }

    // The routing rules in effect (the subscription's routing over the user's) - for summaries.
    val routingSettings: StateFlow<com.wireturn.app.domain.RoutingSettings> =
        prefs.routingSettingsFlow.stateIn(viewModelScope, SharingStarted.Eagerly, com.wireturn.app.domain.RoutingSettings())

    /** The user's own routing rules as saved - what the routing screen edits. */
    suspend fun loadUserRoutingSettings(): com.wireturn.app.domain.RoutingSettings =
        prefs.userRoutingSettingsFlow.first()

    fun saveRoutingSettings(r: com.wireturn.app.domain.RoutingSettings) {
        ProcessLifecycleOwner.get().lifecycleScope.launch { prefs.saveRoutingSettings(r) }
    }

    fun updateXraySettings(s: XraySettings) {
        _xraySettings.value = s
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            prefs.saveXraySettings(s)
            updateCurrentProfileInList()
        }
    }

    /**
     * A settings link's settings (SettingsLink), confirmed: written into the user's own, as if
     * set on the screens - a subscription's in effect still go over them. A routing profile's
     * geo files are downloaded as its import in the Xray settings does.
     */
    fun applyLinkSettings(s: com.wireturn.app.data.SubscriptionSettings) {
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            prefs.saveVpnSettings(s.applyTo(prefs.userVpnSettingsFlow.first()))
            updateXraySettings(s.applyTo(prefs.userXraySettingsFlow.first()))
            val userRouting = prefs.userRoutingSettingsFlow.first()
            s.applyTo(userRouting).takeIf { it != userRouting }?.let { prefs.saveRoutingSettings(it) }
            prefs.updateWatchdogSettings(s.applyTo(prefs.userWatchdogSettingsFlow.first()))
            s.waitForNetwork?.let { prefs.setWaitForNetwork(it) }
            AppLogsState.addLog("Settings applied from a link: ${s.keys.joinToString { it.name.lowercase() }}")

            val routing = s.effectiveRouting ?: return@launch
            ensureGeoFor(routing, forUser = true) { need, saveSource ->
                viewModelScope.launch {
                    saveSource()
                    downloadGeoAssetsNow(need.source)
                }
            }
        }
    }

    fun saveVpnSettings(s: VpnSettings) {
        viewModelScope.launch { prefs.saveVpnSettings(s) }
    }

    fun setVpnStopOnRevoke(v: Boolean) {
        viewModelScope.launch { prefs.setVpnStopOnRevoke(v) }
    }

    fun toggleAppExclusion(p: String) {
        val cur = _vpnSettings.value.excludedApps
        viewModelScope.launch {
            prefs.saveExcludedApps(if (cur.contains(p)) cur - p else cur + p)
        }
    }

    fun saveExcludedApps(s: Set<String>) {
        viewModelScope.launch { prefs.saveExcludedApps(s) }
    }

    fun updateXrayConfig(c: XrayConfig) {
        _xrayConfig.value = c
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            prefs.saveXrayConfig(c)
            updateCurrentProfileInList()
        }
    }

    fun updateVlessConfig(c: VlessConfig) {
        _vlessConfig.value = c
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            prefs.saveVlessConfig(c)
            updateCurrentProfileInList()
        }
    }

    private fun updateCurrentProfileInList() {
        val curId = currentProfileId.value
        val profile = profiles.value.find { it.id == curId } ?: return
        val withKernel = profile.copy(kernelConfig = _clientConfig.value.kernelConfig)
        profileManager.updateCurrentProfile(
            withKernel.copy(
                xrayProtocol = _xrayConfig.value.protocol,
                xrayEnabled = _xrayConfig.value.enabled,
                wgConfig = _wgConfig.value,
                vlessConfig = _vlessConfig.value
            )
        )
    }

    fun selectProfileAndRestart(
        id: String,
        profile: Profile? = null,
        onCompletion: (() -> Unit)? = null
    ) {
        val target = profile ?: profiles.value.find { it.id == id } ?: return
        val wasAlreadySelected = id == currentProfileId.value

        profileManager.selectProfile(id, target) { p ->
            viewModelScope.launch {
                prefs.saveFullProfile(p.id, p)

                // Restart when switching to a different profile, or when re-selecting the same id with
                // an explicit profile object - the latter only happens via callbacks from ProfileManager
                // after it already determined the content changed (e.g. a background subscription update
                // to the currently active profile), so the running core would otherwise keep using stale config.
                if (CoreServiceState.isRunning.value && (!wasAlreadySelected || profile != null)) {
                    startCoreInternal(forceRestart = true)
                }

                onCompletion?.invoke()
            }
        }
    }

    fun addFullProfile(
        name: String,
        clientConfig: ClientConfig,
        xrayConfig: XrayConfig,
        wgConfig: WgConfig,
        vlessConfig: VlessConfig
    ) {
        val id = java.util.UUID.randomUUID().toString()
        val defaultName = getApplication<Application>().getString(R.string.profile_default_name)
        val finalName =
            if (name.isBlank() || name == defaultName) profileManager.nextDefaultProfileName() else name
        val newProfile = Profile(
            id = id,
            name = finalName,
            kernelConfig = clientConfig.kernelConfig,
            xrayProtocol = xrayConfig.protocol,
            xrayEnabled = xrayConfig.enabled,
            wgConfig = wgConfig,
            vlessConfig = vlessConfig
        ).sanitize(defaultName)
        val wasEmpty = profiles.value.isEmpty()
        viewModelScope.launch {
            prefs.updateProfiles { it + newProfile }
            if (wasEmpty) {
                selectProfileAndRestart(id, newProfile)
            }
        }
    }

    fun updateProfileById(profileId: String, update: (Profile) -> Profile) {
        val profile = profiles.value.find { it.id == profileId } ?: return
        profileManager.updateCurrentProfile(update(profile))
    }

    fun cloneProfile(id: String, name: String) = profileManager.cloneProfile(id, name)
    fun deleteProfile(id: String) = deleteProfiles(listOf(id))
    fun deleteProfiles(ids: List<String>) {
        // Not (profiles.size - ids.size) <= 0: if ids contains a stale id no longer in profiles
        // (e.g. a selection made before a background subscription update changed the list), that
        // arithmetic overcounts and wrongly declares "will be empty" while profiles actually remain -
        // clearActiveProfile() would then wipe the active selection for no reason.
        val willBeEmpty = profiles.value.all { it.id in ids }
        if (willBeEmpty) {
            val wasRunning = CoreServiceState.isRunning.value
            if (wasRunning) stopCore()
            viewModelScope.launch {
                // Give CoreService's stop intent a moment to register (sets userStopped=true) before
                // clearing the active config - otherwise clearing it first can race the hot-reload
                // watcher into reporting a validation error instead of a clean stop.
                if (wasRunning) delay(150.milliseconds)
                prefs.clearActiveProfile()
            }
        }
        profileManager.deleteProfiles(ids) { p -> selectProfileAndRestart(p.id, p) }
    }

    fun renameProfile(id: String, name: String) = profileManager.renameProfile(id, name)
    fun nextDefaultProfileName() = profileManager.nextDefaultProfileName()

    fun reorderProfiles(list: List<Profile>) = profileManager.reorderProfiles(list)
    fun getProfilesJson(ids: List<String>) = profileManager.getProfilesJson(ids)
    fun exportProfilesToZip(ids: List<String>) = profileManager.exportProfilesToZip(ids)
    fun importProfilesFromZip(s: java.io.InputStream) =
        profileManager.importProfilesFromZip(s) { selectProfileAndRestart(it.id, it) }

    fun importProfiles(data: List<Pair<String?, String>>): com.wireturn.app.domain.ImportResult {
        val (result, imported, _) = profileManager.importProfiles(data) {
            selectProfileAndRestart(
                it.id,
                it
            )
        }
        com.wireturn.app.ui.VkSignInPromptBus.request(imported.map { it.id })
        return result
    }

    /** Like [importProfiles], but also returns the freshly-imported profiles (with their newly
     * assigned local ids) so a caller can scroll/highlight to what was just added. */
    fun importProfilesWithResult(data: List<Pair<String?, String>>): Pair<com.wireturn.app.domain.ImportResult, List<Profile>> {
        val (result, imported, _) = profileManager.importProfiles(data) {
            selectProfileAndRestart(
                it.id,
                it
            )
        }
        com.wireturn.app.ui.VkSignInPromptBus.request(imported.map { it.id })
        return result to imported
    }

    // allowInsecureHttp: the user already confirmed a cleartext http:// subscription (see
    // ImportStatus.InsecureHttp).
    // userAgent: what a new subscription is fetched with, from the choice before adding it
    // (null - automatic, see SubscriptionUserAgents).
    suspend fun smartImport(
        text: String,
        allowInsecureHttp: Boolean = false,
        userAgent: String? = null
    ): com.wireturn.app.domain.ImportStatus {
        val status = smartImportOf(text, allowInsecureHttp, userAgent)
        // A subscription added: its profiles, for the VK sign-in they may need (profiles imported
        // as such already asked, see importProfilesWithResult). Read from the store itself: the
        // profileManager flows catch up with what was just saved a moment later.
        val subId = (status as? com.wireturn.app.domain.ImportStatus.Success)?.id
        if (subId != null && prefs.subscriptionsFlow.first().any { it.id == subId }) {
            com.wireturn.app.ui.VkSignInPromptBus.request(
                prefs.profilesFlow.first().filter { it.subscriptionId == subId }.map { it.id }
            )
        }
        return status
    }

    private suspend fun smartImportOf(
        text: String,
        allowInsecureHttp: Boolean,
        userAgent: String?
    ): com.wireturn.app.domain.ImportStatus {
        val trimmed = text.trim()

        // 1. Subscription
        if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
            return profileManager.fetchSubscription(
                trimmed,
                allowInsecureHttp = allowInsecureHttp,
                userAgent = userAgent
            ) {
                selectProfileAndRestart(it.id, it)
            }
        }

        // 2. Encoded Profile (or, if the decoded payload is itself a bare URL, a subscription
        // wrapped in a wireturn:// container - the container is scheme-agnostic, see ProfileEncoder)
        if (trimmed.startsWith("wireturn://") || trimmed.startsWith("wt://")) {
            val encoded = trimmed.substringAfter("://")
            val json = com.wireturn.app.domain.ProfileEncoder.decode(encoded)
            if (json != null) {
                val decodedTrimmed = json.trim()
                if (decodedTrimmed.startsWith("https://") || decodedTrimmed.startsWith("http://")) {
                    return profileManager.fetchSubscription(
                        decodedTrimmed,
                        allowInsecureHttp = allowInsecureHttp,
                        userAgent = userAgent
                    ) {
                        selectProfileAndRestart(it.id, it)
                    }
                }
                val (result, imported) = importProfilesWithResult(listOf(null to json))
                val targetId =
                    if (result.added > 0 || result.updated > 0) imported.firstOrNull()?.id else null
                return com.wireturn.app.domain.ImportStatus.Success(targetId, result)
            }
        }

        // 3. Raw JSON Profile (standalone or array)
        try {
            val element = com.google.gson.JsonParser.parseString(trimmed)
            if (element.isJsonObject || element.isJsonArray) {
                val (result, imported) = importProfilesWithResult(listOf(null to trimmed))
                if (result.total > 0) {
                    return com.wireturn.app.domain.ImportStatus.Success(
                        imported.firstOrNull()?.id,
                        result
                    )
                }
            }
        } catch (_: Exception) {
        }

        // 4. Kernel Configs (raw URIs)
        // An OpenFlux node's link carries several carriers: a profile for each, imported as they
        // are (OpenFluxConfig.parseV1All) - the one-profile setup flow below has room for one.
        val openfluxCarriers = OpenFluxConfig.parseV1All(trimmed)
        if (openfluxCarriers.size > 1) {
            val baseName = com.wireturn.app.kernel.OpenFluxKernel.displayNameFromUri(trimmed)
                ?: com.wireturn.app.kernel.OpenFluxKernel.defaultProfileName
            val profiles = openfluxCarriers.map { carrier ->
                Profile(
                    id = java.util.UUID.randomUUID().toString(),
                    name = "$baseName · ${carrier.platformDisplayName}",
                    kernelConfig = KernelConfig.OpenFlux(carrier)
                )
            }
            val (result, imported, _) = profileManager.importProfileObjects(profiles) {
                selectProfileAndRestart(
                    it.id,
                    it
                )
            }
            return com.wireturn.app.domain.ImportStatus.Success(imported.firstOrNull()?.id, result)
        }

        val turnable = TurnableConfig.parse(trimmed)
        if (turnable != null) return com.wireturn.app.domain.ImportStatus.KernelConfigDetected(
            "Turnable",
            com.google.gson.Gson().toJson(turnable),
            trimmed
        )

        val olcrtc = OlcrtcConfig.parse(trimmed)
        if (olcrtc != null) return com.wireturn.app.domain.ImportStatus.KernelConfigDetected(
            "olcRTC",
            com.google.gson.Gson().toJson(olcrtc),
            trimmed
        )

        val webdav = WebdavConfig.parse(trimmed)
        if (webdav != null) return com.wireturn.app.domain.ImportStatus.KernelConfigDetected(
            "WebDAV",
            com.google.gson.Gson().toJson(webdav),
            trimmed
        )

        val freeturn = FreeTurnConfig.parse(trimmed)
        if (freeturn != null) return com.wireturn.app.domain.ImportStatus.KernelConfigDetected(
            "FreeTurn",
            com.google.gson.Gson().toJson(freeturn),
            trimmed
        )

        val qwdtt = QwdttConfig.parse(trimmed)
        if (qwdtt != null) return com.wireturn.app.domain.ImportStatus.KernelConfigDetected(
            "qWDTT",
            com.google.gson.Gson().toJson(qwdtt),
            trimmed
        )

        val openflux = OpenFluxConfig.parse(trimmed)
        if (openflux != null) return com.wireturn.app.domain.ImportStatus.KernelConfigDetected(
            "OpenFlux",
            com.google.gson.Gson().toJson(openflux),
            trimmed
        )

        val csqtt = com.wireturn.app.data.kernel.CsqttConfig.parse(trimmed)
        if (csqtt != null) return com.wireturn.app.domain.ImportStatus.KernelConfigDetected(
            "CSQTT",
            com.google.gson.Gson().toJson(csqtt),
            trimmed
        )

        // A plain vless/trojan/hysteria2 link - a profile of its own, Xray without a kernel.
        val xrayLink = com.wireturn.app.data.kernel.XrayLinkConfig.parse(trimmed)
        if (xrayLink != null) return com.wireturn.app.domain.ImportStatus.KernelConfigDetected(
            "Xray",
            com.google.gson.Gson().toJson(xrayLink),
            trimmed
        )

        return com.wireturn.app.domain.ImportStatus.InvalidFormat
    }

    /**
     * Whether [text] would add a subscription not added yet - a bare http(s) URL, or one wrapped in
     * a wireturn:// container - the case the User-Agent is asked for before importing.
     */
    fun isNewSubscriptionLink(text: String): Boolean {
        var url = text.trim()
        if (url.startsWith("wireturn://") || url.startsWith("wt://")) {
            url = com.wireturn.app.domain.ProfileEncoder.decode(url.substringAfter("://"))?.trim()
                ?: return false
        }
        if (!url.startsWith("https://") && !url.startsWith("http://")) return false
        return subscriptions.value.none { it.url == url }
    }

    suspend fun importProfileFromLink(link: String): com.wireturn.app.domain.ImportStatus {
        return smartImport(link)
    }

    fun deleteSubscription(id: String) {
        val willBeEmpty = profiles.value.count { it.subscriptionId != id } <= 0
        if (willBeEmpty) {
            if (CoreServiceState.isRunning.value) stopCore()
            viewModelScope.launch { prefs.clearActiveProfile() }
        }
        profileManager.deleteSubscription(id) { selectProfileAndRestart(it.id, it) }
    }

    /** Saves the subscriptions in the order of [ids], as the profile sheet shows them. */
    fun reorderSubscriptions(ids: List<String>) = profileManager.reorderSubscriptions(ids)

    /** Folds (or unfolds) every subscription in the profile sheet at once - one write. */
    fun setAllSubscriptionsCollapsed(collapsed: Boolean) =
        profileManager.updateAllSubscriptions { it.copy(collapsed = collapsed) }

    /** Changes the subscription with [id] as it is now - not a copy a screen held on to. */
    fun updateSubscriptionById(
        id: String,
        transform: (com.wireturn.app.data.Subscription) -> com.wireturn.app.data.Subscription
    ) {
        profileManager.updateSubscription(id, transform)
    }

    fun resetAllSettings(c: Context) {
        viewModelScope.launch {
            c.stopService(Intent(c, CoreService::class.java))
            c.stopService(Intent(c, XrayService::class.java))
            CoreServiceState.setStatus(CoreStatus.Idle)
            XrayServiceState.updateStatus(XrayState.Idle)
            prefs.resetAll()
            coreManager.clearState()
            AppLogsState.clearLogs()
            val intent = Intent(c, com.wireturn.app.ui.activities.MainActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            c.startActivity(intent)
        }
    }

    companion object {
        private var autoLaunchJob: Job? = null
        const val DEFAULT_PING_URL = "https://www.google.com/generate_204"

        // Same order Hiddify's own ProxyRepositoryImpl tries its 4 shared sources in, plus our
        // own Cloudflare method appended at the end.
        private val COUNTRY_DETECTION_AUTO_ORDER =
            listOf("ipwhois", "ipsb", "ipapico", "ipinfo", "cloudflare")

        private val COUNTRY_CODE_JSON_REGEX = Regex("\"country_code\"\\s*:\\s*\"([A-Z]{2})\"")
    }
}

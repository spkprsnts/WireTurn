package com.wireturn.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.TypeAdapter
import com.google.gson.TypeAdapterFactory
import com.google.gson.reflect.TypeToken
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.JsonWriter
import com.wireturn.app.LogLevel
import com.wireturn.app.R
import com.wireturn.app.data.kernel.CsqttConfig
import com.wireturn.app.data.kernel.FreeTurnConfig
import com.wireturn.app.data.kernel.OlcrtcConfig
import com.wireturn.app.data.kernel.OpenFluxConfig
import com.wireturn.app.data.kernel.QwdttConfig
import com.wireturn.app.data.kernel.TurnableConfig
import com.wireturn.app.data.kernel.WebdavConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.io.StringReader

private val Context.internalDataStore: DataStore<Preferences> by preferencesDataStore(name = "app_prefs")

class SafeEnumTypeAdapterFactory : TypeAdapterFactory {
    override fun <T> create(gson: Gson, type: TypeToken<T>): TypeAdapter<T>? {
        val rawType = type.rawType
        if (!rawType.isEnum) return null
        val constants = rawType.enumConstants as Array<T>
        val delegate = gson.getDelegateAdapter(this, type)
        return object : TypeAdapter<T>() {
            override fun write(out: JsonWriter, value: T) = delegate.write(out, value)
            override fun read(reader: JsonReader): T? {
                if (reader.peek() == JsonToken.NULL) {
                    reader.nextNull()
                    return null
                }
                if (reader.peek() != JsonToken.STRING) {
                    reader.skipValue()
                    return constants.firstOrNull()
                }
                val name = reader.nextString()
                return try {
                    delegate.read(JsonReader(StringReader("\"$name\"")))
                } catch (_: Exception) {
                    constants.firstOrNull()
                }
            }
        }.nullSafe()
    }
}

class AppPreferences(val context: Context) {
    private val appCtx = context.applicationContext
    private val gson = GsonBuilder()
        .registerTypeAdapterFactory(SafeEnumTypeAdapterFactory())
        .registerTypeAdapter(KernelConfig::class.java, KernelConfigAdapter())
        .create()

    companion object {
        // The last decoded profiles and subscriptions, by the stored JSON they came from - for
        // the whole process: AppPreferences is made anew at most call sites, and every one of
        // its flows that reads them (the settings in effect read the selected profile's
        // subscription) would decode the same list again - a dozen long-lived collectors, and a
        // .first() at every start, each decoding every profile, full Xray configs included.
        // Keyed by the text, so a read right after a write still sees what was written.
        @Volatile
        private var decodedProfiles: Pair<String, List<Profile>>? = null

        @Volatile
        private var decodedSubscriptions: Pair<String, List<Subscription>>? = null

        // Kernels removed from the app, by their stored profile "type" and active-snapshot variant -
        // see removeDiscontinuedKernelProfiles.
        private val DISCONTINUED_KERNEL_TYPES = setOf("paperflux")
        private val DISCONTINUED_KERNEL_VARIANTS = setOf("PAPERFLUX")

        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val PROFILES_JSON = stringPreferencesKey("profiles_json")
        val SUBSCRIPTIONS_JSON = stringPreferencesKey("subscriptions_json")
        val PROFILE_COUNTRIES_JSON = stringPreferencesKey("profile_countries_json")
        val PROFILE_PINGS_JSON = stringPreferencesKey("profile_pings_json")
        val CURRENT_PROFILE_ID = stringPreferencesKey("current_profile_id")
        val DYNAMIC_THEME = booleanPreferencesKey("dynamic_theme")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val VPN_ENABLED = booleanPreferencesKey("proxy_vpn_mode")
        val VPN_HIDE_SYSTEM_APPS = booleanPreferencesKey("vpn_hide_system_apps")
        val VPN_BYPASS_MODE = booleanPreferencesKey("vpn_bypass_mode")
        val VPN_FILTERING_ENABLED = booleanPreferencesKey("vpn_filtering_enabled")
        val VPN_GROUP_APPS_BY_LETTER = booleanPreferencesKey("vpn_group_apps_by_letter")
        val VPN_MTU = intPreferencesKey("vpn_mtu")
        val VPN_IPV6 = booleanPreferencesKey("vpn_ipv6")
        val VPN_ICMP_REPLY = booleanPreferencesKey("vpn_icmp_reply")
        val VPN_BYPASS_LAN = booleanPreferencesKey("vpn_bypass_lan")
        val VPN_STOP_ON_REVOKE = booleanPreferencesKey("vpn_stop_on_revoke")
        val VPN_EXCLUDED_APPS = stringSetPreferencesKey("proxy_excluded_apps")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val PING_URL = stringPreferencesKey("ping_url")
        val COUNTRY_DETECTION_METHOD = stringPreferencesKey("country_detection_method")
        val AUTO_LAUNCH_ENABLED = booleanPreferencesKey("auto_launch_enabled")
        val AUTO_LAUNCH_URL = stringPreferencesKey("auto_launch_url")
        val AUTO_LAUNCH_INTERVAL = intPreferencesKey("auto_launch_interval")

        // Legacy, only cleared now - see clearLegacyVlessLinkHistory.
        val VLESS_LINK_HISTORY = stringPreferencesKey("vless_link_history")
        val BATTERY_NOTIFICATION_DISMISSED = booleanPreferencesKey("battery_notification_dismissed")
        val APPS_EXCLUSION_HINT_SHOWN = booleanPreferencesKey("apps_exclusion_hint_shown")
        val ALLOW_UNSTABLE_UPDATES = booleanPreferencesKey("allow_unstable_updates")
        val WAIT_FOR_NETWORK = booleanPreferencesKey("wait_for_network")
        val RESTART_ON_NETWORK_CHANGE = booleanPreferencesKey("restart_on_network_change")
        val WATCHDOG_ETERNAL = booleanPreferencesKey("watchdog_eternal")
        val WATCHDOG_MAX_INTERVAL = intPreferencesKey("watchdog_max_interval_minutes")
        val CAPTCHA_STYLE_MOD = booleanPreferencesKey("captcha_style_mod")
        val CAPTCHA_FORCE_TINT = booleanPreferencesKey("captcha_force_tint")
        val PARTIAL_CAPTCHA_ALERTS = booleanPreferencesKey("partial_captcha_alerts")
        val INTENT_API_ENABLED = booleanPreferencesKey("intent_api_enabled")
        val PRIVACY_MODE = booleanPreferencesKey("privacy_mode")
        val LOGS_MIN_LEVEL = stringPreferencesKey("logs_min_level")
        val PROFILES_GESTURE_ENABLED = booleanPreferencesKey("profiles_gesture_enabled")
        val GO_DNS_GO = booleanPreferencesKey("go_dns_go")
        val USE_CUSTOM_CERTS = booleanPreferencesKey("use_custom_certs")
        val DEFAULT_VK_CALLS = stringPreferencesKey("default_vk_calls")
        val DEFAULT_VK_TOKEN = stringPreferencesKey("default_vk_token")

        val CLIENT_LISTEN_ADDR = stringPreferencesKey("client_listen_addr")
        val CLIENT_DNS = stringPreferencesKey("client_dns")
        val CLIENT_SOCKS_ADDR = stringPreferencesKey("client_socks_addr")
        val CLIENT_SOCKS_AUTH_ENABLED = booleanPreferencesKey("client_socks_auth_enabled")
        val CLIENT_SOCKS_USER = stringPreferencesKey("client_socks_user")
        val CLIENT_SOCKS_PASS = stringPreferencesKey("client_socks_pass")

        // Legacy keys — shared by every SOCKS5-native kernel (OLCRTC/WEBDAV/QWDTT), not OLCRTC-only;
        // renamed to CLIENT_SOCKS_* above. Used only for migration on first launch after update.
        private val LEGACY_OLCRTC_SOCKS_ADDR = stringPreferencesKey("olcrtc_socks_addr")
        private val LEGACY_OLCRTC_SOCKS_AUTH_ENABLED =
            booleanPreferencesKey("olcrtc_socks_auth_enabled")
        private val LEGACY_OLCRTC_SOCKS_USER = stringPreferencesKey("olcrtc_socks_user")
        private val LEGACY_OLCRTC_SOCKS_PASS = stringPreferencesKey("olcrtc_socks_pass")
        val XRAY_SOCKS_BIND = stringPreferencesKey("xray_socks_bind")
        val XRAY_HTTP_BIND = stringPreferencesKey("xray_http_bind")
        val XRAY_AUTH_ENABLED = booleanPreferencesKey("xray_auth_enabled")
        val XRAY_USER = stringPreferencesKey("xray_user")
        val XRAY_PASS = stringPreferencesKey("xray_pass")
        val XRAY_DNS = stringPreferencesKey("xray_dns")
        // Legacy: the routing fields before rules (RoutingSettings.fromLegacy) - read, never written.
        val XRAY_ROUTE_DIRECT = stringPreferencesKey("xray_route_direct")
        val XRAY_ROUTE_BLOCK = stringPreferencesKey("xray_route_block")
        val XRAY_ROUTING = stringPreferencesKey("xray_routing")
        val XRAY_FAKEDNS = booleanPreferencesKey("xray_fakedns")
        val XRAY_FRAGMENT = booleanPreferencesKey("xray_fragment")
        val XRAY_FRAGMENT_PACKETS = stringPreferencesKey("xray_fragment_packets")
        val XRAY_FRAGMENT_LENGTH = stringPreferencesKey("xray_fragment_length")
        val XRAY_FRAGMENT_DELAY = stringPreferencesKey("xray_fragment_delay")
        val XRAY_SERVER_RESOLVE = booleanPreferencesKey("xray_server_resolve")
        val XRAY_SERVER_RESOLVE_DOH = stringPreferencesKey("xray_server_resolve_doh")
        val XRAY_SERVER_RESOLVE_IP = stringPreferencesKey("xray_server_resolve_ip")
        val XRAY_NOISE = booleanPreferencesKey("xray_noise")
        val XRAY_NOISE_PACKETS = stringPreferencesKey("xray_noise_packets")
        val XRAY_GEO_VARIANT = stringPreferencesKey("xray_geo_variant")
        val CUSTOM_GEO_SOURCES_JSON = stringPreferencesKey("custom_geo_sources_json")
        val ROUTING_PRESETS = stringPreferencesKey("routing_presets")
        val XRAY_DPI_BYPASS = booleanPreferencesKey("xray_dpi_bypass")
        val XRAY_DPI_BYPASS_ARGS = stringPreferencesKey("xray_dpi_bypass_args")
        // Legacy, like XRAY_ROUTE_DIRECT: ByeDPI's sites, now its rule.
        val XRAY_DPI_BYPASS_ROUTE = stringPreferencesKey("xray_dpi_bypass_route")
        val XRAY_DPI_BYPASS_PORT = stringPreferencesKey("xray_dpi_bypass_port")
        val XRAY_PING_CHECK_CONCURRENCY = intPreferencesKey("xray_ping_check_concurrency")
        val XRAY_RELOAD_ON_NETWORK_CHANGE = booleanPreferencesKey("xray_reload_on_network_change")

        val ACTIVE_KERNEL_JSON = stringPreferencesKey("active_kernel_json")
        val ACTIVE_XRAY_CONFIG_TYPE = stringPreferencesKey("active_xray_config_type")
        val ACTIVE_XRAY_ENABLED = booleanPreferencesKey("active_xray_enabled")
        val ACTIVE_WG_JSON = stringPreferencesKey("active_wg_json")
        val ACTIVE_VLESS_JSON = stringPreferencesKey("active_vless_json")
    }

    private fun <T> Flow<Preferences>.mapPref(key: Preferences.Key<T>, def: T): Flow<T> =
        this.map { it[key] ?: def }.distinctUntilChanged()

    val onboardingDoneFlow: Flow<Boolean> =
        appCtx.internalDataStore.data.mapPref(ONBOARDING_DONE, false)

    suspend fun hasActiveProfile(): Boolean =
        appCtx.internalDataStore.data.map { it[ACTIVE_KERNEL_JSON] != null }.first()

    val themeModeFlow: Flow<ThemeMode> = appCtx.internalDataStore.data
        .map { ThemeMode.valueOf(it[THEME_MODE] ?: ThemeMode.SYSTEM.name) }
        .distinctUntilChanged()

    val dynamicThemeFlow: Flow<Boolean> = appCtx.internalDataStore.data.mapPref(DYNAMIC_THEME, true)

    // The user's own, as the settings screens edit them. What runs is vpnSettingsFlow: these
    // with the selected profile's subscription's settings over them (activeSubscriptionSettingsFlow).
    val userVpnSettingsFlow: Flow<VpnSettings> = appCtx.internalDataStore.data
        .map {
            VpnSettings(
                enabled = it[VPN_ENABLED] ?: true,
                hideSystemApps = it[VPN_HIDE_SYSTEM_APPS] ?: false,
                bypassMode = it[VPN_BYPASS_MODE] ?: true,
                filteringEnabled = it[VPN_FILTERING_ENABLED] ?: true,
                groupAppsByLetter = it[VPN_GROUP_APPS_BY_LETTER] ?: true,
                excludedApps = it[VPN_EXCLUDED_APPS] ?: emptySet(),
                mtu = it[VPN_MTU] ?: VpnSettings.DEFAULT_MTU,
                ipv6 = it[VPN_IPV6] ?: VpnSettings.DEFAULT_IPV6,
                icmpReply = it[VPN_ICMP_REPLY] ?: true,
                bypassLan = it[VPN_BYPASS_LAN] ?: true
            )
        }.distinctUntilChanged()

    // Another app taking the VPN over (HevVpnService.onRevoke) stops the whole session; off, only
    // the VPN goes and the core stays up - for when that app uses it as its upstream. Not in
    // VpnSettings: a change there redoes the tun, and this one has nothing to do with it.
    val vpnStopOnRevokeFlow: Flow<Boolean> =
        appCtx.internalDataStore.data.mapPref(VPN_STOP_ON_REVOKE, true)

    val batteryNotificationDismissedFlow: Flow<Boolean> =
        appCtx.internalDataStore.data.mapPref(BATTERY_NOTIFICATION_DISMISSED, false)
    val appsExclusionHintShownFlow: Flow<Boolean> =
        appCtx.internalDataStore.data.mapPref(APPS_EXCLUSION_HINT_SHOWN, false)
    val allowUnstableUpdatesFlow: Flow<Boolean> =
        appCtx.internalDataStore.data.mapPref(ALLOW_UNSTABLE_UPDATES, false)

    // See userVpnSettingsFlow: what runs is waitForNetworkFlow.
    val userWaitForNetworkFlow: Flow<Boolean> =
        appCtx.internalDataStore.data.mapPref(WAIT_FOR_NETWORK, true)
    val restartOnNetworkChangeFlow: Flow<Boolean> =
        appCtx.internalDataStore.data.mapPref(RESTART_ON_NETWORK_CHANGE, false)
    val captchaStyleModFlow: Flow<Boolean> =
        appCtx.internalDataStore.data.mapPref(CAPTCHA_STYLE_MOD, true)
    val captchaForceTintFlow: Flow<Boolean> =
        appCtx.internalDataStore.data.mapPref(CAPTCHA_FORCE_TINT, true)

    // HomeScreen's card and the notification for a partial captcha (CaptchaSession.partial) - a
    // blocking one always shows, since the tunnel can't come up without it.
    val partialCaptchaAlertsFlow: Flow<Boolean> =
        appCtx.internalDataStore.data.mapPref(PARTIAL_CAPTCHA_ALERTS, true)

    // Whether other apps (Tasker and the like) may start/stop the tunnel through CoreReceiver's
    // broadcasts. Off by default: the receiver is exported, so otherwise any app could stop it.
    val intentApiEnabledFlow: Flow<Boolean> =
        appCtx.internalDataStore.data.mapPref(INTENT_API_ENABLED, false)
    val privacyModeFlow: Flow<Boolean> = appCtx.internalDataStore.data.mapPref(PRIVACY_MODE, false)
    val logsMinLevelFlow: Flow<LogLevel> = appCtx.internalDataStore.data
        .map { prefs ->
            LogLevel.entries.find { it.name == prefs[LOGS_MIN_LEVEL] } ?: LogLevel.INFO
        }
        .distinctUntilChanged()
    val profilesGestureEnabledFlow: Flow<Boolean> =
        appCtx.internalDataStore.data.mapPref(PROFILES_GESTURE_ENABLED, true)
    val appLanguageFlow: Flow<String> =
        appCtx.internalDataStore.data.mapPref(APP_LANGUAGE, "system")

    // Blank = the built-in default (see MainViewModel.DEFAULT_PING_URL) - kept blank here rather
    // than baking the URL into this default, same fallback shape as ClientConfig.dns/hcDestination.
    val pingUrlFlow: Flow<String> = appCtx.internalDataStore.data.mapPref(PING_URL, "")

    // "auto" (default), "ipwhois", "ipsb", "ipapico", "ipinfo", or "cloudflare" - a real setting
    // (not hardcoded) so more methods can be added later without a migration.
    val countryDetectionMethodFlow: Flow<String> =
        appCtx.internalDataStore.data.mapPref(COUNTRY_DETECTION_METHOD, "auto")

    // The three JSON lists below are parsed only when their own key changes, and off the main
    // thread: DataStore re-emits every key on any edit, and a profile switch edits several (the
    // active configs, the current id, the subscription's active profile) right while the profiles
    // sheet animates closed - re-parsing every profile on each, on the collector's main thread,
    // stalled it with a large subscription.
    val profilesFlow: Flow<List<Profile>> = appCtx.internalDataStore.data
        .map { it[PROFILES_JSON] ?: "[]" }
        .distinctUntilChanged()
        .map(::decodeProfiles)
        .distinctUntilChanged().flowOn(Dispatchers.Default)

    val subscriptionsFlow: Flow<List<Subscription>> = appCtx.internalDataStore.data
        .map { it[SUBSCRIPTIONS_JSON] ?: "[]" }
        .distinctUntilChanged()
        .map(::decodeSubscriptions)
        .distinctUntilChanged().flowOn(Dispatchers.Default)

    private fun decodeProfiles(json: String): List<Profile> {
        decodedProfiles?.let { (text, list) -> if (text == json) return list }
        return decodeProfilesNow(json).also { decodedProfiles = json to it }
    }

    private fun decodeProfilesNow(json: String): List<Profile> = try {
        val list =
            gson.fromJson<List<Any>>(json, object : TypeToken<List<Any>>() {}.type) ?: emptyList()
        val defaultName = appCtx.getString(R.string.profile_default_name)

        list.mapNotNull { item ->
            when (item) {
                is Profile -> item.sanitize(defaultName)
                is Map<*, *> -> {
                    // If TypeToken failed and we got a Map, try to convert it back to Profile
                    try {
                        val itemJson = gson.toJson(item)
                        gson.fromJson(itemJson, Profile::class.java)?.sanitize(defaultName)
                    } catch (_: Exception) {
                        null
                    }
                }

                else -> null
            }
        }
    } catch (e: Exception) {
        com.wireturn.app.AppLogsState.addLog("Error loading profiles: ${e.message}")
        emptyList()
    }

    private fun decodeSubscriptions(json: String): List<Subscription> {
        decodedSubscriptions?.let { (text, list) -> if (text == json) return list }
        return decodeSubscriptionsNow(json).also { decodedSubscriptions = json to it }
    }

    private fun decodeSubscriptionsNow(json: String): List<Subscription> = try {
        gson.fromJson<List<Subscription>>(json, object : TypeToken<List<Subscription>>() {}.type)
            ?.map { it.withDefaults() } ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    /** Last known tunnel-exit country (ISO-3166 alpha-2) per profile id, from the most recent successful connection. */
    val profileCountriesFlow: Flow<Map<String, String>> = appCtx.internalDataStore.data
        .map { it[PROFILE_COUNTRIES_JSON] ?: "{}" }
        .distinctUntilChanged()
        .map { json ->
            try {
                gson.fromJson<Map<String, String>>(
                    json,
                    object : TypeToken<Map<String, String>>() {}.type
                ) ?: emptyMap()
            } catch (_: Exception) {
                emptyMap()
            }
        }.distinctUntilChanged().flowOn(Dispatchers.Default)

    val currentProfileIdFlow: Flow<String> =
        appCtx.internalDataStore.data.mapPref(CURRENT_PROFILE_ID, "default")
    val currentProfileNameFlow: Flow<String?> =
        combine(profilesFlow, currentProfileIdFlow) { profiles, id ->
            profiles.find { it.id == id }?.name
        }


    val autoLaunchSettingsFlow: Flow<AutoLaunchSettings> = appCtx.internalDataStore.data
        .map {
            AutoLaunchSettings(
                it[AUTO_LAUNCH_ENABLED] ?: false,
                it[AUTO_LAUNCH_URL] ?: "https://www.google.com",
                it[AUTO_LAUNCH_INTERVAL] ?: 15
            )
        }.distinctUntilChanged()

    // See userVpnSettingsFlow.
    val userWatchdogSettingsFlow: Flow<WatchdogSettings> = appCtx.internalDataStore.data
        .map {
            WatchdogSettings(
                eternal = it[WATCHDOG_ETERNAL] ?: false,
                maxIntervalMinutes = it[WATCHDOG_MAX_INTERVAL]
                    ?: WatchdogSettings.DEFAULT_MAX_INTERVAL_MINUTES
            )
        }.distinctUntilChanged()

    val clientConfigFlow: Flow<ClientConfig> = appCtx.internalDataStore.data
        .map { p ->
            val kernelConfig = p[ACTIVE_KERNEL_JSON]?.let { json ->
                val snap = gson.fromJson(json, KernelSnapshot::class.java) ?: KernelSnapshot()
                val variant = try {
                    KernelVariant.valueOf(snap.variant)
                } catch (_: Exception) {
                    KernelVariant.TURNABLE
                }
                when (variant) {
                    KernelVariant.TURNABLE -> KernelConfig.Turnable(
                        snap.turnable ?: TurnableConfig()
                    )

                    KernelVariant.OLCRTC -> KernelConfig.Olcrtc(snap.olcrtc ?: OlcrtcConfig())
                    KernelVariant.WEBDAV -> KernelConfig.Webdav(snap.webdav ?: WebdavConfig())
                    KernelVariant.FREETURN -> KernelConfig.FreeTurn(
                        snap.freeturn ?: FreeTurnConfig()
                    )

                    KernelVariant.QWDTT -> KernelConfig.Qwdtt(snap.qwdtt ?: QwdttConfig())
                    KernelVariant.OPENFLUX -> KernelConfig.OpenFlux(
                        snap.openflux ?: OpenFluxConfig()
                    )

                    KernelVariant.CSQTT -> KernelConfig.Csqtt(snap.csqtt ?: CsqttConfig())
                    KernelVariant.XRAY -> KernelConfig.Xray(
                        snap.xray ?: com.wireturn.app.data.kernel.XrayLinkConfig()
                    )
                }
            } ?: KernelConfig.Turnable()
            ClientConfig(
                listenAddr = p[CLIENT_LISTEN_ADDR] ?: ClientConfig.DEFAULT_LISTEN_ADDR,
                socksAddr = p[CLIENT_SOCKS_ADDR] ?: p[LEGACY_OLCRTC_SOCKS_ADDR]
                ?: ClientConfig.DEFAULT_SOCKS_ADDR,
                isSocksAuthEnabled = p[CLIENT_SOCKS_AUTH_ENABLED]
                    ?: p[LEGACY_OLCRTC_SOCKS_AUTH_ENABLED] ?: true,
                socksUser = p[CLIENT_SOCKS_USER] ?: p[LEGACY_OLCRTC_SOCKS_USER] ?: "",
                socksPass = p[CLIENT_SOCKS_PASS] ?: p[LEGACY_OLCRTC_SOCKS_PASS] ?: "",
                dns = p[CLIENT_DNS] ?: "",
                goDnsGo = p[GO_DNS_GO] ?: false,
                useCustomCerts = p[USE_CUSTOM_CERTS] ?: true,
                defaultVkCalls = p[DEFAULT_VK_CALLS] ?: "",
                defaultVkToken = p[DEFAULT_VK_TOKEN] ?: "",
                kernelConfig = kernelConfig
            )
        }.distinctUntilChanged()

    // See userVpnSettingsFlow.
    val userXraySettingsFlow: Flow<XraySettings> = appCtx.internalDataStore.data
        .map { p ->
            XraySettings(
                socksBindAddress = p[XRAY_SOCKS_BIND] ?: XraySettings.DEFAULT_SOCKS_BIND_ADDRESS,
                httpBindAddress = p[XRAY_HTTP_BIND] ?: "",
                isProxyAuthEnabled = p[XRAY_AUTH_ENABLED] ?: true,
                proxyUser = p[XRAY_USER] ?: "",
                proxyPass = p[XRAY_PASS] ?: "",
                dns = p[XRAY_DNS] ?: XraySettings.DEFAULT_DNS,
                fakeDns = p[XRAY_FAKEDNS] ?: false,
                fragment = p[XRAY_FRAGMENT] ?: false,
                fragmentPackets = p[XRAY_FRAGMENT_PACKETS] ?: FragmentParams.DEFAULT_PACKETS,
                fragmentLength = p[XRAY_FRAGMENT_LENGTH] ?: FragmentParams.DEFAULT_LENGTH,
                fragmentDelay = p[XRAY_FRAGMENT_DELAY] ?: FragmentParams.DEFAULT_DELAY,
                serverResolve = p[XRAY_SERVER_RESOLVE] ?: false,
                serverResolveDoh = p[XRAY_SERVER_RESOLVE_DOH] ?: ServerResolveParams.DEFAULT_DOH,
                serverResolveIp = p[XRAY_SERVER_RESOLVE_IP] ?: ServerResolveParams.DEFAULT_IP,
                noise = p[XRAY_NOISE] ?: false,
                noisePackets = p[XRAY_NOISE_PACKETS] ?: NoiseParams.DEFAULT,
                geoVariant = p[XRAY_GEO_VARIANT] ?: "runetfreedom",
                dpiBypass = p[XRAY_DPI_BYPASS] ?: false,
                dpiBypassArgs = p[XRAY_DPI_BYPASS_ARGS] ?: com.wireturn.app.ByeDpi.DEFAULT_ARGS,
                dpiBypassPort = p[XRAY_DPI_BYPASS_PORT] ?: "",
                pingCheckConcurrency = p[XRAY_PING_CHECK_CONCURRENCY]
                    ?: XraySettings.DEFAULT_PING_CHECK_CONCURRENCY,
                reloadOnNetworkChange = p[XRAY_RELOAD_ON_NETWORK_CHANGE] ?: true
            )
        }.distinctUntilChanged()

    /**
     * The selected profile's subscription, when it sets app settings and the user allowed it
     * (Subscription.settingsInEffect) - null for a profile of no subscription, or of one without.
     */
    val activeSubscriptionSettingsFlow: Flow<ActiveSubscriptionSettings?> =
        combine(currentProfileIdFlow, profilesFlow, subscriptionsFlow) { id, profiles, subs ->
            val subId = profiles.find { it.id == id }?.subscriptionId ?: return@combine null
            val sub = subs.find { it.id == subId } ?: return@combine null
            sub.settingsInEffect?.let { ActiveSubscriptionSettings(sub.name, it) }
        }.distinctUntilChanged()

    // What runs: the user's settings with the active subscription's over them. The settings
    // screens edit the user's own (user*Flow) - these would save the subscription's as theirs.
    val vpnSettingsFlow: Flow<VpnSettings> =
        combine(
            userVpnSettingsFlow,
            activeSubscriptionSettingsFlow,
            com.wireturn.app.VpnServiceState.subscriptionVpnPaused
        ) { v, sub, vpnPaused ->
            val out = sub?.settings?.applyTo(v) ?: v
            // Stopped by the user: VPN mode is theirs again until the next start.
            if (vpnPaused) out.copy(enabled = v.enabled) else out
        }.distinctUntilChanged()

    val xraySettingsFlow: Flow<XraySettings> =
        combine(userXraySettingsFlow, activeSubscriptionSettingsFlow) { x, sub ->
            sub?.settings?.applyTo(x) ?: x
        }.distinctUntilChanged()

    // The user's routing rules. Until they're first saved: the ones the old fields make - the
    // rules take over from those without a migration step.
    val userRoutingSettingsFlow: Flow<com.wireturn.app.domain.RoutingSettings> =
        appCtx.internalDataStore.data
            .map { p ->
                com.wireturn.app.domain.RoutingSettings.fromJson(p[XRAY_ROUTING])
                    ?: com.wireturn.app.domain.RoutingSettings.fromLegacy(
                        routeDirect = p[XRAY_ROUTE_DIRECT] ?: "",
                        routeBlock = p[XRAY_ROUTE_BLOCK] ?: "",
                        dpiRoute = p[XRAY_DPI_BYPASS_ROUTE] ?: com.wireturn.app.ByeDpi.DEFAULT_ROUTE
                    )
            }.distinctUntilChanged()

    // What runs: the user's rules with the active subscription's routing over them.
    val routingSettingsFlow: Flow<com.wireturn.app.domain.RoutingSettings> =
        combine(userRoutingSettingsFlow, activeSubscriptionSettingsFlow) { r, sub ->
            sub?.settings?.applyTo(r) ?: r
        }.distinctUntilChanged()

    suspend fun saveRoutingSettings(r: com.wireturn.app.domain.RoutingSettings) {
        appCtx.internalDataStore.edit { it[XRAY_ROUTING] = r.toJson() }
    }

    val watchdogSettingsFlow: Flow<WatchdogSettings> =
        combine(userWatchdogSettingsFlow, activeSubscriptionSettingsFlow) { w, sub ->
            sub?.settings?.applyTo(w) ?: w
        }.distinctUntilChanged()

    val waitForNetworkFlow: Flow<Boolean> =
        combine(userWaitForNetworkFlow, activeSubscriptionSettingsFlow) { wait, sub ->
            sub?.settings?.applyWaitForNetwork(wait) ?: wait
        }.distinctUntilChanged()

    val xrayConfigFlow: Flow<XrayConfig> = appCtx.internalDataStore.data
        .map { p ->
            XrayConfig(
                enabled = p[ACTIVE_XRAY_ENABLED] ?: false,
                protocol = try {
                    XrayConfiguration.valueOf(
                        p[ACTIVE_XRAY_CONFIG_TYPE] ?: XrayConfiguration.WIREGUARD.name
                    )
                } catch (_: Exception) {
                    XrayConfiguration.WIREGUARD
                }
            )
        }.distinctUntilChanged()

    val wgConfigFlow: Flow<WgConfig> = appCtx.internalDataStore.data
        .map { (gson.fromJson(it[ACTIVE_WG_JSON] ?: "{}", WgConfig::class.java) ?: WgConfig()) }
        .distinctUntilChanged()

    val vlessConfigFlow: Flow<VlessConfig> = appCtx.internalDataStore.data
        // sanitize(): migrates a legacy directAddress (see VlessConfig), as profiles get on load.
        .map {
            (gson.fromJson(it[ACTIVE_VLESS_JSON] ?: "{}", VlessConfig::class.java)
                ?: VlessConfig()).sanitize()
        }
        .distinctUntilChanged()

    private fun kernelSnapshotOf(kernelConfig: KernelConfig): KernelSnapshot = when (kernelConfig) {
        is KernelConfig.Turnable -> KernelSnapshot(
            variant = KernelVariant.TURNABLE.name,
            turnable = kernelConfig.config
        )

        is KernelConfig.Olcrtc -> KernelSnapshot(
            variant = KernelVariant.OLCRTC.name,
            olcrtc = kernelConfig.config
        )

        is KernelConfig.Webdav -> KernelSnapshot(
            variant = KernelVariant.WEBDAV.name,
            webdav = kernelConfig.config
        )

        is KernelConfig.FreeTurn -> KernelSnapshot(
            variant = KernelVariant.FREETURN.name,
            freeturn = kernelConfig.config
        )

        is KernelConfig.Qwdtt -> KernelSnapshot(
            variant = KernelVariant.QWDTT.name,
            qwdtt = kernelConfig.config
        )

        is KernelConfig.OpenFlux -> KernelSnapshot(
            variant = KernelVariant.OPENFLUX.name,
            openflux = kernelConfig.config
        )

        is KernelConfig.Csqtt -> KernelSnapshot(
            variant = KernelVariant.CSQTT.name,
            csqtt = kernelConfig.config
        )

        is KernelConfig.Xray -> KernelSnapshot(
            variant = KernelVariant.XRAY.name,
            xray = kernelConfig.config
        )
    }

    suspend fun saveFullProfile(id: String, profile: Profile) {
        appCtx.internalDataStore.edit { p ->
            p[CURRENT_PROFILE_ID] = id
            p[ACTIVE_KERNEL_JSON] = gson.toJson(kernelSnapshotOf(profile.kernelConfig))
            p[ACTIVE_XRAY_CONFIG_TYPE] = profile.xrayProtocol.name
            p[ACTIVE_XRAY_ENABLED] = profile.xrayEnabled
            p[ACTIVE_WG_JSON] = gson.toJson(profile.wgConfig)
            p[ACTIVE_VLESS_JSON] = gson.toJson(profile.vlessConfig)
        }
    }

    /**
     * Read-modify-write of the stored profiles in one DataStore edit: edits run one at a time, so
     * [transform] always gets what's stored right now - never a snapshot another write (a second
     * subscription's refresh, a rename) has since replaced and would be lost under. Returns the
     * list as saved. [transform] must not suspend or have side effects: it can run again if the
     * edit is retried.
     */
    suspend fun updateProfiles(transform: (List<Profile>) -> List<Profile>): List<Profile> =
        updateJsonList(PROFILES_JSON, ::decodeProfiles, transform)

    /** [updateProfiles] for the subscriptions list. */
    suspend fun updateSubscriptions(transform: (List<Subscription>) -> List<Subscription>): List<Subscription> =
        updateJsonList(SUBSCRIPTIONS_JSON, ::decodeSubscriptions, transform)

    // The one edit both of the above are: decode, transform, write back only on a change.
    private suspend fun <T> updateJsonList(
        key: Preferences.Key<String>,
        decode: (String) -> List<T>,
        transform: (List<T>) -> List<T>
    ): List<T> {
        var result = emptyList<T>()
        appCtx.internalDataStore.edit { p ->
            val current = decode(p[key] ?: "[]")
            result = transform(current)
            if (result != current) p[key] = gson.toJson(result)
        }
        return result
    }

    suspend fun setVpnEnabled(v: Boolean) {
        // Turned on: a subscription's vpn-enable set aside by a stop counts again too.
        if (v) {
            com.wireturn.app.VpnServiceState.setSubscriptionVpnPaused(false)
            // Turned on after another app took the VPN over: the user wants it back.
            com.wireturn.app.VpnServiceState.setRevoked(false)
        }
        appCtx.internalDataStore.edit { it[VPN_ENABLED] = v }
    }

    suspend fun setVpnStopOnRevoke(v: Boolean) {
        appCtx.internalDataStore.edit { it[VPN_STOP_ON_REVOKE] = v }
    }

    suspend fun saveExcludedApps(s: Set<String>) {
        appCtx.internalDataStore.edit { it[VPN_EXCLUDED_APPS] = s }
    }

    suspend fun setDynamicTheme(v: Boolean) {
        appCtx.internalDataStore.edit { it[DYNAMIC_THEME] = v }
    }

    suspend fun setThemeMode(m: ThemeMode) {
        appCtx.internalDataStore.edit { it[THEME_MODE] = m.name }
    }

    suspend fun setOnboardingDone(v: Boolean) {
        appCtx.internalDataStore.edit { it[ONBOARDING_DONE] = v }
    }

    suspend fun setAppLanguage(l: String) {
        appCtx.internalDataStore.edit { it[APP_LANGUAGE] = l }
    }

    suspend fun setPingUrl(url: String) {
        appCtx.internalDataStore.edit { it[PING_URL] = url }
    }

    suspend fun setCountryDetectionMethod(method: String) {
        appCtx.internalDataStore.edit { it[COUNTRY_DETECTION_METHOD] = method }
    }

    suspend fun setBatteryNotificationDismissed(v: Boolean) {
        appCtx.internalDataStore.edit { it[BATTERY_NOTIFICATION_DISMISSED] = v }
    }

    suspend fun setAppsExclusionHintShown(v: Boolean) {
        appCtx.internalDataStore.edit { it[APPS_EXCLUSION_HINT_SHOWN] = v }
    }

    suspend fun setAllowUnstableUpdates(v: Boolean) {
        appCtx.internalDataStore.edit { it[ALLOW_UNSTABLE_UPDATES] = v }
    }

    suspend fun setWaitForNetwork(v: Boolean) {
        appCtx.internalDataStore.edit { it[WAIT_FOR_NETWORK] = v }
    }

    suspend fun setRestartOnNetworkChange(v: Boolean) {
        appCtx.internalDataStore.edit { it[RESTART_ON_NETWORK_CHANGE] = v }
    }

    suspend fun setCaptchaStyleMod(v: Boolean) {
        appCtx.internalDataStore.edit { it[CAPTCHA_STYLE_MOD] = v }
    }

    suspend fun setCaptchaForceTint(v: Boolean) {
        appCtx.internalDataStore.edit { it[CAPTCHA_FORCE_TINT] = v }
    }

    suspend fun setPartialCaptchaAlerts(v: Boolean) {
        appCtx.internalDataStore.edit { it[PARTIAL_CAPTCHA_ALERTS] = v }
    }

    suspend fun setIntentApiEnabled(v: Boolean) {
        appCtx.internalDataStore.edit { it[INTENT_API_ENABLED] = v }
    }

    suspend fun setPrivacyMode(v: Boolean) {
        appCtx.internalDataStore.edit { it[PRIVACY_MODE] = v }
    }

    suspend fun setLogsMinLevel(v: LogLevel) {
        appCtx.internalDataStore.edit { it[LOGS_MIN_LEVEL] = v.name }
    }

    suspend fun setProfilesGestureEnabled(v: Boolean) {
        appCtx.internalDataStore.edit { it[PROFILES_GESTURE_ENABLED] = v }
    }

    suspend fun saveProfileCountry(profileId: String, countryCode: String) {
        appCtx.internalDataStore.edit { p ->
            val current = try {
                gson.fromJson<Map<String, String>>(
                    p[PROFILE_COUNTRIES_JSON] ?: "{}",
                    object : TypeToken<Map<String, String>>() {}.type
                ) ?: emptyMap()
            } catch (_: Exception) {
                emptyMap()
            }
            p[PROFILE_COUNTRIES_JSON] = gson.toJson(current + (profileId to countryCode))
        }
    }

    /** Drops what was remembered about deleted profiles: their exit country and last ping. */
    suspend fun removeProfileCountries(profileIds: List<String>) {
        if (profileIds.isEmpty()) return
        appCtx.internalDataStore.edit { p ->
            val current = try {
                gson.fromJson<Map<String, String>>(
                    p[PROFILE_COUNTRIES_JSON] ?: "{}",
                    object : TypeToken<Map<String, String>>() {}.type
                ) ?: emptyMap()
            } catch (_: Exception) {
                emptyMap()
            }
            p[PROFILE_COUNTRIES_JSON] = gson.toJson(current - profileIds.toSet())
            p[PROFILE_PINGS_JSON] = gson.toJson(readProfilePings(p) - profileIds.toSet())
        }
    }

    /** Last successful ping (ms) per profile id, measured through the tunnel while it was active. */
    val profilePingsFlow: Flow<Map<String, Long>> = appCtx.internalDataStore.data
        .map { it[PROFILE_PINGS_JSON] ?: "{}" }
        .distinctUntilChanged()
        .map { json -> parseProfilePings(json) }
        .distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun saveProfilePing(profileId: String, ms: Long) =
        saveProfilePings(mapOf(profileId to ms))

    /** Several at once - a whole subscription's check is one write, not one per profile. */
    suspend fun saveProfilePings(pings: Map<String, Long>) {
        if (pings.isEmpty()) return
        appCtx.internalDataStore.edit { p ->
            p[PROFILE_PINGS_JSON] = gson.toJson(readProfilePings(p) + pings)
        }
    }

    private fun readProfilePings(p: Preferences): Map<String, Long> =
        parseProfilePings(p[PROFILE_PINGS_JSON] ?: "{}")

    private fun parseProfilePings(json: String): Map<String, Long> = try {
        gson.fromJson<Map<String, Long>>(json, object : TypeToken<Map<String, Long>>() {}.type)
            ?: emptyMap()
    } catch (_: Exception) {
        emptyMap()
    }

    /** Geo resource sources the user added themselves, listed after the built-in ones. */
    val customGeoSourcesFlow: Flow<List<com.wireturn.app.domain.GeoResourceSet>> =
        appCtx.internalDataStore.data
            .map { it[CUSTOM_GEO_SOURCES_JSON] ?: "[]" }
            .distinctUntilChanged()
            .map { json ->
                try {
                    gson.fromJson<List<com.wireturn.app.domain.GeoResourceSet>>(
                        json,
                        object : TypeToken<List<com.wireturn.app.domain.GeoResourceSet>>() {}.type
                    )
                        ?.filter { it.isCustom && it.geoipUrl.isNotBlank() && it.geositeUrl.isNotBlank() }
                        ?: emptyList()
                } catch (_: Exception) {
                    emptyList()
                }
            }

    suspend fun saveCustomGeoSources(list: List<com.wireturn.app.domain.GeoResourceSet>) {
        appCtx.internalDataStore.edit { it[CUSTOM_GEO_SOURCES_JSON] = gson.toJson(list) }
    }

    /** The routing rule sets the user saved or imported, listed after the built-in presets. */
    val routingPresetsFlow: Flow<List<com.wireturn.app.domain.SavedRoutingPreset>> =
        appCtx.internalDataStore.data
            .map { it[ROUTING_PRESETS] }
            .distinctUntilChanged()
            .map { com.wireturn.app.domain.SavedRoutingPreset.listFromJson(it) }

    suspend fun saveRoutingPresets(list: List<com.wireturn.app.domain.SavedRoutingPreset>) {
        appCtx.internalDataStore.edit {
            it[ROUTING_PRESETS] = com.wireturn.app.domain.SavedRoutingPreset.listToJson(list)
        }
    }

    // The Xray link history is gone (Xray-only profiles took its place) - its stored links,
    // credentials included, shouldn't outlive it.
    suspend fun clearLegacyVlessLinkHistory() {
        if (appCtx.internalDataStore.data.first()[VLESS_LINK_HISTORY] == null) return
        appCtx.internalDataStore.edit { it.remove(VLESS_LINK_HISTORY) }
    }

    /**
     * Drops profiles of kernels the app no longer has (PaperFlux): read through the current
     * adapter they'd come back as empty Turnable profiles under their old names. An active one is
     * deactivated too, so startup picks another profile. Works on the raw JSON - the removed
     * kernel's config class is gone. Returns how many profiles were removed.
     */
    suspend fun removeDiscontinuedKernelProfiles(): Int {
        val removedIds = mutableListOf<String>()
        var removedCount = 0
        appCtx.internalDataStore.edit { p ->
            val stored = p[PROFILES_JSON]
            if (stored != null) {
                val array = try {
                    com.google.gson.JsonParser.parseString(stored).asJsonArray
                } catch (_: Exception) {
                    null
                }
                if (array != null) {
                    val kept = com.google.gson.JsonArray()
                    array.forEach { element ->
                        val profile = element.takeIf { it.isJsonObject }?.asJsonObject
                        val kernel =
                            profile?.get("kernelConfig")?.takeIf { it.isJsonObject }?.asJsonObject
                        val type = kernel?.get("type")?.takeIf { it.isJsonPrimitive }?.asString
                        if (type in DISCONTINUED_KERNEL_TYPES) {
                            removedCount++
                            profile?.get("id")?.takeIf { it.isJsonPrimitive }?.asString?.let(
                                removedIds::add
                            )
                        } else {
                            kept.add(element)
                        }
                    }
                    if (removedCount > 0) p[PROFILES_JSON] = kept.toString()
                }
            }
            val activeVariant = p[ACTIVE_KERNEL_JSON]?.let {
                try {
                    gson.fromJson(it, KernelSnapshot::class.java)?.variant
                } catch (_: Exception) {
                    null
                }
            }
            if (activeVariant in DISCONTINUED_KERNEL_VARIANTS) {
                p.remove(ACTIVE_KERNEL_JSON)
                p.remove(ACTIVE_XRAY_CONFIG_TYPE)
                p.remove(ACTIVE_XRAY_ENABLED)
                p.remove(ACTIVE_WG_JSON)
                p.remove(ACTIVE_VLESS_JSON)
                p.remove(CURRENT_PROFILE_ID)
            }
        }
        removeProfileCountries(removedIds)
        return removedCount
    }

    suspend fun saveVpnSettings(s: VpnSettings) {
        appCtx.internalDataStore.edit {
            it[VPN_ENABLED] = s.enabled
            it[VPN_HIDE_SYSTEM_APPS] = s.hideSystemApps
            it[VPN_BYPASS_MODE] = s.bypassMode
            it[VPN_FILTERING_ENABLED] = s.filteringEnabled
            it[VPN_GROUP_APPS_BY_LETTER] = s.groupAppsByLetter
            it[VPN_EXCLUDED_APPS] = s.excludedApps
            it[VPN_MTU] = s.mtu
            it[VPN_IPV6] = s.ipv6
            it[VPN_ICMP_REPLY] = s.icmpReply
            it[VPN_BYPASS_LAN] = s.bypassLan
        }
    }

    suspend fun updateAutoLaunchSettings(s: AutoLaunchSettings) {
        appCtx.internalDataStore.edit {
            it[AUTO_LAUNCH_ENABLED] = s.enabled
            it[AUTO_LAUNCH_URL] = s.checkUrl
            it[AUTO_LAUNCH_INTERVAL] = s.intervalMinutes
        }
    }

    suspend fun updateWatchdogSettings(s: WatchdogSettings) {
        appCtx.internalDataStore.edit {
            it[WATCHDOG_ETERNAL] = s.eternal
            it[WATCHDOG_MAX_INTERVAL] = s.maxIntervalMinutes
        }
    }

    suspend fun saveWgConfig(c: WgConfig) {
        appCtx.internalDataStore.edit { it[ACTIVE_WG_JSON] = gson.toJson(c) }
    }

    suspend fun saveXrayConfig(c: XrayConfig) {
        appCtx.internalDataStore.edit {
            it[ACTIVE_XRAY_ENABLED] = c.enabled
            it[ACTIVE_XRAY_CONFIG_TYPE] = c.protocol.name
        }
    }

    suspend fun saveVlessConfig(c: VlessConfig) {
        appCtx.internalDataStore.edit { it[ACTIVE_VLESS_JSON] = gson.toJson(c) }
    }

    suspend fun saveXraySettings(s: XraySettings) {
        appCtx.internalDataStore.edit {
            it[XRAY_SOCKS_BIND] = s.socksBindAddress
            it[XRAY_HTTP_BIND] = s.httpBindAddress
            it[XRAY_AUTH_ENABLED] = s.isProxyAuthEnabled
            it[XRAY_USER] = s.proxyUser
            it[XRAY_PASS] = s.proxyPass
            it[XRAY_DNS] = s.dns
            it[XRAY_FAKEDNS] = s.fakeDns
            it[XRAY_FRAGMENT] = s.fragment
            it[XRAY_FRAGMENT_PACKETS] = s.fragmentPackets
            it[XRAY_FRAGMENT_LENGTH] = s.fragmentLength
            it[XRAY_FRAGMENT_DELAY] = s.fragmentDelay
            it[XRAY_SERVER_RESOLVE] = s.serverResolve
            it[XRAY_SERVER_RESOLVE_DOH] = s.serverResolveDoh
            it[XRAY_SERVER_RESOLVE_IP] = s.serverResolveIp
            it[XRAY_NOISE] = s.noise
            it[XRAY_NOISE_PACKETS] = s.noisePackets
            it[XRAY_GEO_VARIANT] = s.geoVariant
            it[XRAY_DPI_BYPASS] = s.dpiBypass
            it[XRAY_DPI_BYPASS_ARGS] = s.dpiBypassArgs
            it[XRAY_DPI_BYPASS_PORT] = s.dpiBypassPort
            it[XRAY_PING_CHECK_CONCURRENCY] = s.pingCheckConcurrency
            it[XRAY_RELOAD_ON_NETWORK_CHANGE] = s.reloadOnNetworkChange
        }
    }

    suspend fun saveClientConfig(c: ClientConfig) {
        appCtx.internalDataStore.edit {
            it[CLIENT_LISTEN_ADDR] = c.listenAddr
            it[CLIENT_SOCKS_ADDR] = c.socksAddr
            it[CLIENT_SOCKS_AUTH_ENABLED] = c.isSocksAuthEnabled
            it[CLIENT_SOCKS_USER] = c.socksUser
            it[CLIENT_SOCKS_PASS] = c.socksPass
            it.remove(LEGACY_OLCRTC_SOCKS_ADDR); it.remove(LEGACY_OLCRTC_SOCKS_AUTH_ENABLED)
            it.remove(LEGACY_OLCRTC_SOCKS_USER); it.remove(LEGACY_OLCRTC_SOCKS_PASS)
            it[CLIENT_DNS] = c.dns
            it[GO_DNS_GO] = c.goDnsGo
            it[USE_CUSTOM_CERTS] = c.useCustomCerts
            it[DEFAULT_VK_CALLS] = c.defaultVkCalls
            it[DEFAULT_VK_TOKEN] = c.defaultVkToken
            it[ACTIVE_KERNEL_JSON] = gson.toJson(kernelSnapshotOf(c.kernelConfig))
        }
    }

    suspend fun resetAll() {
        appCtx.internalDataStore.edit { it.clear() }
    }

    suspend fun saveActiveProfilePart(profile: Profile) {
        appCtx.internalDataStore.edit { p ->
            p[ACTIVE_KERNEL_JSON] = gson.toJson(kernelSnapshotOf(profile.kernelConfig))
            p[ACTIVE_XRAY_CONFIG_TYPE] = profile.xrayProtocol.name
            p[ACTIVE_XRAY_ENABLED] = profile.xrayEnabled
            p[ACTIVE_WG_JSON] = gson.toJson(profile.wgConfig)
            p[ACTIVE_VLESS_JSON] = gson.toJson(profile.vlessConfig)
        }
    }

    suspend fun clearActiveProfile() {
        appCtx.internalDataStore.edit { p ->
            p.remove(ACTIVE_KERNEL_JSON)
            p.remove(ACTIVE_XRAY_CONFIG_TYPE)
            p.remove(ACTIVE_XRAY_ENABLED)
            p.remove(ACTIVE_WG_JSON)
            p.remove(ACTIVE_VLESS_JSON)
            p.remove(CURRENT_PROFILE_ID)
        }
    }
}

package com.wireturn.app.data

import android.net.Uri
import androidx.core.net.toUri
import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonSerializationContext
import com.google.gson.JsonSerializer
import com.google.gson.annotations.SerializedName
import com.wireturn.app.R
import com.wireturn.app.data.kernel.CsqttConfig
import com.wireturn.app.data.kernel.FreeTurnConfig
import com.wireturn.app.data.kernel.OlcrtcConfig
import com.wireturn.app.data.kernel.OpenFluxConfig
import com.wireturn.app.data.kernel.QwdttConfig
import com.wireturn.app.data.kernel.TurnableConfig
import com.wireturn.app.data.kernel.VkMode
import com.wireturn.app.data.kernel.WebdavConfig
import com.wireturn.app.data.kernel.XrayLinkConfig
import com.wireturn.app.ui.ValidatorUtils

class KernelConfigAdapter : JsonDeserializer<KernelConfig>, JsonSerializer<KernelConfig> {
    override fun serialize(
        src: KernelConfig,
        typeOfSrc: java.lang.reflect.Type,
        context: JsonSerializationContext
    ): JsonElement {
        val jsonObject = JsonObject()
        when (src) {
            is KernelConfig.Turnable -> {
                jsonObject.addProperty("type", "turnable")
                jsonObject.add("config", context.serialize(src.config))
            }

            is KernelConfig.Olcrtc -> {
                jsonObject.addProperty("type", "olcrtc")
                jsonObject.add("config", context.serialize(src.config))
            }

            is KernelConfig.Webdav -> {
                jsonObject.addProperty("type", "webdav")
                jsonObject.add("config", context.serialize(src.config))
            }

            is KernelConfig.FreeTurn -> {
                jsonObject.addProperty("type", "freeturn")
                jsonObject.add("config", context.serialize(src.config))
            }

            is KernelConfig.Qwdtt -> {
                jsonObject.addProperty("type", "qwdtt")
                jsonObject.add("config", context.serialize(src.config))
            }

            is KernelConfig.OpenFlux -> {
                jsonObject.addProperty("type", "openflux")
                jsonObject.add("config", context.serialize(src.config))
            }

            is KernelConfig.Csqtt -> {
                jsonObject.addProperty("type", "csqtt")
                jsonObject.add("config", context.serialize(src.config))
            }

            is KernelConfig.Xray -> {
                jsonObject.addProperty("type", "xray")
                jsonObject.add("config", context.serialize(src.config))
            }
        }
        return jsonObject
    }

    override fun deserialize(
        json: JsonElement,
        typeOfT: java.lang.reflect.Type,
        context: JsonDeserializationContext
    ): KernelConfig {
        val jsonObject = try {
            json.asJsonObject
        } catch (_: Exception) {
            return KernelConfig.Turnable()
        }
        val type = jsonObject.get("type")?.asString ?: "turnable"
        val configElement = jsonObject.get("config")
        return when (type) {
            "turnable" -> KernelConfig.Turnable(
                context.deserialize(
                    configElement,
                    TurnableConfig::class.java
                ) ?: TurnableConfig()
            )

            "olcrtc" -> KernelConfig.Olcrtc(
                context.deserialize(
                    configElement,
                    OlcrtcConfig::class.java
                ) ?: OlcrtcConfig()
            )

            "webdav" -> KernelConfig.Webdav(
                context.deserialize(
                    configElement,
                    WebdavConfig::class.java
                ) ?: WebdavConfig()
            )

            "freeturn" -> KernelConfig.FreeTurn(
                context.deserialize(
                    configElement,
                    FreeTurnConfig::class.java
                ) ?: FreeTurnConfig()
            )

            "qwdtt" -> KernelConfig.Qwdtt(
                context.deserialize(
                    configElement,
                    QwdttConfig::class.java
                ) ?: QwdttConfig()
            )

            "openflux" -> KernelConfig.OpenFlux(
                context.deserialize(
                    configElement,
                    OpenFluxConfig::class.java
                ) ?: OpenFluxConfig()
            )

            "csqtt" -> KernelConfig.Csqtt(
                context.deserialize(
                    configElement,
                    CsqttConfig::class.java
                ) ?: CsqttConfig()
            )

            "xray" -> KernelConfig.Xray(
                context.deserialize(
                    configElement,
                    XrayLinkConfig::class.java
                ) ?: XrayLinkConfig()
            )
            // A removed kernel's ("paperflux") profiles are dropped on startup by
            // AppPreferences.removeDiscontinuedKernelProfiles before anything reads them here.
            else -> KernelConfig.Turnable()
        }
    }
}

enum class KernelVariant {
    TURNABLE, OLCRTC, WEBDAV, FREETURN, QWDTT, OPENFLUX, CSQTT,

    // No tunnel kernel at all - Xray connects to the server in the profile's own link (see XrayKernel).
    XRAY;

    /** OLCRTC, WEBDAV, QWDTT and OPENFLUX already speak SOCKS5 themselves (CSQTT through
     * socks2tun) - Xray's WireGuard overlay is neither needed nor offered in the UI for them. */
    val isSocks5Native: Boolean
        get() =
            this == OLCRTC || this == WEBDAV || this == QWDTT || this == OPENFLUX || this == CSQTT

    /** OpenFlux's embedded SOCKS5 server has no auth flags upstream - it never expects
     * credentials, unlike the other SOCKS5-native kernels. See ClientConfig.socksNativeValidationError. */
    val socks5SupportsAuth: Boolean get() = this != OPENFLUX
}

enum class XrayConfiguration { WIREGUARD, VLESS }

sealed class KernelConfig {
    data class Turnable(val config: TurnableConfig = TurnableConfig()) : KernelConfig()
    data class Olcrtc(val config: OlcrtcConfig = OlcrtcConfig()) : KernelConfig()
    data class Webdav(val config: WebdavConfig = WebdavConfig()) : KernelConfig()
    data class FreeTurn(val config: FreeTurnConfig = FreeTurnConfig()) : KernelConfig()
    data class Qwdtt(val config: QwdttConfig = QwdttConfig()) : KernelConfig()
    data class OpenFlux(val config: OpenFluxConfig = OpenFluxConfig()) : KernelConfig()
    data class Csqtt(val config: CsqttConfig = CsqttConfig()) : KernelConfig()
    data class Xray(val config: XrayLinkConfig = XrayLinkConfig()) : KernelConfig()

    companion object {
        // The link's own scheme already identifies the kernel, so a single quick-input
        // field can dispatch to the right parser instead of one field per kernel type.
        fun parseUri(uri: String): KernelConfig? {
            val trimmed = uri.trim()
            return when {
                trimmed.startsWith("turnable://", ignoreCase = true) ->
                    TurnableConfig.parse(trimmed)?.let { Turnable(it) }

                trimmed.startsWith(
                    "olcrtc://",
                    ignoreCase = true
                ) || trimmed.startsWith("olconnect://", ignoreCase = true) ->
                    OlcrtcConfig.parse(trimmed)?.let { Olcrtc(it) }

                trimmed.startsWith(
                    "webdav://",
                    ignoreCase = true
                ) || trimmed.startsWith("webdavs://", ignoreCase = true) ->
                    WebdavConfig.parse(trimmed)?.let { Webdav(it) }

                trimmed.startsWith("freeturn://", ignoreCase = true) ->
                    FreeTurnConfig.parse(trimmed)?.let { FreeTurn(it) }

                trimmed.startsWith(
                    "qwdtt://",
                    ignoreCase = true
                ) || trimmed.startsWith("qwdtt:config", ignoreCase = true) ||
                        trimmed.startsWith("wdtt://", ignoreCase = true) ->
                    QwdttConfig.parse(trimmed)?.let { Qwdtt(it) }

                trimmed.startsWith("openflux://", ignoreCase = true) ->
                    OpenFluxConfig.parse(trimmed)?.let { OpenFlux(it) }

                trimmed.startsWith("csqtt://", ignoreCase = true) ->
                    CsqttConfig.parse(trimmed)?.let { Csqtt(it) }

                else -> XrayLinkConfig.parse(trimmed)?.let { Xray(it) }
            }
        }
    }
}

// ClientConfig and Profile both just hold a KernelConfig - kept as extensions here so neither
// has to duplicate this when() themselves.
val KernelConfig.variant: KernelVariant
    get() = when (this) {
        is KernelConfig.Turnable -> KernelVariant.TURNABLE
        is KernelConfig.Olcrtc -> KernelVariant.OLCRTC
        is KernelConfig.Webdav -> KernelVariant.WEBDAV
        is KernelConfig.FreeTurn -> KernelVariant.FREETURN
        is KernelConfig.Qwdtt -> KernelVariant.QWDTT
        is KernelConfig.OpenFlux -> KernelVariant.OPENFLUX
        is KernelConfig.Csqtt -> KernelVariant.CSQTT
        is KernelConfig.Xray -> KernelVariant.XRAY
    }

// Per-kernel display text (name, icon, config screen, ...) lives on each kernel/*/*.kt's Kernel
// implementation now - see com.wireturn.app.kernel.KernelRegistry.

data class ClientConfig(
    val listenAddr: String = DEFAULT_LISTEN_ADDR,
    val socksAddr: String = DEFAULT_SOCKS_ADDR,
    val isSocksAuthEnabled: Boolean = true,
    val socksUser: String = "",
    val socksPass: String = "",
    // Shared between OLCRTC and WEBDAV (the two SOCKS5-native kernels, see socksAddr above) -
    // resolves that kernel's own entry-point hostname (olcRTC's signaling provider, or the
    // WebDAV backend) before/outside the tunnel, useful when the OS resolver is
    // unreliable/filtered/blocked. Has no effect on traffic routed *through* the tunnel once
    // it's up - that's always resolved on the other side, never on this client. Optional for
    // both cores - blank means "use the OS resolver" (see NewResolver("") in olcrtc's
    // internal/protect/protect.go, and webdav-tunnel's own -dns docs); DEFAULT_DNS is only ever
    // shown as a placeholder, never silently substituted in.
    val dns: String = "",
    val goDnsGo: Boolean = false,
    val useCustomCerts: Boolean = true,
    // VK call IDs (or whole call links), comma separated, for the profiles that leave their own
    // blank - see withVkDefaults. A device setting, never part of a profile.
    val defaultVkCalls: String = "",
    // A VK account's access token for the profiles that run on one and leave their own blank (CSQTT's
    // account mode, qWDTT's "by token") - see withVkDefaults. A device setting like defaultVkCalls:
    // never in a profile or its links.
    val defaultVkToken: String = "",
    val kernelConfig: KernelConfig = KernelConfig.Turnable(),
    // Universal quick-input field: the scheme in the link (turnable://, olcrtc://, webdav(s)://,
    // freeturn://) already says which kernel it is, so one field replaces the four below.
    @SerializedName("uri") val uri: String = "",
    // --- LEGACY: kept only so older exported configs still parse. Prefer `uri` above. ---
    @SerializedName("turnableUrl") val turnableUrl: String = "",
    @SerializedName("olcrtcUrl") val olcrtcUrl: String = "",
    @SerializedName("webdavUrl") val webdavUrl: String = "",
    @SerializedName("freeturnUrl") val freeturnUrl: String = ""
    // --- END LEGACY ---
) {
    val kernelVariant: KernelVariant get() = kernelConfig.variant

    fun fillDefaults(): ClientConfig {
        val cleanedUser = ValidatorUtils.cleanProxyString(socksUser)
        val cleanedPass = socksPass.trim()

        val validListen =
            if (ValidatorUtils.isValidHostPort(listenAddr)) listenAddr else DEFAULT_LISTEN_ADDR
        val validSocks =
            if (ValidatorUtils.isValidHostPort(socksAddr)) socksAddr else DEFAULT_SOCKS_ADDR

        var currentKc = kernelConfig
        if (uri.isNotBlank()) {
            KernelConfig.parseUri(uri)?.let { currentKc = it }
        } else if (turnableUrl.isNotBlank()) {
            TurnableConfig.parse(turnableUrl)?.let { currentKc = KernelConfig.Turnable(it) }
        } else if (olcrtcUrl.isNotBlank()) {
            OlcrtcConfig.parse(olcrtcUrl)?.let { currentKc = KernelConfig.Olcrtc(it) }
        } else if (webdavUrl.isNotBlank()) {
            WebdavConfig.parse(webdavUrl)?.let { currentKc = KernelConfig.Webdav(it) }
        } else if (freeturnUrl.isNotBlank()) {
            FreeTurnConfig.parse(freeturnUrl)?.let { currentKc = KernelConfig.FreeTurn(it) }
        }

        var current = this.copy(
            listenAddr = validListen,
            socksAddr = validSocks,
            socksUser = cleanedUser,
            socksPass = cleanedPass,
            goDnsGo = goDnsGo,
            kernelConfig = currentKc,
            uri = "",
            turnableUrl = "",
            olcrtcUrl = "",
            webdavUrl = ""
        )

        if (current.isSocksAuthEnabled && (current.socksUser.isBlank() || current.socksPass.isBlank())) {
            val allowed = listOf('A'..'Z', 'a'..'z', '0'..'9').flatten()
            current = current.copy(
                socksUser = current.socksUser.ifBlank {
                    (1..8).map { allowed.random() }.joinToString("")
                },
                socksPass = current.socksPass.ifBlank {
                    (1..12).map { allowed.random() }.joinToString("")
                }
            )
        }
        return current.copy(
            kernelConfig = when (val k = current.kernelConfig) {
                is KernelConfig.Turnable -> KernelConfig.Turnable(k.config.sanitize())
                is KernelConfig.Olcrtc -> KernelConfig.Olcrtc(k.config.fillDefaults())
                is KernelConfig.Webdav -> KernelConfig.Webdav(k.config.fillDefaults())
                is KernelConfig.FreeTurn -> KernelConfig.FreeTurn(k.config.sanitize())
                is KernelConfig.Qwdtt -> KernelConfig.Qwdtt(k.config.sanitize())
                is KernelConfig.OpenFlux -> KernelConfig.OpenFlux(k.config.fillDefaults())
                is KernelConfig.Csqtt -> KernelConfig.Csqtt(k.config.sanitize())
                is KernelConfig.Xray -> KernelConfig.Xray(k.config.sanitize())
            }
        )
    }

    val connectableAddress: String get() = listenAddr.replace("0.0.0.0:", "127.0.0.1:")

    /** [defaultVkCalls] as IDs: links cut to the part after /call/join/, blanks and repeats out. */
    val defaultVkCallIds: List<String>
        get() = ((defaultVkCalls as String?) ?: "").split(Regex("[,\\s]+"))
            .map(CsqttConfig::stripVkCallUrl).filter(String::isNotEmpty).distinct()

    /**
     * This config with the kernel's blank VK call field taken from [defaultVkCalls]: all of the
     * IDs where the kernel takes several at once (FreeTurn's links, qWDTT's and CSQTT's hashes),
     * the first where it takes one (Turnable's call, on VK only); and a blank token, where the
     * profile runs on one (CSQTT's account mode, qWDTT's "by token"), from [defaultVkToken]. What
     * runs and what's checked - never saved, so the profile itself stays blank and follows the
     * settings.
     */
    fun withVkDefaults(): ClientConfig {
        val token = ((defaultVkToken as String?) ?: "").trim()
        val k0 = kernelConfig
        if (k0 is KernelConfig.Csqtt && k0.config.vkAccount && k0.config.profileToken()
                .isEmpty() && token.isNotEmpty()
        ) {
            return copy(kernelConfig = KernelConfig.Csqtt(k0.config.copy(vkToken = token)))
        }
        // qWDTT takes both: a credentials service's fallback joins with the token too.
        val k1 = if (k0 is KernelConfig.Qwdtt && k0.config.vkByToken &&
            k0.config.profileToken().isEmpty() && token.isNotEmpty()
        ) KernelConfig.Qwdtt(k0.config.copy(vkToken = token)) else k0
        val ids = defaultVkCallIds.takeIf { it.isNotEmpty() }
            ?: return if (k1 === k0) this else copy(kernelConfig = k1)
        val all = ids.joinToString(",")
        val filled = when (val k = k1) {
            is KernelConfig.FreeTurn ->
                if (!k.config.isDirect && k.config.links.isBlank()) KernelConfig.FreeTurn(
                    k.config.copy(
                        links = all
                    )
                ) else k

            // Not VK Teams, which starts calls of its own. On a credentials service these are for its
            // own mode, the one it runs in when the service can't be reached (QwdttKernel.prepare).
            is KernelConfig.Qwdtt ->
                if (k.config.vkHashes.isBlank() && k.config.vkMode() != VkMode.TEAMS) {
                    KernelConfig.Qwdtt(k.config.copy(vkHashes = all))
                } else k

            is KernelConfig.Csqtt ->
                if (k.config.vkHashes.isBlank()) KernelConfig.Csqtt(k.config.copy(vkHashes = all)) else k

            is KernelConfig.Turnable ->
                if (k.config.platformId == TurnableConfig.PLATFORM_VK && k.config.callId.isBlank()) {
                    KernelConfig.Turnable(k.config.copy(callId = ids.first()))
                } else k

            else -> k
        }
        return if (filled === kernelConfig) this else copy(kernelConfig = filled)
    }

    // On withVkDefaults: a profile that leaves its call IDs to the setting is complete.
    fun getValidationErrorResId(): Int? = when (val k = withVkDefaults().kernelConfig) {
        is KernelConfig.Turnable -> if (!k.config.isValid()) R.string.error_settings_empty else null
        is KernelConfig.Olcrtc -> socksNativeValidationError(k.config.isValid())
        is KernelConfig.Webdav -> if (!k.config.isValid()) R.string.error_settings_empty else null
        is KernelConfig.FreeTurn -> if (!k.config.isValid()) R.string.error_settings_empty else null
        is KernelConfig.Qwdtt -> socksNativeValidationError(k.config.isValid())
        is KernelConfig.OpenFlux ->
            if (k.config.lacksScriptKey) R.string.error_openflux_script_key
            else socksNativeValidationError(k.config.isValid())
        is KernelConfig.Csqtt -> socksNativeValidationError(k.config.isValid())
        is KernelConfig.Xray -> if (!k.config.isValid()) R.string.error_settings_empty else null
    }

    // Shared by every SOCKS5-native kernel: besides its own config being filled in, a public
    // (non-loopback) SOCKS5 listen address must have auth enabled - except OpenFlux, whose
    // binary can't authenticate at all, so a public bind is never allowed for it regardless of
    // the isSocksAuthEnabled toggle (that toggle would otherwise give a false sense of security).
    private fun socksNativeValidationError(configIsValid: Boolean): Int? = when {
        !configIsValid -> R.string.error_settings_empty
        !ValidatorUtils.isLoopbackHostPort(socksAddr) && !kernelVariant.socks5SupportsAuth -> R.string.error_socks_public_no_auth_support
        !isSocksAuthEnabled && !ValidatorUtils.isLoopbackHostPort(socksAddr) -> R.string.error_socks_public_requires_auth
        else -> null
    }

    val isValid: Boolean get() = getValidationErrorResId() == null

    companion object {
        const val DEFAULT_LISTEN_ADDR = "127.0.0.1:9000"
        const val DEFAULT_SOCKS_ADDR = "127.0.0.1:2081"

        // Yandex DNS - stays reachable under allow-list-only restrictions where 1.1.1.1/8.8.8.8
        // typically aren't.
        const val DEFAULT_DNS = "77.88.8.8:53"
    }
}

data class XraySettings(
    val socksBindAddress: String = DEFAULT_SOCKS_BIND_ADDRESS,
    val httpBindAddress: String = "",
    val isProxyAuthEnabled: Boolean = true,
    val proxyUser: String = "",
    val proxyPass: String = "",
    // General, profile-independent xray-client settings - see the "Routing (applies to
    // every mode)" section of external/vless-client/README.md.
    val dns: String = DEFAULT_DNS,
    val routeDirect: String = "",
    val routeBlock: String = "",
    val fakeDns: Boolean = false,
    // Splits the TLS ClientHello of direct connections to the server (vless-client's
    // -fragment, see XrayService) so DPI can't read the SNI from a single packet.
    val fragment: Boolean = false,
    // Its parts - see FragmentParams.
    val fragmentPackets: String = FragmentParams.DEFAULT_PACKETS,
    val fragmentLength: String = FragmentParams.DEFAULT_LENGTH,
    val fragmentDelay: String = FragmentParams.DEFAULT_DELAY,
    // The server's domain resolved through DoH rather than the system resolver - see
    // ServerResolveParams; the IP is optional.
    val serverResolve: Boolean = false,
    val serverResolveDoh: String = ServerResolveParams.DEFAULT_DOH,
    val serverResolveIp: String = ServerResolveParams.DEFAULT_IP,
    // Junk UDP packets before the first one to the server, for UDP transports - see NoiseParams.
    val noise: Boolean = false,
    val noisePackets: String = NoiseParams.DEFAULT,
    // Which geoip.dat/geosite.dat variant is currently installed - see GeoAssetsManager.
    val geoVariant: String = "runetfreedom",
    // ByeDPI next to Xray (see ByeDpi, XrayService): dpiBypassRoute is sent straight out through
    // it instead of into the tunnel, while vless-client's check finds that path working.
    val dpiBypass: Boolean = false,
    // ciadpi's own options (its desync strategy), as in ByeByeDPI's command-line mode.
    val dpiBypassArgs: String = com.wireturn.app.ByeDpi.DEFAULT_ARGS,
    // vless-client -route-dpi entries, same format as routeDirect.
    val dpiBypassRoute: String = com.wireturn.app.ByeDpi.DEFAULT_ROUTE,
    // A fixed loopback port for ByeDPI (another app may need its own); blank = a free one each start.
    val dpiBypassPort: String = "",
    // How many servers a subscription's ping check (XrayLinkTester) tests at once.
    val pingCheckConcurrency: Int = DEFAULT_PING_CHECK_CONCURRENCY,
    // Restart Xray in place when the device's network changes (CoreService -> XrayService.reload),
    // so its connections to the server don't stay on the old network.
    val reloadOnNetworkChange: Boolean = true
) {
    fun fillDefaults(): XraySettings {
        val cleanedUser = ValidatorUtils.cleanProxyString(proxyUser)
        val cleanedPass = proxyPass.trim()

        val validSocks =
            if (ValidatorUtils.isValidHostPort(socksBindAddress)) socksBindAddress else DEFAULT_SOCKS_BIND_ADDRESS
        val validHttp =
            if (httpBindAddress.isBlank() || ValidatorUtils.isValidHostPort(httpBindAddress)) {
                httpBindAddress
            } else {
                ""
            }

        var current = this.copy(
            socksBindAddress = validSocks,
            httpBindAddress = validHttp,
            proxyUser = cleanedUser,
            proxyPass = cleanedPass,
            dns = dns.trim().ifBlank { DEFAULT_DNS },
            routeDirect = (routeDirect as Any?)?.toString()?.trim() ?: "",
            routeBlock = (routeBlock as Any?)?.toString()?.trim() ?: "",
            dpiBypassArgs = (dpiBypassArgs as Any?)?.toString()?.trim()?.ifBlank { null }
                ?: com.wireturn.app.ByeDpi.DEFAULT_ARGS,
            dpiBypassRoute = (dpiBypassRoute as Any?)?.toString()?.trim()
                ?: com.wireturn.app.ByeDpi.DEFAULT_ROUTE,
            dpiBypassPort = (dpiBypassPort as Any?)?.toString()?.trim()
                ?.takeIf { com.wireturn.app.ByeDpi.isValidPort(it) } ?: "",
            fragmentPackets = (fragmentPackets as Any?)?.toString()?.trim()?.lowercase()
                ?.takeIf(FragmentParams::isValidPackets) ?: FragmentParams.DEFAULT_PACKETS,
            fragmentLength = (fragmentLength as Any?)?.toString()?.trim()
                ?.takeIf(FragmentParams::isValidLength) ?: FragmentParams.DEFAULT_LENGTH,
            fragmentDelay = (fragmentDelay as Any?)?.toString()?.trim()
                ?.takeIf(FragmentParams::isValidDelay) ?: FragmentParams.DEFAULT_DELAY,
            serverResolveDoh = (serverResolveDoh as Any?)?.toString()?.trim()
                ?.takeIf(ServerResolveParams::isValidDoh) ?: ServerResolveParams.DEFAULT_DOH,
            // Blank is the user's own choice (the DoH server's name through the system DNS);
            // only a missing or broken value falls back to the default.
            serverResolveIp = (serverResolveIp as Any?)?.toString()?.trim()
                ?.takeIf(ServerResolveParams::isValidIp) ?: ServerResolveParams.DEFAULT_IP,
            noisePackets = (noisePackets as Any?)?.toString()?.let(NoiseParams::normalize)
                ?: NoiseParams.DEFAULT
        )

        if (current.isProxyAuthEnabled && (current.proxyUser.isBlank() || current.proxyPass.isBlank())) {
            val allowed = listOf('A'..'Z', 'a'..'z', '0'..'9').flatten()
            current = current.copy(
                proxyUser = current.proxyUser.ifBlank {
                    (1..8).map { allowed.random() }.joinToString("")
                },
                proxyPass = current.proxyPass.ifBlank {
                    (1..12).map { allowed.random() }.joinToString("")
                }
            )
        }
        return current
    }

    val connectableAddress: String get() = socksBindAddress.replace("0.0.0.0:", "127.0.0.1:")

    /** vless-client's -fragment for [fragment]'s parts. */
    val fragmentArg: String get() = FragmentParams.arg(fragmentPackets, fragmentLength, fragmentDelay)

    /**
     * vless-client's flags for how it reaches the server - -fragment, -server-resolve-*, -noise:
     * for a link or WireGuard, not a config of its own. A part that isn't valid is left out
     * rather than passed on - vless-client wouldn't start with it.
     */
    fun serverConnectionArgs(): List<String> = buildList {
        if (fragment) addAll(listOf("-fragment", fragmentArg))
        if (serverResolve && ServerResolveParams.isValidDoh(serverResolveDoh)) {
            addAll(listOf("-server-resolve-doh", serverResolveDoh.trim()))
            serverResolveIp.trim().takeIf { it.isNotEmpty() && ServerResolveParams.isValidIp(it) }
                ?.let { addAll(listOf("-server-resolve-ip", it)) }
        }
        if (noise) NoiseParams.normalize(noisePackets)?.let { addAll(listOf("-noise", it)) }
    }

    companion object {
        const val DEFAULT_SOCKS_BIND_ADDRESS = "127.0.0.1:1080"
        const val DEFAULT_HTTP_BIND_ADDRESS = "127.0.0.1:8080"
        const val DEFAULT_DNS = "8.8.8.8,1.1.1.1"
        const val DEFAULT_PING_CHECK_CONCURRENCY = 8
        const val MAX_PING_CHECK_CONCURRENCY = 32
    }
}

data class XrayConfig(
    val enabled: Boolean = false,
    val protocol: XrayConfiguration = XrayConfiguration.WIREGUARD
)

data class VlessConfig(
    @SerializedName("vlessLink") val vlessLink: String = "",
    @SerializedName("isDualRoute") val isDualRoute: Boolean = false,
    // Legacy: dual route's direct address, from when the link could hold the kernel's local one.
    // Only read to migrate it (see migrateDirectAddress) - the link's own address is the direct one.
    @SerializedName("directAddress") val directAddress: String = "",
    @SerializedName("hcInterval") val hcInterval: String = "30",
    // Blank = vless-client's own default (connectivitycheck.gstatic.com/generate_204).
    @SerializedName("hcDestination") val hcDestination: String = "",
    @SerializedName("mux") val mux: String = "0",
    // VLESS/Trojan-over-SOCKS5: dials the link's own connection through the socks5-native
    // kernel's local socks5 (dialerProxy) instead of using it as a plain upstream. Only
    // meaningful for socks5-native kernels (olcrtc/webdav) - see XrayService.isSocks5Native.
    @SerializedName("isSocks5Chain") val isSocks5Chain: Boolean = false
) {
    fun isValid(): Boolean = ValidatorUtils.isValidVlessLink(vlessLink)
    fun sanitize(): VlessConfig = copy(
        vlessLink = (vlessLink as Any?)?.toString()?.take(4096) ?: "",
        directAddress = (directAddress as Any?)?.toString()?.take(500) ?: "",
        hcInterval = (hcInterval as Any?)?.toString()?.take(20) ?: "30",
        hcDestination = (hcDestination as Any?)?.toString()?.trim()?.take(500) ?: "",
        mux = (mux as Any?)?.toString()?.take(20) ?: "0"
    ).migrateDirectAddress()

    fun fillDefaults(): VlessConfig = copy(
        hcInterval = hcInterval.ifBlank { "30" },
        mux = mux.ifBlank { "0" }
    ).migrateDirectAddress()

    /**
     * Moves a legacy [directAddress] into the link itself. With dual route on, the link's own
     * address was never dialed - the direct route went to directAddress, and the tunnel route
     * swaps in the kernel's address (or chains to directAddress too) - so the link takes it over
     * and nothing changes. With dual route off it was unused and is just dropped.
     */
    private fun migrateDirectAddress(): VlessConfig {
        // GSON can leave it null on an old/partial JSON despite the non-null type.
        val direct = (directAddress as String?) ?: return copy(directAddress = "")
        if (direct.isBlank()) return this
        val link = if (isDualRoute) ValidatorUtils.withLinkAddress(vlessLink, direct)
            ?: vlessLink else vlessLink
        return copy(vlessLink = link, directAddress = "")
    }
}

data class WgConfig(
    @SerializedName("privateKey") val privateKey: String = "",
    @SerializedName("address") val address: String = "",
    @SerializedName("mtu") val mtu: String = "1280",
    @SerializedName("publicKey") val publicKey: String = "",
    @SerializedName("endpoint") val endpoint: String = "127.0.0.1:9000",
    @SerializedName("persistentKeepalive") val persistentKeepalive: String = "25"
) {
    fun isValid(): Boolean =
        privateKey.isNotBlank() && address.isNotBlank() && publicKey.isNotBlank()

    fun fillDefaults(): WgConfig = copy(
        mtu = (mtu as Any?)?.toString()?.ifBlank { "1280" } ?: "1280",
        persistentKeepalive = (persistentKeepalive as Any?)?.toString()?.ifBlank { "25" } ?: "25"
    )

    fun toWgString(): String =
        "[Interface]\nPrivateKey = $privateKey\nAddress = $address\nMTU = $mtu\n\n[Peer]\nPublicKey = $publicKey\nEndpoint = $endpoint\nPersistentKeepalive = $persistentKeepalive"

    companion object {
        // AmneziaWG's extra [Interface]/[Peer] keys (mirrors turn-proxy-android's CoreConfigJson,
        // itself mirroring free-turn-proxy's internal/tunnel/wgconf). Xray's WireGuard has no
        // AmneziaWG support and would silently drop them, never getting through to an AWG server.
        private val AMNEZIA_KEYS = setOf(
            "jc", "jmin", "jmax", "s1", "s2", "s3", "s4",
            "h1", "h2", "h3", "h4", "headerprotectionkey",
            "i1", "i2", "i3", "i4", "i5",
            "contentpaddingaddition", "rekeyaftertime", "rekeytimeout",
            "rejectaftertime", "keepalivetimeout", "maxhandshakeattempts",
            "randomtrailers", "disablecookies"
        )

        fun isAmneziaConfig(text: String): Boolean =
            text.lineSequence().any { line ->
                line.substringBefore('#').substringBefore(';').substringBefore('=').trim()
                    .lowercase() in AMNEZIA_KEYS
            }

        fun parse(text: String): WgConfig {
            val trimmed = text.trim()
            // Panels like 3x-ui export WireGuard as a single-line URI instead of a wg-quick
            // config: wireguard://<urlencoded-private-key>@host:port?address=..&mtu=..&publickey=..#name
            if (trimmed.startsWith("wireguard://", ignoreCase = true)) {
                parseUri(trimmed)?.let { return it }
            }
            var pk = ""
            var ad = ""
            var m = ""
            var pub = ""
            var ep = ""
            var pkp = ""
            var sec = ""
            text.lineSequence().forEach { l ->
                val t = l.trim()
                if (t.startsWith("[")) {
                    sec = t.lowercase()
                } else if (t.contains("=")) {
                    val k = t.substringBefore("=").trim().lowercase()
                    val v = t.substringAfter("=").trim()
                    if (sec == "[interface]") {
                        when (k) {
                            "privatekey" -> pk = v
                            "address" -> ad = v
                            "mtu" -> m = v
                        }
                    } else if (sec == "[peer]") {
                        when (k) {
                            "publickey" -> pub = v
                            "endpoint" -> ep = v
                            "persistentkeepalive" -> pkp = v
                        }
                    }
                }
            }
            return WgConfig(pk, ad, m, pub, ep, pkp)
        }

        private fun parseUri(uri: String): WgConfig? {
            return try {
                val u = uri.toUri()
                val privateKey = u.encodedUserInfo?.let { Uri.decode(it) } ?: return null
                val host = u.host ?: return null
                val port = u.port.takeIf { it != -1 } ?: return null
                WgConfig(
                    privateKey = privateKey,
                    address = u.getQueryParameter("address") ?: "",
                    mtu = u.getQueryParameter("mtu") ?: "1280",
                    publicKey = u.getQueryParameter("publickey")
                        ?: u.getQueryParameter("public_key") ?: "",
                    endpoint = "$host:$port",
                    persistentKeepalive = u.getQueryParameter("keepalive")
                        ?: u.getQueryParameter("persistentkeepalive") ?: "25"
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

internal data class KernelSnapshot(
    @SerializedName("variant") val variant: String = KernelVariant.TURNABLE.name,
    @SerializedName("turnable") val turnable: TurnableConfig? = null,
    @SerializedName("olcrtc") val olcrtc: OlcrtcConfig? = null,
    @SerializedName("webdav") val webdav: WebdavConfig? = null,
    @SerializedName("freeturn") val freeturn: FreeTurnConfig? = null,
    @SerializedName("qwdtt") val qwdtt: QwdttConfig? = null,
    @SerializedName("openflux") val openflux: OpenFluxConfig? = null,
    @SerializedName("csqtt") val csqtt: CsqttConfig? = null,
    @SerializedName("xray") val xray: XrayLinkConfig? = null
)

data class Profile(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("kernelConfig") val kernelConfig: KernelConfig = KernelConfig.Turnable(),
    @SerializedName(
        "xrayProtocol",
        alternate = ["protocol", "xrayConfiguration"]
    ) val xrayProtocol: XrayConfiguration = XrayConfiguration.WIREGUARD,
    @SerializedName("xrayEnabled", alternate = ["enabled"]) val xrayEnabled: Boolean = false,
    @SerializedName("wgConfig") val wgConfig: WgConfig = WgConfig(),
    @SerializedName("vlessConfig") val vlessConfig: VlessConfig = VlessConfig(),
    @SerializedName("subscriptionId") val subscriptionId: String? = null,
    // The subscription server's own id for this profile entry (its "id" field in the bundle), kept
    // around so the next refresh can re-match this local profile by stable server identity instead
    // of by display name - two entries can share a name, but the server's id should stay unique.
    @SerializedName("subscriptionSourceId") val subscriptionSourceId: String? = null
) {
    // --- STABLE INPUT FIELDS (Used for profile generation and deep linking) ---
    // Universal quick-input field: the scheme in the link (turnable://, olcrtc://, webdav(s)://,
    // freeturn://) already identifies the kernel, so this one field replaces the four below.
    @SerializedName("uri")
    private val uri: String? = null

    // Legacy per-kernel fields, kept only so older exported/generated profiles still parse.
    // Prefer `uri` above for new integrations.
    @SerializedName("turnableUrl")
    private val turnableUrl: String? = null

    @SerializedName("olcrtcUrl")
    private val olcrtcUrl: String? = null

    @SerializedName("webdavUrl")
    private val webdavUrl: String? = null

    @SerializedName("freeturnUrl")
    private val freeturnUrl: String? = null
    // --- END STABLE INPUT FIELDS ---

    val kernelVariant: KernelVariant get() = kernelConfig.variant

    val turnableConfig: TurnableConfig
        get() = (kernelConfig as? KernelConfig.Turnable)?.config ?: TurnableConfig()
    val olcrtcConfig: OlcrtcConfig
        get() = (kernelConfig as? KernelConfig.Olcrtc)?.config ?: OlcrtcConfig()
    val webdavConfig: WebdavConfig
        get() = (kernelConfig as? KernelConfig.Webdav)?.config ?: WebdavConfig()
    val freeturnConfig: FreeTurnConfig
        get() = (kernelConfig as? KernelConfig.FreeTurn)?.config ?: FreeTurnConfig()
    val qwdttConfig: QwdttConfig
        get() = (kernelConfig as? KernelConfig.Qwdtt)?.config ?: QwdttConfig()
    val openFluxConfig: OpenFluxConfig
        get() = (kernelConfig as? KernelConfig.OpenFlux)?.config ?: OpenFluxConfig()
    val csqttConfig: CsqttConfig
        get() = (kernelConfig as? KernelConfig.Csqtt)?.config ?: CsqttConfig()
    val xrayLinkConfig: XrayLinkConfig
        get() = (kernelConfig as? KernelConfig.Xray)?.config ?: XrayLinkConfig()

    fun isEmpty(): Boolean = when (val k = kernelConfig) {
        is KernelConfig.Turnable -> !k.config.isValid()
        is KernelConfig.Olcrtc -> !k.config.isValid()
        is KernelConfig.Webdav -> !k.config.isValid()
        is KernelConfig.FreeTurn -> !k.config.isValid()
        is KernelConfig.Qwdtt -> !k.config.isValid()
        is KernelConfig.OpenFlux -> !k.config.isValid()
        is KernelConfig.Csqtt -> !k.config.isValid()
        is KernelConfig.Xray -> !k.config.isValid()
    } && !wgConfig.isValid() && !vlessConfig.isValid()

    fun sanitize(defaultName: String = "Profile"): Profile {
        // GSON can bypass Kotlin's null-safety, so we must handle nulls manually
        val safeId = (id as String?) ?: java.util.UUID.randomUUID().toString()
        val safeName = (name as String?) ?: defaultName

        var currentKc = (kernelConfig as KernelConfig?) ?: KernelConfig.Turnable()
        val prot = (xrayProtocol as XrayConfiguration?) ?: XrayConfiguration.WIREGUARD
        val en = (xrayEnabled as Boolean?) ?: false

        // Profile generation from quick-input URLs
        if (uri?.isNotBlank() == true) {
            KernelConfig.parseUri(uri)?.let { currentKc = it }
        } else if (turnableUrl?.isNotBlank() == true) {
            TurnableConfig.parse(turnableUrl)?.let { currentKc = KernelConfig.Turnable(it) }
        } else if (olcrtcUrl?.isNotBlank() == true) {
            OlcrtcConfig.parse(olcrtcUrl)?.let { currentKc = KernelConfig.Olcrtc(it) }
        } else if (webdavUrl?.isNotBlank() == true) {
            WebdavConfig.parse(webdavUrl)?.let { currentKc = KernelConfig.Webdav(it) }
        } else if (freeturnUrl?.isNotBlank() == true) {
            FreeTurnConfig.parse(freeturnUrl)?.let { currentKc = KernelConfig.FreeTurn(it) }
        }

        // Deep safety for WG and VLESS
        val wgc = (wgConfig as Any? as? WgConfig ?: WgConfig()).fillDefaults()
        val vc = (vlessConfig as Any? as? VlessConfig ?: VlessConfig()).sanitize().fillDefaults()

        val finalName = safeName.takeIf { it.isNotBlank() }?.take(100) ?: defaultName

        val sanitizedKc = when (currentKc) {
            is KernelConfig.Turnable -> KernelConfig.Turnable(currentKc.config.sanitize())
            is KernelConfig.Olcrtc -> {
                val sc = currentKc.config.sanitize()
                KernelConfig.Olcrtc(if (sc.mimo.isBlank()) sc.copy(mimo = finalName) else sc)
            }

            is KernelConfig.Webdav -> KernelConfig.Webdav(currentKc.config.fillDefaults())
            is KernelConfig.FreeTurn -> KernelConfig.FreeTurn(currentKc.config.sanitize())
            is KernelConfig.Qwdtt -> KernelConfig.Qwdtt(currentKc.config.sanitize())
            is KernelConfig.OpenFlux -> KernelConfig.OpenFlux(currentKc.config.sanitize())
            is KernelConfig.Csqtt -> KernelConfig.Csqtt(currentKc.config.sanitize())
            is KernelConfig.Xray -> KernelConfig.Xray(currentKc.config.sanitize())
        }

        return copy(
            id = safeId,
            name = finalName,
            kernelConfig = sanitizedKc,
            xrayProtocol = prot,
            // The profile's link already is the Xray connection - an overlay on top (its dual
            // route above all) would only have the core wait on a route it never takes.
            xrayEnabled = en && sanitizedKc !is KernelConfig.Xray,
            vlessConfig = vc,
            wgConfig = wgc
        )
    }
}

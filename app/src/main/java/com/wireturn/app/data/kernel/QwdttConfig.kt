package com.wireturn.app.data.kernel

import android.net.Uri
import com.google.gson.annotations.SerializedName

// Mirrors the official qWDTT client's (github.com/SpaceNeuroX/proxy-turn-vk-android) own
// `qwdtt://config?...` share-link fields 1:1, since paid ready-made configs for that client are
// what this kernel exists to accept. Only `-mode socks` is supported (see go_client/main.go) - it
// terminates the VK-TURN-relayed userspace WireGuard tunnel in-process and exposes it as a plain
// local SOCKS5, same shape as OLCRTC/WEBDAV, so socksAddr/auth live on ClientConfig, not here.
// The link's own `port` field (its local UDP listen port) isn't kept either - like Turnable/
// FreeTurn, that's just ClientConfig.listenAddr, a local machine setting, never shared in a link.
/** A qWDTT profile's way into VK: [QwdttConfig.vkTeams], anonymous, or [QwdttConfig.vkAccount]. */
enum class VkMode { TEAMS, ANONYMOUS, ACCOUNT }

data class QwdttConfig(
    @SerializedName("peer") val peer: String = "",
    @SerializedName("hashes") val vkHashes: String = "",
    @SerializedName("password") val password: String = "",
    @SerializedName("workers") val workers: Int = 9,
    @SerializedName("obfs") val obfsMode: String = "audio",
    @SerializedName("turn_tcp") val turnTcp: Boolean = false,
    @SerializedName("go_dns") val goDns: String = GoDns.DEFAULT,
    // -notls: direct mode, RTP-obfs AEAD without DTLS on top of TURN. Only works if the server was
    // itself started with -listen-direct - it's a compatibility switch, not a speed/privacy knob,
    // so it must match whatever the peer server actually expects.
    @SerializedName("no_tls") val noTls: Boolean = false,
    // Maps to "-captcha-mode wv": skips the binary's own automatic captcha-solving chain and
    // always requests our WebView (see CoreService.handleQwdttLog's "selected" branch). Trades
    // away the cases auto-solving would have handled silently for a captcha prompt every time.
    @SerializedName("manual_captcha") val manualCaptcha: Boolean = false,
    // The server's raw-IP port (its -listen-raw, a separate listener next to the regular one;
    // the official client's default is 56003). Set = the server does raw IP, so a VPN without
    // Xray runs "-mode rawtun" there and hands the kernel the TUN itself (Kernel.supportsNativeTun);
    // blank = no raw mode, always "-mode socks" as before. Not part of the official link format.
    @SerializedName("raw_port") val rawPort: String = "",
    // The link's `dk` (qWDTT 1.4.5+): the server's diagnostics key, passed as -diag-key so the
    // binary's connection check can also query the server side. Blank = client-side checks only.
    @SerializedName("diag_key") val diagKey: String = "",
    // -device-id: the server binds a password to device ids (one device by default). Null = a
    // profile from before this field, kept on the binary's own "unknown" that WireTurn always sent
    // so far - a password already bound to it would be refused under any other id. Blank = this
    // device's ANDROID_ID, as the official client sends (THIS_DEVICE, what new profiles get).
    // Anything else is sent as is. Gson leaves null out, so it stays null through a save.
    @SerializedName("device_id") val deviceId: String? = null,
    // "-vk-auth account": the core asks for each call's TURN server (VK_AUTH_REQUIRED) instead of
    // joining anonymously, and the app joins the call as the VK account it's signed in to
    // (VkCallJoin) - for when VK lets no anonymous guests into calls. Local like deviceId: the
    // official client keeps it as a device setting, its links don't carry it. On by default: VK
    // lets no anonymous guests into calls, so a new profile - from a link or a subscription too -
    // starts in the mode that can join.
    @SerializedName("vk_account") val vkAccount: Boolean = true,
    // Account mode's streams per call link (1.4.6+ "-account-per-hash"): VK gives an account 10
    // TURN relays per call, the core's default of 8 keeps 2 spare for connections a network change
    // left behind. Takes the place of [workers] there, so switching modes keeps both. Local too.
    @SerializedName("account_per_hash") val accountPerHash: Int = DEFAULT_ACCOUNT_PER_HASH,
    // A subscription's TURN credentials service (TURNPLUS's "credsUrl"): set = the calls and
    // their TURN servers come from it (kernel/TurnCredsService) - account mode on its calls, with
    // no VK sign-in and no call IDs of the profile's own. Not part of any link.
    @SerializedName("creds_url") val credsUrl: String = "",
    // Its bearer token ("credsToken") - a secret like the password: never logged.
    @SerializedName("creds_token") val credsToken: String = "",
    // Account mode "by token": the app joins the calls through VK's API with a VK access token
    // ([vkToken], or the settings' ClientConfig.defaultVkToken when blank) instead of the app
    // WebViews' VK session - a token doesn't expire, and one bought is swapped in a field. Local
    // like vkAccount: the official client has nothing of the kind, links don't carry it.
    @SerializedName("vk_by_token") val vkByToken: Boolean = false,
    // The account's token, as CsqttConfig.vkToken: typed in, got by signing in (VkLoginActivity),
    // or a whole OAuth redirect address. A secret: never logged, never in a link.
    @SerializedName("vk_token") val vkToken: String = "",
    // "-vk-auth teams" (1.5.0+): the core registers a VK Teams guest for every 9 streams, starts
    // its own OK Calls call and takes the TURN server from the reply - no VK account, no call IDs.
    // Takes the place of [vkAccount] when on. Null = a profile from before it, kept in the mode it
    // had; new profiles and links get true (like deviceId). A credentials service still wins.
    // Local like vkAccount: the official client keeps it as a device setting, links don't carry it.
    @SerializedName("vk_teams") val vkTeams: Boolean? = null
) {
    fun isValid(): Boolean = peer.isNotBlank() && password.isNotBlank() &&
            (vkHashes.isNotBlank() || hasCredsService() || usesVkTeams()) &&
            (!joinsByVkToken() || profileToken().isNotEmpty())

    /** Whether the calls and their credentials come from [credsUrl] - see the field. */
    fun hasCredsService(): Boolean = credsUrl.isNotBlank() && credsToken.isNotBlank()

    /** "-vk-auth teams": the profile's [vkTeams], unless a credentials service gives the calls. */
    fun usesVkTeams(): Boolean = vkTeams == true && !hasCredsService()

    /** "-vk-auth account": the profile's [vkAccount] outside VK Teams, and always on a credentials service. */
    fun accountMode(): Boolean = hasCredsService() || (vkAccount && vkTeams != true)

    /** The profile's own way into VK, as its screen offers them - a credentials service aside. */
    fun vkMode(): VkMode = when {
        vkTeams == true -> VkMode.TEAMS
        vkAccount -> VkMode.ACCOUNT
        else -> VkMode.ANONYMOUS
    }

    /** This profile in [mode] - VK Teams keeps [vkAccount] for when it's switched off again. */
    fun withVkMode(mode: VkMode): QwdttConfig = when (mode) {
        VkMode.TEAMS -> copy(vkTeams = true)
        VkMode.ANONYMOUS -> copy(vkTeams = false, vkAccount = false)
        VkMode.ACCOUNT -> copy(vkTeams = false, vkAccount = true)
    }

    /**
     * This config with [local]'s device-only settings - the device id, the way into VK, joining by
     * token: links and subscriptions don't carry them, so a refresh or a pasted link keeps them.
     */
    fun withLocalOf(local: QwdttConfig): QwdttConfig = copy(
        deviceId = local.deviceId,
        vkAccount = local.vkAccount,
        vkTeams = local.vkTeams,
        accountPerHash = local.accountPerHash,
        vkByToken = local.vkByToken,
        vkToken = local.vkToken
    )

    /** Whether the calls are joined as the app's VK account: account mode, no credentials service. */
    fun joinsAsVkAccount(): Boolean = accountMode() && !hasCredsService()

    /** Whether they're joined with [vkToken] rather than the VK sign-in - see [vkByToken]. */
    fun joinsByVkToken(): Boolean = joinsAsVkAccount() && vkByToken

    /** [vkToken] as VK's API takes it: the access_token of a pasted redirect, or as is. */
    fun profileToken(): String = CsqttConfig.cleanVkToken(vkToken)

    /**
     * The token the app joins with when it joins as the VK account - also a credentials service's
     * fallback (QwdttKernel.prepare). Null: by the VK sign-in.
     */
    fun joinToken(): String? = if (vkByToken) profileToken() else null

    /** [accountPerHash] within what VK gives an account per call; unset (0) is the default. */
    fun accountStreamsPerCall(): Int =
        if (accountPerHash <= 0) DEFAULT_ACCOUNT_PER_HASH else accountPerHash.coerceAtMost(
            MAX_ACCOUNT_PER_HASH
        )

    /**
     * What goes to -n: [workers], in VK Teams [teamsWorkers], in account mode [accountStreamsPerCall]
     * for each call link.
     */
    fun workerCount(): Int = when {
        usesVkTeams() -> teamsWorkers()
        accountMode() -> accountStreamsPerCall() * callCount().coerceAtLeast(1)
        else -> workers
    }

    /**
     * [workers] as VK Teams runs them: whole guests of [TEAMS_STREAMS_PER_GUEST] streams each (one
     * call apiece), up to [MAX_TEAMS_WORKERS] - the official client's own bounds.
     */
    fun teamsWorkers(): Int = workers.coerceIn(TEAMS_STREAMS_PER_GUEST, MAX_TEAMS_WORKERS) /
            TEAMS_STREAMS_PER_GUEST * TEAMS_STREAMS_PER_GUEST

    /** How many call links [vkHashes] has. */
    fun callCount(): Int = vkHashes.split(',').count { it.isNotBlank() }

    /** Valid raw-IP port, if any - see [rawPort]. */
    val rawPortNumber: Int? get() = rawPort.trim().toIntOrNull()?.takeIf { it in 1..65535 }

    /** [peer] with its port replaced by [rawPortNumber] - where "-mode rawtun" connects. */
    fun rawPeer(): String? {
        val port = rawPortNumber ?: return null
        val host = peer.substringBeforeLast(':').ifBlank { return null }
        return "$host:$port"
    }

    fun addressLabel(): String = FreeTurnConfig.maskPeer(peer)

    fun sanitize(): QwdttConfig = copy(
        peer = (peer as Any?)?.toString()?.trim()?.take(500) ?: "",
        vkHashes = (vkHashes as Any?)?.toString()?.trim()?.take(2000) ?: "",
        password = (password as Any?)?.toString()?.trim()?.take(256) ?: "",
        workers = workers.coerceIn(1, MAX_WORKERS),
        obfsMode = if (obfsMode == "video") "video" else "audio",
        goDns = ((goDns as Any?)?.toString()?.trim()
            ?.take(100)).let { if (it.isNullOrBlank()) GoDns.DEFAULT else it },
        rawPort = (rawPort as Any?)?.toString()?.filter(Char::isDigit)?.take(5) ?: "",
        diagKey = (diagKey as Any?)?.toString()?.trim()?.take(512) ?: "",
        deviceId = deviceId?.trim()?.take(128),
        accountPerHash = accountStreamsPerCall(),
        credsUrl = (credsUrl as Any?)?.toString()?.trim()?.take(500) ?: "",
        // A bearer token is printable ASCII - anything else HttpURLConnection refuses as a header.
        credsToken = (credsToken as Any?)?.toString()?.trim()?.take(1000)
            ?.takeIf { token -> token.all { it in '!'..'~' } } ?: "",
        vkToken = (vkToken as Any?)?.toString()?.trim()?.take(4096) ?: ""
    )

    /** What goes to -device-id, given this device's ANDROID_ID - see [deviceId]. */
    fun resolvedDeviceId(androidId: String): String = when {
        deviceId == null -> LEGACY_DEVICE_ID
        deviceId.isBlank() -> androidId.ifBlank { LEGACY_DEVICE_ID }
        else -> deviceId
    }

    // Deliberately only the official scheme's own fields (name/peer/hashes/workers/pass) - `port`
    // is read on import (below) but never re-emitted, and obfs/turnTcp/goDns/noTls aren't part of
    // that link format at all - they only travel between WireTurn profiles via the regular
    // kernelConfig JSON (wireturn:// container / ProfileBundle).
    fun toUri(profileName: String? = null): String {
        val builder = Uri.Builder().scheme("qwdtt").authority("config")
            .appendQueryParameter("peer", peer)
            .appendQueryParameter("hashes", vkHashes)
            .appendQueryParameter("workers", workers.toString())
            .appendQueryParameter("pass", password)
        if (!profileName.isNullOrBlank()) builder.appendQueryParameter("name", profileName)
        if (diagKey.isNotBlank()) builder.appendQueryParameter("dk", diagKey)
        return builder.build().toString()
    }

    companion object {
        private const val DEFAULT_DTLS_PORT = 56000

        // The binary's own cap since 1.4.5 (27 per hash with all six hashes); it clamps -n to it.
        const val MAX_WORKERS = 162

        // Account mode's streams per call link - see accountPerHash.
        const val DEFAULT_ACCOUNT_PER_HASH = 8
        const val MAX_ACCOUNT_PER_HASH = 10

        // VK Teams: a guest and its call for every 9 streams (go_client/group.go), at most 6 of them.
        const val TEAMS_STREAMS_PER_GUEST = 9
        const val MAX_TEAMS_WORKERS = 54

        // What -vk carries in VK Teams, where there's no call link (go_client's teamsLinkPlaceholder).
        const val TEAMS_LINK_PLACEHOLDER = "vkteams"

        // deviceId values - see the field.
        const val THIS_DEVICE = ""
        const val LEGACY_DEVICE_ID = "unknown"

        /**
         * [peerRaw] as "host:port": some generators send a bare host, with the port as a separate
         * field or not at all - mirrors the official client's PeerAddress.ensurePort, where a port
         * already in the peer always wins over [fallbackPort], and the standard DTLS port is the last
         * resort.
         */
        fun peerWithPort(peerRaw: String, fallbackPort: Int? = null): String {
            val peer = peerRaw.trim()
            if (peer.isBlank()) return peer
            val hasExplicitPort =
                peer.substringAfterLast(':', "").let { it.isNotEmpty() && it.all(Char::isDigit) }
            return if (hasExplicitPort) peer
            else "$peer:${fallbackPort?.coerceIn(1, 65535) ?: DEFAULT_DTLS_PORT}"
        }

        // Accepts both "qwdtt://config?..." and the schemeless "qwdtt:config?..." variant some
        // sellers' tools emit (same query-string shape either way).
        fun parse(url: String, current: QwdttConfig = QwdttConfig()): QwdttConfig? {
            val trimmed = url.trim()

            // WDTT Plus's own modern link format (a different WDTT-family fork, unrelated to the
            // qwdtt://config scheme below): wdtt://connect?v=1&host=&dtls=&wg=&local=&password=&hashes=
            // [&name=][&max_workers=]. Must be checked before the legacy positional "wdtt://" scheme
            // right below, which would otherwise misparse this as garbled positional fields.
            // wg_port/local_port are accepted but not used, same reasoning as the legacy scheme.
            if (trimmed.startsWith("wdtt://connect?", ignoreCase = true)) {
                val uri = Uri.parse(trimmed)
                if (uri.getQueryParameter("v") != "1") return null
                val host = uri.getQueryParameter("host")
                val dtlsPort = uri.getQueryParameter("dtls")
                val password = uri.getQueryParameter("password")
                val hashes = uri.getQueryParameter("hashes")
                if (host.isNullOrBlank() || dtlsPort.isNullOrBlank() || password == null || hashes.isNullOrBlank()) return null
                return QwdttConfig(
                    peer = "$host:$dtlsPort",
                    vkHashes = hashes,
                    password = password,
                    workers = uri.getQueryParameter("max_workers")?.toIntOrNull()
                        ?: current.workers,
                    obfsMode = current.obfsMode,
                    turnTcp = current.turnTcp,
                    goDns = current.goDns,
                    noTls = current.noTls,
                    manualCaptcha = current.manualCaptcha,
                    rawPort = current.rawPort,
                    diagKey = current.diagKey,
                    deviceId = current.deviceId ?: THIS_DEVICE,
                    vkAccount = current.vkAccount,
                    accountPerHash = current.accountPerHash,
                    vkByToken = current.vkByToken,
                    vkToken = current.vkToken,
                    vkTeams = current.vkTeams ?: true
                )
            }

            // Legacy scheme from the original (pre-qWDTT) WDTT client - the official client's own
            // importer still recognizes it too. Positional, not query-string:
            // wdtt://<server_ip>:<dtls_port>:<wg_port>:<local_port>:<password>:<vk_hash>
            // wg_port/local_port are parsed there but never actually used (local_port maps to
            // their own per-profile listen-port field, which we don't keep either - see the
            // ClientConfig.listenAddr note on this class above), so both are simply skipped here.
            if (trimmed.startsWith("wdtt://", ignoreCase = true)) {
                val parts = trimmed.substringAfter("://").split(":")
                if (parts.size < 6) return null
                val ip = parts[0]
                val dtlsPort = parts[1]
                if (ip.isBlank() || dtlsPort.isBlank()) return null
                val password = parts[4]
                val hash = parts.drop(5).joinToString(":")
                if (hash.isBlank()) return null
                return QwdttConfig(
                    peer = "$ip:$dtlsPort",
                    vkHashes = hash,
                    password = password,
                    workers = current.workers,
                    obfsMode = current.obfsMode,
                    turnTcp = current.turnTcp,
                    goDns = current.goDns,
                    noTls = current.noTls,
                    manualCaptcha = current.manualCaptcha,
                    rawPort = current.rawPort,
                    diagKey = current.diagKey,
                    deviceId = current.deviceId ?: THIS_DEVICE,
                    vkAccount = current.vkAccount,
                    accountPerHash = current.accountPerHash,
                    vkByToken = current.vkByToken,
                    vkToken = current.vkToken,
                    vkTeams = current.vkTeams ?: true
                )
            }

            if (!trimmed.startsWith(
                    "qwdtt://",
                    ignoreCase = true
                ) && !trimmed.startsWith("qwdtt:config", ignoreCase = true)
            ) return null
            return try {
                val normalized = if (trimmed.startsWith("qwdtt://", ignoreCase = true)) trimmed
                else trimmed.replaceFirst("qwdtt:", "qwdtt://", ignoreCase = true)
                val uri = Uri.parse(normalized)
                // Some third-party generators send peer as host-only, with the port as a separate
                // dtls_port/server_port param (or none at all: ildarmaga/wdtt's panel) - see peerWithPort.
                val peer = peerWithPort(
                    uri.getQueryParameter("peer") ?: current.peer,
                    (uri.getQueryParameter("dtls_port")
                        ?: uri.getQueryParameter("server_port"))?.toIntOrNull()
                )
                // Optional since VK Teams (the official client's 1.5.0 takes links without them):
                // isValid says whether the profile's mode needs them.
                val hashes = uri.getQueryParameter("hashes") ?: current.vkHashes
                if (peer.isBlank()) return null
                QwdttConfig(
                    peer = peer,
                    vkHashes = hashes,
                    password = uri.getQueryParameter("pass") ?: uri.getQueryParameter("password")
                    ?: current.password,
                    workers = uri.getQueryParameter("workers")?.toIntOrNull() ?: current.workers,
                    obfsMode = current.obfsMode,
                    turnTcp = current.turnTcp,
                    goDns = current.goDns,
                    noTls = current.noTls,
                    manualCaptcha = current.manualCaptcha,
                    rawPort = current.rawPort,
                    diagKey = uri.getQueryParameter("dk")?.trim() ?: current.diagKey,
                    // A link is a new profile's config: this device's id, not the legacy "unknown".
                    deviceId = current.deviceId ?: THIS_DEVICE,
                    vkAccount = current.vkAccount,
                    accountPerHash = current.accountPerHash,
                    vkByToken = current.vkByToken,
                    vkToken = current.vkToken,
                    vkTeams = current.vkTeams ?: true
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

package com.wireturn.app.kernel

import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.R
import com.wireturn.app.VkApiJoin
import com.wireturn.app.VkCallJoin
import com.wireturn.app.VkCallJoinResult
import com.wireturn.app.VkTurnCreds
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.kernel.QwdttConfig
import com.wireturn.app.data.kernel.VkMode
import com.wireturn.app.data.vkSignInNeed
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
class QwdttKernelTest {

    private val ctx = object : KernelCommandContext {
        override val filesDir = File("build/tmp")
        override val nativeLibraryDir = "/lib"
    }

    // Anonymous mode, the one the tests switch from - a new profile is in account mode.
    private val base = QwdttConfig(
        peer = "203.0.113.10:56000",
        vkHashes = "abcdefgh123",
        password = "secret",
        workers = 12,
        vkAccount = false
    )

    private fun cfg(c: QwdttConfig) = ClientConfig(kernelConfig = KernelConfig.Qwdtt(c))

    // What the kernel asked VkCallJoin for (the token, null: the session), and what it answers.
    private val joinTokens = mutableListOf<String?>()
    private var joinResult: VkCallJoinResult = VkCallJoinResult.Failed("test")

    private val logCtx = object : KernelLogContext {
        override fun getString(resId: Int, vararg args: Any) =
            if (resId == R.string.error_vk_token_invalid) "token-invalid" else ""
        override fun updateNotification(text: String) {}
        override fun isNetworkAvailable() = true
        override suspend fun getNetworkQuality() = throw UnsupportedOperationException()
        override suspend fun isNetworkMissingAndHandled() = false
        override fun launchCaptchaActivityIfForeground(url: String) {}
        override fun joinVkCall(link: String, token: String?, onResult: (VkCallJoinResult) -> Unit) {
            joinTokens += token
            onResult(joinResult)
        }
    }

    @After
    fun tearDown() = CoreServiceState.setStatus(CoreStatus.Idle)

    private fun feed(run: ClientConfig, state: BinaryOutputState, line: String) = runBlocking {
        QwdttKernel.parseLogLine(line, line.lowercase(), state, logCtx, run)
    }

    @Test
    fun account_runsItsStreamsPerCallLink() {
        val cmd = QwdttKernel.buildCommand(ctx, cfg(base.copy(vkAccount = true, vkHashes = "abcdefgh123, ijklmnop456")))
        assertEquals("account", cmd[cmd.indexOf("-vk-auth") + 1])
        assertEquals("8", cmd[cmd.indexOf("-account-per-hash") + 1])
        assertEquals("16", cmd[cmd.indexOf("-n") + 1])

        assertEquals(10, base.copy(vkAccount = true, accountPerHash = 15).workerCount())
        // A profile saved before the field: the core's own default.
        assertEquals(8, base.copy(vkAccount = true, accountPerHash = 0).accountStreamsPerCall())

        val anonymous = QwdttKernel.buildCommand(ctx, cfg(base))
        assertFalse("-vk-auth" in anonymous)
        assertFalse("-account-per-hash" in anonymous)
        assertEquals("12", anonymous[anonymous.indexOf("-n") + 1])
    }

    // VK Teams: the core's own guests and calls - no call IDs, whole guests of 9 streams, the
    // credentials cache in the app's files.
    @Test
    fun vkTeams_runsItsGuests_withNoCallsOrSignIn() {
        val teams = base.copy(vkTeams = true, vkHashes = "", vkAccount = true)
        val cmd = QwdttKernel.buildCommand(ctx, cfg(teams))
        assertEquals("teams", cmd[cmd.indexOf("-vk-auth") + 1])
        assertEquals(QwdttConfig.TEAMS_LINK_PLACEHOLDER, cmd[cmd.indexOf("-vk") + 1])
        assertEquals(File(ctx.filesDir, "qwdtt_teams_creds.json").absolutePath, cmd[cmd.indexOf("-teams-cache") + 1])
        assertEquals("9", cmd[cmd.indexOf("-n") + 1])
        assertFalse("-account-per-hash" in cmd)

        assertEquals(9, teams.copy(workers = 1).workerCount())
        assertEquals(18, teams.copy(workers = 26).workerCount())
        assertEquals(54, teams.copy(workers = 162).workerCount())

        assertTrue(teams.isValid())
        assertFalse(teams.joinsAsVkAccount())
        assertNull(cfg(teams).vkSignInNeed(signedIn = false))
    }

    // A profile from before VK Teams (no such field) keeps the mode it had; a new one - a link, a
    // link pasted into a profile of before - starts in VK Teams; one switched off stays off.
    @Test
    fun vkTeams_forNewProfiles_notForOldOnes() {
        val old = com.google.gson.Gson().fromJson(
            """{"peer":"203.0.113.10:56000","hashes":"abc","password":"s","vk_account":true}""",
            QwdttConfig::class.java
        )
        assertEquals(VkMode.ACCOUNT, old.vkMode())
        assertEquals("account", QwdttKernel.buildCommand(ctx, cfg(old)).let { it[it.indexOf("-vk-auth") + 1] })

        val link = "qwdtt://config?peer=203.0.113.10:56000&hashes=xyz12345&pass=s"
        assertEquals(VkMode.TEAMS, QwdttConfig.parse(link)!!.vkMode())
        assertEquals(VkMode.TEAMS, QwdttConfig.parse(link, current = old)!!.vkMode())
        val off = base.withVkMode(VkMode.ANONYMOUS)
        assertEquals(VkMode.ANONYMOUS, QwdttConfig.parse(link, current = off)!!.vkMode())
        assertFalse(base.copy(vkTeams = true).toUri().contains("teams"))

        // A subscription refresh keeps the profile's own.
        val merged = QwdttKernel.mergeSubscriptionUpdate(
            KernelConfig.Qwdtt(old), KernelConfig.Qwdtt(base.copy(vkTeams = true))
        ) as KernelConfig.Qwdtt
        assertEquals(VkMode.ACCOUNT, merged.config.vkMode())
    }

    @Test
    fun vkModes_switchBackAndForth() {
        val account = base.withVkMode(VkMode.ACCOUNT)
        assertTrue(account.accountMode())
        val teams = account.withVkMode(VkMode.TEAMS)
        assertTrue(teams.usesVkTeams())
        assertFalse(teams.accountMode())
        // VK Teams kept the account choice for when it's switched off.
        assertTrue(teams.vkAccount)
        assertEquals(VkMode.ANONYMOUS, teams.withVkMode(VkMode.ANONYMOUS).vkMode())
        assertFalse(teams.withVkMode(VkMode.ANONYMOUS).accountMode())
    }

    @Test
    fun turnCredsLine_isWhatTheCoreDecodes() {
        val line = QwdttKernel.turnCredsLine("abcdefgh123", VkTurnCreds("u1", "p1", listOf("turn:1.2.3.4:3478")))
        val parts = line.split("|")
        assertEquals("TURN_CREDS", parts[0])
        assertEquals("abcdefgh123", parts[1])
        val json = JSONObject(String(Base64.getDecoder().decode(parts[2])))
        assertEquals("u1", json.getString("u"))
        assertEquals("p1", json.getString("p"))
        assertEquals("turn:1.2.3.4:3478", json.getJSONArray("urls").getString(0))
    }

    @Test
    fun accountMode_staysLocal() {
        val account = base.copy(vkAccount = true, accountPerHash = 5)
        assertFalse(account.toUri().contains("account"))
        val link = "qwdtt://config?peer=203.0.113.10:56000&hashes=xyz12345&pass=s"
        assertTrue(QwdttConfig.parse(link, current = account)!!.vkAccount)

        val merged = QwdttKernel.mergeSubscriptionUpdate(
            KernelConfig.Qwdtt(account), KernelConfig.Qwdtt(base.copy(vkHashes = "new12345"))
        ) as KernelConfig.Qwdtt
        assertTrue(merged.config.vkAccount)
        assertEquals(5, merged.config.accountPerHash)
        assertEquals("new12345", merged.config.vkHashes)
    }

    @Test
    fun byToken_staysLocal_andNeverInALink() {
        val byToken = base.copy(vkAccount = true, vkByToken = true, vkToken = "tok123")
        assertFalse(byToken.toUri().contains("tok123"))
        val link = "qwdtt://config?peer=203.0.113.10:56000&hashes=xyz12345&pass=s"
        val parsed = QwdttConfig.parse(link, current = byToken)!!
        assertTrue(parsed.vkByToken)
        assertEquals("tok123", parsed.vkToken)

        val merged = QwdttKernel.mergeSubscriptionUpdate(
            KernelConfig.Qwdtt(byToken), KernelConfig.Qwdtt(base.copy(vkHashes = "new12345"))
        ) as KernelConfig.Qwdtt
        assertTrue(merged.config.vkByToken)
        assertEquals("tok123", merged.config.vkToken)
    }

    @Test
    fun byToken_needsATokenOfItsOwnOrTheSettings() {
        val byToken = base.copy(vkAccount = true, vkByToken = true)
        assertEquals(R.string.error_settings_empty, cfg(byToken).getValidationErrorResId())
        assertNull(cfg(byToken).copy(defaultVkToken = "shared").getValidationErrorResId())
        // A pasted OAuth redirect counts by its access_token.
        val pasted = byToken.copy(vkToken = "https://oauth.vk.ru/blank.html#access_token=abc&user_id=1")
        assertEquals("abc", pasted.profileToken())
        assertNull(cfg(pasted).getValidationErrorResId())
        // Not by token, the sign-in is what's used: no token asked for.
        assertNull(cfg(base.copy(vkAccount = true)).getValidationErrorResId())
    }

    @Test
    fun byToken_joinsWithTheToken_andEndsTheRunWhenVkRefusesIt() {
        val ask = "VK_AUTH_REQUIRED|abcdefgh123"
        val account = base.copy(vkAccount = true)
        joinResult = VkCallJoinResult.Joined(VkTurnCreds("u", "p", listOf("turn:a")))

        feed(cfg(account.copy(vkByToken = true, vkToken = "own")).withVkDefaults(), BinaryOutputState(), ask)
        feed(
            cfg(account.copy(vkByToken = true)).copy(defaultVkToken = "shared").withVkDefaults(),
            BinaryOutputState(), ask
        )
        feed(cfg(account).copy(defaultVkToken = "shared").withVkDefaults(), BinaryOutputState(), ask)
        assertEquals(listOf("own", "shared", null), joinTokens)

        CoreServiceState.setStatus(CoreStatus.Connecting)
        joinResult = VkCallJoinResult.TokenRejected
        val run = cfg(account.copy(vkByToken = true, vkToken = "own"))
        val state = BinaryOutputState()
        assertFalse(feed(run, state, ask))
        assertTrue(state.vkTokenRejected)
        assertTrue(feed(run, state, "any line"))
        assertTrue(state.startupFailed)
        assertEquals(CoreStatus.Error("token-invalid"), CoreServiceState.status.value)
    }

    @Test
    fun callHash_takesAnIdOrAJoinAddress() {
        assertEquals("abcDEF_12-x", VkCallJoin.callHash("abcDEF_12-x"))
        assertEquals("abcDEF_12-x", VkCallJoin.callHash("https://vk.com/call/join/abcDEF_12-x?x=1"))
        assertNull(VkCallJoin.callHash("short"))
        assertNull(VkCallJoin.callHash("https://vk.com/call/join/"))
    }

    @Test
    fun turnServer_isReadFromVksJson() {
        val creds = VkCallJoin.parseTurnServer(
            """{"username":"u","credential":"c","urls":["turn:a:3478?transport=udp","  "]}"""
        )!!
        assertEquals(VkTurnCreds("u", "c", listOf("turn:a:3478?transport=udp")), creds)
        assertEquals(listOf("turn:b"), VkCallJoin.parseTurnServer("""{"username":"u","credential":"c","urls":"turn:b"}""")!!.urls)
        assertNull(VkCallJoin.parseTurnServer("""{"username":"u","urls":["turn:a"]}"""))
    }

    @Test
    fun apiJoin_readsOksAnswersSafely() {
        assertEquals("https://calls.okcdn.ru/fb.do", VkApiJoin.okEndpoint("https://calls.okcdn.ru/"))
        assertEquals("https://api.ok.ru/fb.do", VkApiJoin.okEndpoint("https://api.ok.ru"))
        // Anything else VK's answer might point at goes to the default host.
        assertEquals("https://calls.okcdn.ru/fb.do", VkApiJoin.okEndpoint("https://evil.example/"))
        assertEquals("https://calls.okcdn.ru/fb.do", VkApiJoin.okEndpoint("http://calls.okcdn.ru/"))

        val creds = VkApiJoin.parseTurn(JSONObject("""{"username":"u","password":"p","url":"turn:a:3478"}"""))
        assertEquals(VkTurnCreds("u", "p", listOf("turn:a:3478")), creds)
        assertNull(VkApiJoin.parseTurn(JSONObject("""{"username":"u","urls":["turn:a"]}""")))

        val token = "a".repeat(40)
        val error = VkApiJoin.apiError(JSONObject("""{"error_code":102,"error_msg":"bad session_data $token"}"""))!!
        assertEquals("102 bad session_data <…>", error)
        assertEquals("5 User authorization failed", VkApiJoin.apiError(JSONObject("""{"error":{"error_code":5,"error_msg":"User authorization failed"}}""")))
        assertNull(VkApiJoin.apiError(JSONObject("""{"response":{}}""")))
    }

    @Test
    fun signInPages_areVksOwn() {
        assertTrue(VkCallJoin.isSignInPage("https://id.vk.ru/auth?x=1"))
        assertTrue(VkCallJoin.isSignInPage("https://m.vk.ru/login?to=call"))
        assertFalse(VkCallJoin.isSignInPage("https://m.vk.ru/call/join/abc"))
        assertFalse(VkCallJoin.isSignInPage("https://example.com/login"))
    }
}

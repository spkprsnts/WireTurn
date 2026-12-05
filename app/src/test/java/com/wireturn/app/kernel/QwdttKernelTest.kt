package com.wireturn.app.kernel

import com.wireturn.app.VkApiJoin
import com.wireturn.app.VkCallJoin
import com.wireturn.app.VkTurnCreds
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.kernel.QwdttConfig
import org.json.JSONObject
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

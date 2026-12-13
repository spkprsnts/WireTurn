package com.wireturn.app.data.kernel

import com.google.gson.Gson
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnableConfigTest {

    // Made by Turnable itself (pkg/config ClientConfig.ToURL) from two servers - main with a VK
    // Teams and a VK entry, backup with a signaling-only VK entry - and two routes. Its keys are
    // filler of the right size, documentation addresses only.
    private val goLink = javaClass.classLoader!!.getResource("turnable_link.txt")!!.readText().trim()

    private val parsed = TurnableConfig.parse(goLink)!!

    @Test
    fun goLink_decodesToWhatTurnableEncoded() {
        assertEquals("Test config", parsed.name)
        assertEquals("550e8400-e29b-41d4-a716-446655440000", parsed.uuid)
        assertEquals(TurnableConfig.TYPE_RELAY, parsed.type)
        assertEquals(
            listOf(
                TurnableRoute("https", "tcp", 0, "HTTPS Server"),
                TurnableRoute("wg", "udp", 51820, "WireGuard")
            ),
            parsed.routes
        )
        assertEquals("https", parsed.selectedRouteId)

        val (backup, main) = parsed.servers
        assertEquals("backup", backup.id)
        assertEquals("198.51.100.7:443", backup.gateway)
        assertEquals(listOf("sig", "teams"), backup.platforms.map { it.id })
        assertTrue(backup.platforms[0].signalingOnly)

        assertEquals("main", main.id)
        assertEquals("srtp", main.cloak)
        assertEquals(-1, main.retries)
        assertTrue(main.randomizeOrder)
        assertEquals(1184, java.util.Base64.getDecoder().decode(main.pubKey).size)
        // Declaration order, not sorted.
        assertEquals(listOf("vkteams-turn", "vk-turn"), main.platforms.map { it.id })
        val (teams, vk) = main.platforms
        assertEquals("VK Teams", teams.name)
        assertEquals(10, teams.priority)
        assertEquals(12, teams.peers)
        assertEquals(10, vk.peers)
        assertEquals("""{"type":"turn"}""", vk.sections["vk"])
    }

    @Test
    fun link_survivesItsOwnRoundTrip() {
        assertEquals(parsed, TurnableConfig.parse(parsed.toUri()))
    }

    @Test
    fun json_isTurnablesOwnShape() {
        val o = JsonParser.parseString(parsed.toJson(onlyRoute = "wg")).asJsonObject
        assertEquals(setOf("servers", "uuid", "routes", "name"), o.keySet())
        assertEquals(setOf("wg"), o.getAsJsonObject("routes").keySet())
        val main = o.getAsJsonObject("servers").getAsJsonObject("main")
        assertEquals(-1, main.getAsJsonObject("fallback").get("retries").asInt)
        val vk = main.getAsJsonObject("platforms").getAsJsonObject("vk-turn")
        assertEquals("turn", vk.getAsJsonObject("vk").get("type").asString)
        assertEquals(10, vk.getAsJsonObject("turn").get("peers").asInt)
        // And back: Turnable's JSON is an import too.
        assertEquals(parsed, TurnableConfig.parse(parsed.toJson()))
    }

    @Test
    fun anOldLink_isNoConfig() {
        assertNull(
            TurnableConfig.parse(
                "turnable://u:call@vk.com/r1-udp-mpath?type=relay&gateway=203.0.113.1:56000&proto=srtp&peers=5"
            )
        )
    }

    @Test
    fun aProfileFromBefore010_isLegacyAndInvalid() {
        val old = Gson().fromJson(
            """{"user_uuid":"u","platform_id":"vk.com","call_id":"c","gateway":"g","routes":[{"route_id":"r","socket":"udp"}]}""",
            TurnableConfig::class.java
        ).sanitize()
        assertTrue(old.isLegacy)
        assertFalse(old.isValid())
        assertEquals("u", old.uuid)
        assertFalse(parsed.isLegacy)
        assertTrue(parsed.isValid())
    }

    @Test
    fun aKeyOfTheWrongSize_isInvalid() {
        val bad = parsed.servers[0].copy(pubKey = java.util.Base64.getEncoder().encodeToString(ByteArray(32)))
        assertFalse(bad.hasValidKey)
        assertFalse(parsed.copy(servers = listOf(bad) + parsed.servers.drop(1)).isValid())
        assertTrue(parsed.servers.filter { it.pubKey.isNotBlank() }.all { it.hasValidKey })
    }

    @Test
    fun vkAccount_isNeededOnlyWithNothingButVk() {
        assertFalse(parsed.needsVkAccount)
        assertTrue(parsed.mayUseVkAccount)
        assertTrue(parsed.copy(platformChoice = "main/vk-turn").needsVkAccount)
        assertFalse(parsed.copy(platformChoice = "main/vkteams-turn").mayUseVkAccount)

        val noVk = parsed.withoutVk()
        assertFalse(noVk.mayUseVkAccount)
        assertEquals(listOf("backup/teams", "main/vkteams-turn"), noVk.choices.map { it.key })
        // A choice of VK is dropped with it.
        assertEquals("", parsed.copy(platformChoice = "main/vk-turn").withoutVk().platformChoice)
    }

    @Test
    fun localSettings_carryOverToANewLinkWhereTheyStillApply() {
        val mine = parsed.copy(selectedRouteId = "wg", platformChoice = "main/vk-turn")
        assertEquals(mine, parsed.withLocalSettingsOf(mine))
        val renamed = parsed.copy(routes = parsed.routes.filter { it.id != "wg" })
        assertEquals("https", renamed.withLocalSettingsOf(mine).selectedRouteId)
    }

    @Test
    fun peers_editKeepsTheTurnSectionsOtherKeys() {
        val p = TurnablePlatform(id = "x", sections = mapOf("turn" to """{"peers":3,"other":true}"""))
            .withPeers(15)
        assertEquals(15, p.peers)
        assertTrue(JsonParser.parseString(p.sections["turn"]).asJsonObject.get("other").asBoolean)
        val vk = p.withPlatform(TurnableConfig.PLATFORM_VK)
        assertEquals("""{"type":"turn"}""", vk.sections["vk"])
        assertEquals(null, vk.withPlatform(TurnableConfig.PLATFORM_VKTEAMS).sections["vk"])
    }
}

package com.wireturn.app.domain

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingRulesTest {

    @Test
    fun fromLegacy_blockThenDpiThenDirect_blankDpiIsBuiltIn() {
        val r = RoutingSettings.fromLegacy(
            routeDirect = "geosite:category-ru, 10.0.0.0/8",
            routeBlock = "geosite:category-ads",
            dpiRoute = ""
        )
        assertEquals(listOf(RouteAction.BLOCK, RouteAction.DPI, RouteAction.DIRECT), r.rules.map { it.action })
        assertTrue(r.rules[1].usesBuiltInDpiList)
        assertEquals(listOf("geosite:category-ru"), r.rules[2].domains)
        assertEquals(listOf("10.0.0.0/8"), r.rules[2].ips)
        assertEquals(RouteAction.PROXY, r.defaultAction)

        val empty = RoutingSettings.fromLegacy("", "", "")
        assertEquals(listOf(RouteAction.DPI), empty.rules.map { it.action })
    }

    @Test
    fun json_roundTrips_withIdsAndDisabledRules() {
        val r = RoutingSettings(
            listOf(
                RoutingRule(
                    name = "Games",
                    enabled = false,
                    action = RouteAction.DIRECT,
                    domains = listOf("geosite:steam"),
                    ports = "27000-27100",
                    networks = setOf(RouteNetwork.UDP),
                    protocols = setOf(RouteProtocol.QUIC)
                ),
                RoutingRule(action = RouteAction.DPI)
            ),
            RouteAction.DIRECT
        )
        assertEquals(r, RoutingSettings.fromJson(r.toJson()))
    }

    @Test
    fun fromJson_dropsInvalidRules_andDuplicateIds() {
        val json = """{"default":"block","rules":[
            {"id":"a","action":"direct","domain":["ya.ru"]},
            {"id":"a","action":"proxy","ip":"1.1.1.1, 8.8.8.0/24"},
            {"action":"direct"},
            {"action":"teleport","domain":["x"]},
            {"action":"block","port":"70000"}
        ]}"""
        val r = RoutingSettings.fromJson(json)!!
        // An unknown default is the tunnel.
        assertEquals(RouteAction.PROXY, r.defaultAction)
        assertEquals(2, r.rules.size)
        assertEquals("a", r.rules[0].id)
        assertTrue(r.rules[1].id != "a")
        assertEquals(listOf("1.1.1.1", "8.8.8.0/24"), r.rules[1].ips)
        assertNull(RoutingSettings.fromJson("not json"))
        assertNull(RoutingSettings.fromJson(""))
    }

    @Test
    fun vlessClientJson_enabledOnly_dpiOnRequest_singleNetworkOnly() {
        val r = RoutingSettings(
            listOf(
                RoutingRule(action = RouteAction.BLOCK, domains = listOf("ads.example"), enabled = false),
                RoutingRule(action = RouteAction.DPI),
                RoutingRule(
                    name = "n",
                    action = RouteAction.DIRECT,
                    ips = listOf("geoip:ru"),
                    networks = setOf(RouteNetwork.TCP),
                    protocols = setOf(RouteProtocol.TLS, RouteProtocol.HTTP)
                )
            )
        )
        val withDpi = JsonParser.parseString(r.toVlessClientJson(includeDpi = true)).asJsonObject
        assertEquals("proxy", withDpi["default"].asString)
        val rules = withDpi["rules"].asJsonArray
        assertEquals(2, rules.size())
        assertEquals("dpi", rules[0].asJsonObject["action"].asString)
        val direct = rules[1].asJsonObject
        assertFalse(direct.has("id"))
        assertFalse(direct.has("enabled"))
        assertEquals("tcp", direct["network"].asString)
        // In the enum's order, whatever the set's.
        assertEquals("[\"http\",\"tls\"]", direct["protocol"].toString())

        val noDpi = JsonParser.parseString(r.toVlessClientJson(includeDpi = false)).asJsonObject
        assertEquals(1, noDpi["rules"].asJsonArray.size())
    }

    @Test
    fun withDpiRulesOf_putsThemAfterLeadingBlockRules() {
        val dpi = RoutingRule(action = RouteAction.DPI, domains = listOf("discord.com"))
        val source = RoutingSettings(listOf(RoutingRule(action = RouteAction.DIRECT, domains = listOf("x")), dpi))
        val target = RoutingSettings(
            listOf(
                RoutingRule(action = RouteAction.BLOCK, domains = listOf("ads")),
                RoutingRule(action = RouteAction.DPI),
                RoutingRule(action = RouteAction.PROXY, domains = listOf("yt"))
            )
        )
        val out = target.withDpiRulesOf(source)
        assertEquals(listOf(RouteAction.BLOCK, RouteAction.DPI, RouteAction.PROXY), out.rules.map { it.action })
        assertEquals(dpi, out.rules[1])

        // No block rules: first.
        val plain = RoutingSettings(listOf(RoutingRule(action = RouteAction.DIRECT, domains = listOf("y"))))
        assertEquals(dpi, plain.withDpiRulesOf(source).rules.first())
    }

    @Test
    fun withDpiRoute_replacesDpiRulesInPlace_keepingTheFirstId() {
        val first = RoutingRule(action = RouteAction.DPI, name = "Mine", domains = listOf("a.com"))
        val r = RoutingSettings(
            listOf(
                RoutingRule(action = RouteAction.DIRECT, domains = listOf("x")),
                first,
                RoutingRule(action = RouteAction.DPI, domains = listOf("b.com"))
            )
        )
        val out = r.withDpiRoute("youtube.com, 1.2.3.4")
        assertEquals(2, out.rules.size)
        val dpi = out.rules[1]
        assertEquals(first.id, dpi.id)
        assertEquals("Mine", dpi.name)
        assertEquals(listOf("youtube.com"), dpi.domains)
        assertEquals(listOf("1.2.3.4"), dpi.ips)

        // None before: added after the block rules; blank is the built-in list.
        val added = RoutingSettings(listOf(RoutingRule(action = RouteAction.BLOCK, domains = listOf("ads"))))
            .withDpiRoute("")
        assertEquals(listOf(RouteAction.BLOCK, RouteAction.DPI), added.rules.map { it.action })
        assertTrue(added.rules[1].usesBuiltInDpiList)
    }

    @Test
    fun fromProfile_blockProxyDirect() {
        val profile = RoutingProfile.parse(
            """{"Name":"P","DirectSites":["geosite:ru"],"DirectIp":["geoip:ru"],"BlockSites":["geosite:ads"],"ProxySites":["geosite:youtube"]}"""
        )!!
        val r = RoutingSettings.fromProfile(profile)
        assertEquals(listOf(RouteAction.BLOCK, RouteAction.PROXY, RouteAction.DIRECT), r.rules.map { it.action })
        assertEquals(listOf("geoip:ru"), r.rules[2].ips)
        assertEquals(RouteAction.PROXY, r.defaultAction)
    }

    @Test
    fun withoutGeo_dropsGeoEntries_andRulesLeftEmpty_butNotDpi() {
        val r = RoutingSettings(
            listOf(
                RoutingRule(action = RouteAction.DIRECT, domains = listOf("geosite:ru")),
                RoutingRule(action = RouteAction.DIRECT, domains = listOf("geosite:ru", "ya.ru")),
                RoutingRule(action = RouteAction.DPI, domains = listOf("geosite:youtube")),
                RoutingRule(action = RouteAction.BLOCK, ips = listOf("geoip:ru"), ports = "443")
            )
        )
        assertTrue(GeoRules.needsGeo(r))
        val (kept, skipped) = GeoRules.withoutGeo(r)
        assertEquals(4, skipped)
        assertEquals(3, kept.rules.size)
        assertEquals(listOf("ya.ru"), kept.rules[0].domains)
        assertTrue(kept.rules[1].usesBuiltInDpiList)
        assertEquals("443", kept.rules[2].ports)
        assertFalse(GeoRules.needsGeo(kept))
        // A disabled rule's categories aren't needed.
        assertFalse(GeoRules.needsGeo(RoutingSettings(listOf(r.rules[0].copy(enabled = false)))))
    }

    @Test
    fun entries_parseSplitAndValidate() {
        assertEquals(
            listOf("ya.ru", "geoip:ru", "10.0.0.0/8", "::1"),
            RoutingEntries.parse("ya.ru,\ngeoip:ru  10.0.0.0/8\n\n::1, ya.ru")
        )
        val (domains, ips) = RoutingEntries.split(listOf("ya.ru", "geoip:ru", "10.0.0.0/8", "2001:db8::/32"))
        assertEquals(listOf("ya.ru"), domains)
        assertEquals(listOf("geoip:ru", "10.0.0.0/8", "2001:db8::/32"), ips)

        assertTrue(RoutingEntries.isIpOrCidr("192.168.0.1"))
        assertTrue(RoutingEntries.isIpOrCidr("fd00::/8"))
        assertFalse(RoutingEntries.isIpOrCidr("10.0.0.300"))
        assertFalse(RoutingEntries.isIpOrCidr("1.2.3.4/33"))
        assertFalse(RoutingEntries.isIpOrCidr("example.com"))

        assertTrue(RoutingEntries.isMalformed("10.0.0.300"))
        assertTrue(RoutingEntries.isMalformed("1.2.3.4/40"))
        assertTrue(RoutingEntries.isMalformed("geosite:"))
        assertFalse(RoutingEntries.isMalformed("geosite:ru"))
        assertFalse(RoutingEntries.isMalformed("domain:example.com"))
        assertFalse(RoutingEntries.isMalformed("regexp:^a/b$"))
        assertFalse(RoutingEntries.isMalformed("example.com"))
        assertFalse(RoutingEntries.isMalformed("2001:db8::1"))
    }

    @Test
    fun ports_xraySyntax() {
        assertTrue(RoutingEntries.isValidPorts("443"))
        assertTrue(RoutingEntries.isValidPorts("80, 443,1000-2000"))
        assertFalse(RoutingEntries.isValidPorts("0"))
        assertFalse(RoutingEntries.isValidPorts("65536"))
        assertFalse(RoutingEntries.isValidPorts("2000-1000"))
        assertFalse(RoutingEntries.isValidPorts("80,,443"))
        assertFalse(RoutingEntries.isValidPorts("1-2-3"))
        assertFalse(RoutingEntries.isValidPorts("https"))
    }

    @Test
    fun pickedPreset_isStoredButNotPassedOn() {
        val r = RoutingSettings(listOf(RoutingRule(action = RouteAction.DIRECT, domains = listOf("example.org"))), preset = "saved:x")
        assertEquals("saved:x", RoutingSettings.fromJson(r.toJson())?.preset)
        assertFalse(JsonParser.parseString(r.toVlessClientJson(includeDpi = true)).asJsonObject.has("preset"))
    }

    @Test
    fun rulesMadeOnEveryRead_areEqualEachTime() {
        // Made anew on every read of the settings: new ids each time restarted Xray.
        assertEquals(
            RoutingSettings.fromLegacy("geosite:ru", "geosite:category-ads-all", ""),
            RoutingSettings.fromLegacy("geosite:ru", "geosite:category-ads-all", "")
        )
        assertEquals(RoutingSettings().withDpiRoute("example.org"), RoutingSettings().withDpiRoute("example.org"))
    }
}

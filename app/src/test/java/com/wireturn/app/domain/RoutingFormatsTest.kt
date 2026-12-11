package com.wireturn.app.domain

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingFormatsTest {

    private val custom = GeoResourceSet.custom("Mine", "https://example.org/geoip.dat", "https://example.org/geosite.dat")

    private val routing = RoutingSettings(
        listOf(
            RoutingRule(name = "Ads", action = RouteAction.BLOCK, domains = listOf("geosite:category-ads")),
            RoutingRule(action = RouteAction.DPI),
            RoutingRule(name = "Games", action = RouteAction.DIRECT, domains = listOf("geosite:steam"), ports = "27000-27100",
                networks = setOf(RouteNetwork.UDP), protocols = setOf(RouteProtocol.QUIC)),
            RoutingRule(name = "Off", enabled = false, action = RouteAction.PROXY, domains = listOf("example.com")),
            RoutingRule(name = "Local", action = RouteAction.DIRECT, domains = listOf("geosite:private"), ips = listOf("geoip:private")),
            RoutingRule(name = "YT", action = RouteAction.PROXY, domains = listOf("youtube.com"))
        ),
        RouteAction.DIRECT
    )

    private fun RoutingSettings.withoutIds() = copy(rules = rules.map { it.copy(id = "") })
    private fun RoutingSettings.withoutDpi() = copy(rules = rules.filter { it.action != RouteAction.DPI })

    @Test
    fun wireTurn_roundTripsEverything_butByeDpiRules() {
        val export = RoutingFormats.export(RoutingFormat.WIRETURN, "Mine", routing, custom)
        assertEquals(setOf(RoutingExportLoss.DPI_RULES), export.losses)
        val imported = RoutingFormats.parse(export.text)!!
        assertEquals(RoutingFormat.WIRETURN, imported.format)
        assertEquals("Mine", imported.name)
        assertEquals(routing.withoutDpi().withoutIds(), imported.routing.withoutIds())
        assertEquals(custom.geoipUrl, imported.geoipUrl)
        assertEquals(custom.geositeUrl, imported.geositeUrl)
        // The file and base64 of it read the same.
        assertEquals(imported.routing.withoutIds(), RoutingFormats.parse(export.fileText)!!.routing.withoutIds())
        val b64 = java.util.Base64.getEncoder().encodeToString(export.text.toByteArray())
        assertEquals(RoutingFormat.WIRETURN, RoutingFormats.parse(b64)!!.format)
    }

    @Test
    fun happ_threeLists_saysWhatItLeavesOut() {
        val export = RoutingFormats.export(RoutingFormat.HAPP, "Mine", routing, custom)
        assertEquals(
            setOf(
                RoutingExportLoss.DPI_RULES, RoutingExportLoss.CONDITIONS, RoutingExportLoss.DISABLED,
                RoutingExportLoss.ORDER
            ),
            export.losses
        )
        assertTrue(export.text.startsWith("happ://routing/onadd/"))
        val imported = RoutingFormats.parse(export.text)!!
        assertEquals(RoutingFormat.HAPP, imported.format)
        assertEquals("Mine", imported.name)
        assertEquals(RouteAction.DIRECT, imported.routing.defaultAction)
        assertEquals(listOf(RouteAction.BLOCK, RouteAction.PROXY, RouteAction.DIRECT), imported.routing.rules.map { it.action })
        assertEquals(listOf("youtube.com"), imported.routing.rules[1].domains)
        assertEquals(listOf("geosite:private"), imported.routing.rules[2].domains)
        assertEquals(listOf("geoip:private"), imported.routing.rules[2].ips)
        assertEquals(custom.geositeUrl, imported.geositeUrl)

        // In Happ's own order nothing about it is lost.
        val plain = RoutingSettings(listOf(routing.rules[0], routing.rules[5], routing.rules[4]))
        assertEquals(emptySet<RoutingExportLoss>(), RoutingFormats.export(RoutingFormat.HAPP, "", plain, null).losses)
    }

    @Test
    fun v2rayNg_keepsConditions_defaultAsCatchAll_noGeoLinks() {
        val export = RoutingFormats.export(RoutingFormat.V2RAYNG, "Mine", routing, custom)
        assertEquals(setOf(RoutingExportLoss.DPI_RULES, RoutingExportLoss.GEO), export.losses)
        val items = JsonParser.parseString(export.text).asJsonArray
        val last = items.last().asJsonObject
        assertEquals("direct", last["outboundTag"].asString)
        assertEquals("0-65535", last["port"].asString)
        assertEquals("udp", items[1].asJsonObject["network"].asString)

        val imported = RoutingFormats.parse(export.text)!!
        assertEquals(RoutingFormat.V2RAYNG, imported.format)
        assertEquals(routing.withoutDpi().withoutIds(), imported.routing.withoutIds())
        assertNull(imported.geoipUrl)
    }

    @Test
    fun v2rayNg_unknownOutbounds_andForeignJson() {
        val json = """[
            {"remarks":"a","outboundTag":"proxy","domain":["geosite:google"],"enabled":true},
            {"remarks":"b","outboundTag":"my-balancer","domain":["x.com"]},
            {"outboundTag":"block","port":"0-65535"}
        ]"""
        val imported = RoutingFormats.parse(json)!!
        assertEquals(listOf("outboundTag: my-balancer"), imported.unsupported)
        // A last catch-all block is a rule, not the default.
        assertEquals(RouteAction.PROXY, imported.routing.defaultAction)
        assertEquals(listOf(RouteAction.PROXY, RouteAction.BLOCK), imported.routing.rules.map { it.action })

        assertNull(RoutingFormats.parse("""[{"name":"x"}]"""))
        assertNull(RoutingFormats.parse("""{"something":"else"}"""))
        assertNull(RoutingFormats.parse("hello"))
    }

    @Test
    fun savedPresets_roundTrip_keepingTheCustomSourceId() {
        val list = listOf(
            SavedRoutingPreset(name = "A", routing = routing.withoutDpi(), geo = custom),
            SavedRoutingPreset(name = "B", routing = RoutingSettings(), geo = GeoResourceSet.ROSCOMVPN),
            SavedRoutingPreset(name = "C", routing = RoutingSettings())
        )
        val back = SavedRoutingPreset.listFromJson(SavedRoutingPreset.listToJson(list))
        assertEquals(list, back)
        assertEquals(emptyList<SavedRoutingPreset>(), SavedRoutingPreset.listFromJson("not json"))
    }

    @Test
    fun geoSources_matchedByFiles() {
        val (known, isNew) = GeoRules.sourceFor(
            GeoResourceSet.ROSCOMVPN.geoipUrl + "/", GeoResourceSet.ROSCOMVPN.geositeUrl.uppercase(), "x", emptyList()
        )
        assertEquals(GeoResourceSet.ROSCOMVPN, known)
        assertEquals(false, isNew)
        val (made, made1) = GeoRules.sourceFor(custom.geoipUrl, custom.geositeUrl, "Mine", emptyList())
        assertTrue(made1)
        assertTrue(GeoRules.sameFiles(made, custom))
        assertEquals(made to false, GeoRules.sourceFor(custom.geoipUrl, custom.geositeUrl, "", listOf(made)))
    }
}

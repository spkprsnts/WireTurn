package com.wireturn.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoRulesTest {

    private fun profile(json: String) = RoutingProfile.parse(json)!!

    @Test
    fun withoutGeo_keepsDomainsAndCidrs_countsWhatItDrops() {
        val (kept, skipped) = GeoRules.withoutGeo("geosite:ru, ya.ru,GEOIP:ru, 10.0.0.0/8 ,domain:vk.com")
        assertEquals("ya.ru,10.0.0.0/8,domain:vk.com", kept)
        assertEquals(2, skipped)
        assertEquals("" to 0, GeoRules.withoutGeo(""))
        assertTrue(GeoRules.needsGeo("ya.ru, geoip:private"))
        assertFalse(GeoRules.needsGeo("ya.ru,1.1.1.1"))
    }

    @Test
    fun neededFor_noGeoEntries_needsNothing() {
        val routing = profile("""{"DirectSites":["ya.ru"],"DirectIp":["10.0.0.0/8"]}""")
        assertNull(GeoRules.neededFor(routing, emptyList(), userHasSet = false, forUser = false) { false })
        assertNull(GeoRules.neededFor(null, emptyList(), userHasSet = false, forUser = false) { false })
    }

    @Test
    fun neededFor_namesNoSource_defaultOnlyWhenNothingIsInstalled() {
        val routing = profile("""{"DirectSites":["geosite:ru"]}""")
        assertEquals(
            GeoRules.Need(GeoResourceSet.RUNETFREEDOM, isNew = false, asUsersSet = true),
            GeoRules.neededFor(routing, emptyList(), userHasSet = false, forUser = false) { false }
        )
        assertNull(GeoRules.neededFor(routing, emptyList(), userHasSet = true, forUser = false) { false })
    }

    @Test
    fun neededFor_namedSource_unlessItIsReady() {
        val v2fly = GeoResourceSet.V2FLY
        val routing = profile(
            """{"DirectSites":["geosite:ru"],"Geoipurl":"${v2fly.geoipUrl}","Geositeurl":"${v2fly.geositeUrl}/"}"""
        )
        // A subscription's: only cached while the user has a set of their own.
        assertEquals(
            GeoRules.Need(v2fly, isNew = false, asUsersSet = false),
            GeoRules.neededFor(routing, emptyList(), userHasSet = true, forUser = false) { false }
        )
        // With none, it becomes theirs; a settings link's always does.
        assertEquals(true, GeoRules.neededFor(routing, emptyList(), userHasSet = false, forUser = false) { false }?.asUsersSet)
        assertEquals(true, GeoRules.neededFor(routing, emptyList(), userHasSet = true, forUser = true) { false }?.asUsersSet)
        assertNull(GeoRules.neededFor(routing, emptyList(), userHasSet = true, forUser = false) { it.id == v2fly.id })
        assertEquals(v2fly, GeoRules.namedSource(routing, emptyList()))
    }

    @Test
    fun cacheKey_sameFilesUnderAnyName() {
        val v2fly = GeoResourceSet.V2FLY
        val renamed = GeoResourceSet.custom("Mine", v2fly.geoipUrl.uppercase() + "/", " " + v2fly.geositeUrl)
        assertEquals(GeoAssetsManager.keyOf(v2fly), GeoAssetsManager.keyOf(renamed))
        assertTrue(GeoAssetsManager.keyOf(v2fly) != GeoAssetsManager.keyOf(GeoResourceSet.RUNETFREEDOM))
    }

    @Test
    fun neededFor_unknownSource_isNewUntilAdded() {
        val routing = profile(
            """{"Name":"P","BlockSites":["geosite:ads"],"Geoipurl":"https://x/geoip.dat","Geositeurl":"https://x/geosite.dat"}"""
        )
        val need = GeoRules.neededFor(routing, emptyList(), userHasSet = false, forUser = true) { false }!!
        assertTrue(need.isNew)
        assertTrue(need.source.isCustom)
        // Once in the list and installed, it's the same source - nothing more to download.
        assertNull(GeoRules.neededFor(routing, listOf(need.source), userHasSet = true, forUser = true) { it.id == need.source.id })
    }
}

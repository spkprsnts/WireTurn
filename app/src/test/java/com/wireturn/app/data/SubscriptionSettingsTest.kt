package com.wireturn.app.data

import com.wireturn.app.domain.RoutingSettings
import com.wireturn.app.domain.RoutingRule
import com.wireturn.app.domain.RouteAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionSettingsTest {

    @Test
    fun flags_followHappsRule_blankLeavesItToTheUser() {
        val s = SubscriptionSettings.from(
            mapOf("vpn-enable" to "1", "fragmentation-enable" to "TRUE", "dpi-bypass-enable" to "0",
                "watchdog-eternal" to "no", "routing-enable" to " ")
        )
        assertEquals(true, s.vpnEnabled)
        assertEquals(true, s.fragment)
        assertEquals(false, s.dpiBypass)
        assertEquals(false, s.watchdogEternal)
        assertNull(s.routingEnabled)
    }

    @Test
    fun perApp_modeAndList_mapOntoTheVpnFilter() {
        val user = VpnSettings(filteringEnabled = false, bypassMode = true, excludedApps = setOf("user.app"))

        val only = SubscriptionSettings.from(
            mapOf("per-app-proxy-mode" to "on", "per-app-proxy-list" to "org.telegram.messenger, com.whatsapp bad..name")
        ).applyTo(user)
        assertTrue(only.filteringEnabled)
        assertFalse(only.bypassMode)
        assertEquals(setOf("org.telegram.messenger", "com.whatsapp"), only.excludedApps)

        val off = SubscriptionSettings.from(mapOf("per-app-proxy-mode" to "off"))
            .applyTo(user.copy(filteringEnabled = true))
        assertFalse(off.filteringEnabled)
        // No list sent: the user's stays.
        assertEquals(setOf("user.app"), off.excludedApps)
    }

    @Test
    fun perApp_incysKeys() {
        val user = VpnSettings(filteringEnabled = false, bypassMode = true)

        // INCY's "proxy" is Happ's "on": only the listed apps through the tunnel.
        val proxy = SubscriptionSettings.from(
            mapOf("per-app-proxy-enable" to "1", "per-app-proxy-mode" to "proxy", "per-app-proxy-list" to "com.vk")
        ).applyTo(user)
        assertTrue(proxy.filteringEnabled)
        assertFalse(proxy.bypassMode)
        assertEquals(setOf("com.vk"), proxy.excludedApps)

        // Turned off: a mode sent with it doesn't turn it back on.
        val off = SubscriptionSettings.from(
            mapOf("per-app-proxy-enable" to "0", "per-app-proxy-mode" to "bypass")
        ).applyTo(user.copy(filteringEnabled = true))
        assertFalse(off.filteringEnabled)

        // On alone: the user's kind of list stays.
        val on = SubscriptionSettings.from(mapOf("per-app-proxy-enable" to "1")).applyTo(user)
        assertTrue(on.filteringEnabled)
        assertTrue(on.bypassMode)
    }

    @Test
    fun perApp_happsInvertedList_turnsTheModeAround() {
        val inverted = SubscriptionSettings.from(
            mapOf("per-app-proxy-mode" to "on", "per-app-proxy-list-invert" to "com.bank.app")
        )
        assertEquals(SubscriptionSettings.PerAppMode.BYPASS, inverted.perAppMode)
        assertEquals(setOf("com.bank.app"), inverted.perAppList)
        assertEquals(
            SubscriptionSettings.PerAppMode.ON,
            SubscriptionSettings.from(
                mapOf("per-app-proxy-mode" to "bypass", "per-app-proxy-list-invert" to "com.vk")
            ).perAppMode
        )
        assertEquals(
            setOf("org.telegram.messenger"),
            SubscriptionSettings.from(mapOf("per-app-proxy-list-set" to "org.telegram.messenger")).perAppList
        )
    }

    @Test
    fun fragmentParts_validOnesOverTheUsers() {
        val s = SubscriptionSettings.from(
            mapOf(
                "fragmentation-packets" to "1-3",
                "fragmentation-length" to "50-100",
                "fragmentation-interval" to "bad"
            )
        )
        assertEquals(listOf(SubscriptionSettings.Key.FRAGMENT), s.keys)
        val applied = s.applyTo(XraySettings(fragmentDelay = "5-7"))
        assertEquals("1-3,50-100,5-7", applied.fragmentArg)
    }

    @Test
    fun routing_profileSetsRulesAndDns_routingOffClearsThem_dpiRulesStay() {
        val profile = """{"Name":"P","DirectSites":["geosite:ru"],"BlockSites":["geosite:ads"],"RemoteDNSIP":"9.9.9.9"}"""
        val user = XraySettings(dns = "1.1.1.1")
        val dpi = RoutingRule(action = RouteAction.DPI, domains = listOf("youtube.com"))
        val userRouting = RoutingSettings(
            listOf(RoutingRule(action = RouteAction.DIRECT, domains = listOf("mine.example")), dpi)
        )

        val withProfile = SubscriptionSettings.from(mapOf("routing" to profile))
        assertEquals("9.9.9.9", withProfile.applyTo(user).dns)
        val routed = withProfile.applyTo(userRouting)
        assertEquals(
            listOf(RouteAction.BLOCK, RouteAction.DPI, RouteAction.DIRECT),
            routed.rules.map { it.action }
        )
        assertEquals(listOf("geosite:ads"), routed.rules[0].domains)
        assertEquals(dpi, routed.rules[1])
        assertEquals(listOf("geosite:ru"), routed.rules[2].domains)

        val off = SubscriptionSettings.from(mapOf("routing" to profile, "routing-enable" to "0"))
        assertEquals("1.1.1.1", off.applyTo(user).dns)
        assertEquals(listOf(dpi), off.applyTo(userRouting).rules)
    }

    @Test
    fun secondQueue_lanIpv6NetworkAndWatchdogInterval() {
        val s = SubscriptionSettings.from(
            mapOf(
                "exclude-local-networks-enable" to "0", "ipv6-enable" to "1",
                "watchdog-max-interval" to "60", "wait-for-network" to "0",
                "reload-on-network-change" to "false"
            )
        )
        val vpn = s.applyTo(VpnSettings(bypassLan = true, ipv6 = false))
        assertFalse(vpn.bypassLan)
        assertTrue(vpn.ipv6)
        assertEquals(60, s.applyTo(WatchdogSettings(maxIntervalMinutes = 15)).maxIntervalMinutes)
        assertFalse(s.applyWaitForNetwork(true))
        assertFalse(s.applyTo(XraySettings(reloadOnNetworkChange = true)).reloadOnNetworkChange)
        assertEquals(
            listOf(
                SubscriptionSettings.Key.WATCHDOG, SubscriptionSettings.Key.LAN, SubscriptionSettings.Key.IPV6,
                SubscriptionSettings.Key.WAIT_FOR_NETWORK, SubscriptionSettings.Key.RELOAD_ON_NETWORK_CHANGE
            ),
            s.keys
        )
    }

    @Test
    fun watchdogInterval_outOfTheScreensRange_isIgnored() {
        assertNull(SubscriptionSettings.from(mapOf("watchdog-max-interval" to "0")).watchdogMaxInterval)
        assertNull(SubscriptionSettings.from(mapOf("watchdog-max-interval" to "100000")).watchdogMaxInterval)
        assertNull(SubscriptionSettings.from(mapOf("watchdog-max-interval" to "soon")).watchdogMaxInterval)
    }

    @Test
    fun subscriptionKeys_areReadButSetNoAppSetting() {
        val raw = SubscriptionSettings.rawFromJson(
            com.google.gson.JsonParser.parseString("""{"new-url": "https://n", "fallback-url": "https://f"}""")
        )
        assertEquals(mapOf("new-url" to "https://n", "fallback-url" to "https://f"), raw)
        assertTrue(SubscriptionSettings.from(raw).isEmpty)
    }

    @Test
    fun nothingSent_changesNothing() {
        val s = SubscriptionSettings.from(mapOf("unknown" to "1"))
        assertTrue(s.isEmpty)
        val vpn = VpnSettings()
        assertEquals(vpn, s.applyTo(vpn))
        val watchdog = WatchdogSettings(eternal = true)
        assertEquals(watchdog, s.applyTo(watchdog))
    }

    @Test
    fun inEffect_onlyWhenAllowed() {
        val sub = Subscription(id = "s", name = "S", url = "https://x", managedSettings = mapOf("watchdog-eternal" to "1"))
        assertNull(sub.settingsInEffect)
        assertEquals(true, sub.copy(settingsAllowed = true).settingsInEffect?.watchdogEternal)
        assertEquals(listOf(SubscriptionSettings.Key.WATCHDOG), sub.settings.keys)
    }
}

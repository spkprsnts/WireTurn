package com.wireturn.app.domain

/**
 * The geosite:/geoip: entries of the comma-separated route lists (XraySettings.routeDirect,
 * routeBlock, dpiBypassRoute): Xray reads them from the downloaded geo files and won't start
 * without them - see GeoAssetsManager.
 */
object GeoRules {

    fun isGeo(entry: String): Boolean = entry.trim().let {
        it.startsWith("geosite:", ignoreCase = true) || it.startsWith("geoip:", ignoreCase = true)
    }

    fun needsGeo(routes: String): Boolean = routes.split(',').any(::isGeo)

    /** [routes] without its geo entries, and how many there were. */
    fun withoutGeo(routes: String): Pair<String, Int> {
        val entries = routes.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val kept = entries.filterNot(::isGeo)
        return kept.joinToString(",") to entries.size - kept.size
    }

    /**
     * The geo source a routing profile names (its Geoipurl/Geositeurl): a known one - built-in or
     * already in [custom] - or a new custom source (true), to be added to the list. Null when it
     * names none.
     */
    fun sourceFor(
        profile: RoutingProfile,
        custom: List<GeoResourceSet>
    ): Pair<GeoResourceSet, Boolean>? {
        val geoip = profile.geoipUrl ?: return null
        val geosite = profile.geositeUrl ?: return null
        fun same(a: String, b: String) =
            a.trim().trimEnd('/').equals(b.trim().trimEnd('/'), ignoreCase = true)
        (GeoResourceSet.BUILT_IN + custom)
            .find { same(it.geoipUrl, geoip) && same(it.geositeUrl, geosite) }
            ?.let { return it to false }
        return GeoResourceSet.custom(profile.name.orEmpty(), geoip, geosite) to true
    }

    /**
     * What a subscription's routing profile needs downloaded for its geo entries to run, or null:
     * the source it names, unless that's the installed one ([installedId], null with no files);
     * one that names none takes whatever is installed, or the default source when nothing is.
     */
    fun neededFor(
        routing: RoutingProfile?,
        installedId: String?,
        custom: List<GeoResourceSet>
    ): Pair<GeoResourceSet, Boolean>? {
        if (routing == null) return null
        if (!needsGeo(routing.routeDirect) && !needsGeo(routing.routeBlock)) return null
        val named = sourceFor(routing, custom)
        if (named != null) return named.takeIf { it.first.id != installedId }
        return if (installedId == null) GeoResourceSet.RUNETFREEDOM to false else null
    }
}

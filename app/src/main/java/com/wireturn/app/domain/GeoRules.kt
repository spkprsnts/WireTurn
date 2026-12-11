package com.wireturn.app.domain

/**
 * The geosite:/geoip: entries of the routing rules (RoutingSettings) and of routing profiles' lists:
 * Xray reads them from the downloaded geo files and won't start without them - see GeoAssetsManager.
 */
object GeoRules {

    fun isGeo(entry: String): Boolean = entry.trim().let {
        it.startsWith("geosite:", ignoreCase = true) || it.startsWith("geoip:", ignoreCase = true)
    }

    fun needsGeo(routes: String): Boolean = routes.split(',').any(::isGeo)

    /** Whether an enabled rule names a geo category. */
    fun needsGeo(routing: RoutingSettings): Boolean =
        routing.rules.any { r -> r.enabled && r.entries.any(::isGeo) }

    /**
     * [routing] without its geo entries, and how many there were. A rule left with no condition
     * goes too - it would match everything - except a ByeDPI one, which falls back to the
     * built-in list as a blank one does.
     */
    fun withoutGeo(routing: RoutingSettings): Pair<RoutingSettings, Int> {
        var skipped = 0
        val rules = routing.rules.mapNotNull { rule ->
            val domains = rule.domains.filterNot(::isGeo)
            val ips = rule.ips.filterNot(::isGeo)
            val dropped = rule.domains.size - domains.size + rule.ips.size - ips.size
            if (dropped == 0) return@mapNotNull rule
            skipped += dropped
            rule.copy(domains = domains, ips = ips)
                .takeIf { it.hasConditions || it.action == RouteAction.DPI }
        }
        return routing.copy(rules = rules) to skipped
    }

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
    ): Pair<GeoResourceSet, Boolean>? =
        sourceFor(profile.geoipUrl ?: return null, profile.geositeUrl ?: return null, profile.name.orEmpty(), custom)

    /** The source with these files: a known one, or a new custom source named [name] (true). */
    fun sourceFor(
        geoipUrl: String,
        geositeUrl: String,
        name: String,
        custom: List<GeoResourceSet>
    ): Pair<GeoResourceSet, Boolean> {
        (GeoResourceSet.BUILT_IN + custom)
            .find { sameUrl(it.geoipUrl, geoipUrl) && sameUrl(it.geositeUrl, geositeUrl) }
            ?.let { return it to false }
        return GeoResourceSet.custom(name, geoipUrl, geositeUrl) to true
    }

    /** Whether [a] and [b] are the same files - a custom source's id is new each time it's made. */
    fun sameFiles(a: GeoResourceSet?, b: GeoResourceSet?): Boolean =
        a != null && b != null && sameUrl(a.geoipUrl, b.geoipUrl) && sameUrl(a.geositeUrl, b.geositeUrl)

    private fun sameUrl(a: String, b: String) =
        a.trim().trimEnd('/').equals(b.trim().trimEnd('/'), ignoreCase = true)

    /** The source [routing] names, when its geo entries need one - null otherwise. */
    fun namedSource(routing: RoutingProfile?, custom: List<GeoResourceSet>): GeoResourceSet? {
        if (routing == null || !needsGeo(routing)) return null
        return sourceFor(routing, custom)?.first
    }

    private fun needsGeo(routing: RoutingProfile) =
        needsGeo(routing.routeDirect) || needsGeo(routing.routeBlock) || needsGeo(routing.routeProxy)

    /**
     * A download a routing profile's geo entries need: [source], [isNew] to the custom list,
     * and whether it becomes the user's set ([asUsersSet]) or is only cached for it.
     */
    data class Need(val source: GeoResourceSet, val isNew: Boolean, val asUsersSet: Boolean)

    /**
     * What [routing] needs downloaded for its geo entries to run, or null: the source it names
     * unless [ready] says it's there; one that names none takes the user's set, or the default
     * source when they have none ([userHasSet]). [forUser]: routing written into the user's own
     * settings (a settings link) - its source becomes their set; a subscription's only gets
     * cached, unless the user has no set at all.
     */
    fun neededFor(
        routing: RoutingProfile?,
        custom: List<GeoResourceSet>,
        userHasSet: Boolean,
        forUser: Boolean,
        ready: (GeoResourceSet) -> Boolean
    ): Need? {
        if (routing == null || !needsGeo(routing)) return null
        val named = sourceFor(routing, custom)
        if (named != null) {
            return if (ready(named.first)) null
            else Need(named.first, named.second, asUsersSet = forUser || !userHasSet)
        }
        return if (userHasSet) null else Need(GeoResourceSet.RUNETFREEDOM, isNew = false, asUsersSet = true)
    }
}

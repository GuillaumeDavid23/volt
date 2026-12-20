package fr.hexoria.volt.ev

/**
 * Keeps one [RouteCorridor] per built route. The profile is a JNI copy of the whole route, too costly to fetch on
 * every location update, and stale as soon as the route changes: [generation] counts route builds (reroutes and
 * added stops included), and a remaining distance longer than the cached route also forces a new copy.
 */
class RouteProfileCache {
    private var corridor: RouteCorridor? = null
    private var generation = -1

    @Synchronized
    fun corridor(generation: Int, remainingKm: Double, fetch: () -> RouteCorridor?): RouteCorridor? {
        val cached = corridor
        val outdated = cached == null || generation != this.generation || remainingKm > cached.lengthKm + SLACK_KM
        if (outdated) {
            corridor = fetch()
            this.generation = generation
        }
        return corridor
    }

    /** Length of the cached route when it is of [generation], else null. */
    @Synchronized
    fun lengthKm(generation: Int): Double? = corridor?.takeIf { generation == this.generation }?.lengthKm

    /** The route cached last, whatever its generation (the last route followed, for reports). */
    @Synchronized
    fun last(): RouteCorridor? = corridor

    @Synchronized
    fun clear() {
        corridor = null
        generation = -1
    }

    private companion object {
        const val SLACK_KM = 1.0
    }
}

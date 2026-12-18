package fr.hexoria.volt.ev.traffic

/** One directed edge of a computed route, with the routing engine's own estimates. */
data class RouteEdge(val key: EdgeKey, val lengthM: Double, val freeFlowKmh: Double, val passageMs: Long)

/**
 * What the driver may be told about traffic along a whole route.
 *
 * Keeps "no traffic" and "no data" apart: [freeFlowM] is road measured as flowing, [unknownM] is road
 * nobody reported on (including stale data). A route with 90 % unknown road must never be presented as
 * "trafic fluide" (see [isMostlyUnknown]).
 */
data class RouteTrafficSummary(
    val totalM: Double,
    val freeFlowM: Double,
    val slowM: Double,
    val congestedM: Double,
    val closedM: Double,
    val unknownM: Double,
    val confirmedClosures: Int,
    val unconfirmedClosures: Int,
    val conflictingEdges: Int,
    /** Edges with a fresh observation (anything but NO_DATA or STALE). */
    val observedEdges: Int,
    val oldestDataAgeMs: Long?,
) {
    /** Share of the route length for which a fresh observation exists, from 0 to 1. */
    val coverage: Double get() = if (totalM <= 0.0) 0.0 else (totalM - unknownM) / totalM

    val isMostlyUnknown: Boolean get() = coverage < MIN_COVERAGE_FOR_VERDICT

    companion object {
        /** Below this coverage the UI says "trafic inconnu sur l'essentiel du trajet", whatever the rest says. */
        const val MIN_COVERAGE_FOR_VERDICT = 0.5

        fun of(overlay: TrafficOverlay, route: List<RouteEdge>, nowMs: Long): RouteTrafficSummary {
            val lengths = DoubleArray(TrafficCondition.entries.size)
            var confirmed = 0
            var unconfirmed = 0
            var conflicting = 0
            var observed = 0
            var oldest: Long? = null
            for (edge in route) {
                val traffic = overlay.edgeTraffic(edge.key, nowMs, edge.freeFlowKmh, edge.passageMs)
                lengths[traffic.condition.ordinal] += edge.lengthM
                when (traffic.closure) {
                    ClosureState.CONFIRMED -> confirmed++
                    ClosureState.UNCONFIRMED -> unconfirmed++
                    ClosureState.NONE -> Unit
                }
                if (traffic.conflicting) conflicting++
                if (traffic.condition != TrafficCondition.NO_DATA &&
                    traffic.condition != TrafficCondition.STALE
                ) {
                    observed++
                }
                traffic.dataAgeMs?.let { age -> oldest = maxOf(oldest ?: age, age) }
            }
            fun len(condition: TrafficCondition) = lengths[condition.ordinal]
            return RouteTrafficSummary(
                totalM = lengths.sum(),
                freeFlowM = len(TrafficCondition.FREE_FLOW),
                slowM = len(TrafficCondition.SLOW),
                congestedM = len(TrafficCondition.CONGESTED),
                closedM = len(TrafficCondition.CLOSED),
                unknownM = len(TrafficCondition.NO_DATA) + len(TrafficCondition.STALE),
                confirmedClosures = confirmed,
                unconfirmedClosures = unconfirmed,
                conflictingEdges = conflicting,
                observedEdges = observed,
                oldestDataAgeMs = oldest,
            )
        }
    }
}

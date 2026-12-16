package fr.hexoria.volt.ev.traffic

/** How far traffic may change a route, from nothing to selection cost. Each level includes the previous ones. */
enum class TrafficInfluence {
    /** The user switch is off: traffic is neither shown nor used. */
    OFF,

    /** Events and speeds are shown with their source and age; routing ignores them. */
    DISPLAY_ONLY,

    /** Measured speeds also correct the ETA; route choice is unchanged. */
    ETA_ONLY,

    /** Traffic also enters the selection cost (anti-detour rules of the routing engine still apply). */
    COST_AND_ETA,
}

enum class GateReason { SWITCH_OFF, LOW_COVERAGE, CONFLICTING_SOURCES, MATCHING_NOT_VALIDATED, NO_FRESH_DATA }

data class TrafficGateDecision(
    val influence: TrafficInfluence,
    /** Only when true may a CONFIRMED closure trigger an immediate reroute. */
    val automaticClosures: Boolean,
    val reasons: Set<GateReason>,
)

/**
 * Decides, per computed route, whether official traffic is good enough to influence it. Guillaume's rule
 * (16/12/2026): traffic changes routes only when coverage, freshness and reliability are sufficient,
 * behind a switch that is off by default.
 *
 * Freshness is already enforced edge by edge (stale data counts as unknown in [RouteTrafficSummary]);
 * this gate adds the route-level conditions.
 *
 * @param matchingValidated stays false until map-matching has been measured on the real road graph
 * (NO GO of the 16/12 external review): until then, no cost influence and no automatic closure.
 */
data class TrafficRoutingGate(
    val switchOn: Boolean = false,
    val matchingValidated: Boolean = false,
    val minCoverageForCost: Double = 0.5,
    val maxConflictShare: Double = 0.1,
) {
    fun decide(summary: RouteTrafficSummary): TrafficGateDecision {
        if (!switchOn) return TrafficGateDecision(TrafficInfluence.OFF, false, setOf(GateReason.SWITCH_OFF))
        val reasons = HashSet<GateReason>()
        if (summary.observedEdges == 0) reasons += GateReason.NO_FRESH_DATA
        if (summary.coverage < minCoverageForCost) reasons += GateReason.LOW_COVERAGE
        val conflictShare = if (summary.observedEdges == 0) {
            0.0
        } else {
            summary.conflictingEdges.toDouble() / summary.observedEdges
        }
        if (conflictShare > maxConflictShare) reasons += GateReason.CONFLICTING_SOURCES
        if (!matchingValidated) reasons += GateReason.MATCHING_NOT_VALIDATED

        val influence = when {
            GateReason.NO_FRESH_DATA in reasons || !matchingValidated -> TrafficInfluence.DISPLAY_ONLY
            reasons.isNotEmpty() -> TrafficInfluence.ETA_ONLY
            else -> TrafficInfluence.COST_AND_ETA
        }
        return TrafficGateDecision(influence, influence == TrafficInfluence.COST_AND_ETA, reasons)
    }
}

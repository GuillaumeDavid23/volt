package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan

/**
 * An exclusion (« Retirer », « Laisser VoltNav choisir », VoltNav's own) never makes a trip impossible (campaign 6
 * C1/C5): when the plan without the [excluded] chargers is not feasible, the plan with them is taken if it is, and the
 * excluded chargers it stops at are returned, to be proposed again ([DriverChoices.release]). A route the router
 * already refused ([RefusedRoutes]) is no way out: it never comes back.
 */
object ExclusionRescue {
    /** [planWithout] plans with every charger, the excluded ones included, but those given. */
    fun choose(
        first: ChargePlan,
        excluded: Set<String>,
        refused: RefusedRoutes = RefusedRoutes(),
        planWithout: (Set<String>) -> ChargePlan,
    ): Pair<ChargePlan, List<String>> {
        if (first.feasible || refused.alone.containsAll(excluded)) return first to emptyList()
        val never = refused.alone
        val all = planWithout(never)
        // Refused through several chargers: one of them may still do without another.
        val others = refused.of(all).orEmpty().asSequence().map { planWithout(never + it) }
        val other = (sequenceOf(all) + others).firstOrNull { it.feasible && refused.of(it) == null }
            ?: return first to emptyList()
        return other to other.stops.map { it.stationOnRoute.station.id }.filter { it in excluded }
    }
}

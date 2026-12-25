package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan

/**
 * Routes through chargers the router could not build for one trip request, each as the ids of its chargers. A plan that
 * goes by all the chargers of one of them fails the same way, so it is never proposed again: [ExclusionRescue] used to
 * bring back the only charger that made the trip feasible, refused again at every plan (point 6 of the 6.1 audit).
 * The router does not say which charger it could not reach: one of several may still serve without the others.
 */
data class RefusedRoutes(private val routes: Set<Set<String>> = emptySet()) {
    /** Chargers refused by themselves. */
    val alone: Set<String> get() = routes.filter { it.size == 1 }.flatten().toSet()

    fun plus(plan: ChargePlan): RefusedRoutes =
        ids(plan).let { if (it.isEmpty()) this else RefusedRoutes(routes + setOf(it)) }

    /** The chargers of a refused route [plan] goes by, null when it goes by none. */
    fun of(plan: ChargePlan): Set<String>? = ids(plan).let { ids -> routes.firstOrNull { ids.containsAll(it) } }

    /** How many refused routes went through the charger [id]. */
    fun through(id: String): Int = routes.count { id in it }

    private fun ids(plan: ChargePlan) = plan.stops.map { it.stationOnRoute.station.id }.toSet()
}

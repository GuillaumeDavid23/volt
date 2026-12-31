package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile

/**
 * The chargers the driver prefers ([ChargeChoicePrefs.favouriteStations]). A plan that passes near one is made again
 * through it, and kept when it asks for no further stop and at most [MAX_EXTRA_S] more in all. Never a hard rule: the
 * plan without it stands otherwise, and [ChargePlan.favouritesLeft] says which ones were left aside.
 */
object FavouriteChargers {
    /** Real time a trip may take more to charge at the driver's own chargers. VoltNav's choice. */
    const val MAX_EXTRA_S = 10 * 60.0

    /** Each one tried is a whole plan: only the few closest to the route. */
    private const val TRIED = 3

    /** Whether trips can ever stop at a charger giving [powerKw] to the car: a slower one is never planned. */
    fun usable(powerKw: Double, prefs: PlannerPreferences = PlannerPreferences()): Boolean =
        powerKw > 0 && powerKw >= prefs.minStationPowerKw

    /** [plan], or the one through the favourites of [candidates]; [replan] plans the same trip with other wishes. */
    fun applied(
        plan: ChargePlan,
        candidates: List<StationOnRoute>,
        prefs: PlannerPreferences,
        profile: VehicleProfile,
        replan: (PlannerPreferences) -> ChargePlan,
    ): ChargePlan {
        val mine = prefs.choice.favouriteStations.keys
        // No charge to move, or a plan already short of what the driver asked for.
        val movable = plan.feasible && !plan.pinnedDropped && plan.stops.isNotEmpty()
        if (mine.isEmpty() || !movable) return plan
        val near = candidates
            .filter { it.station.id in mine && usable(it.station.powerForKw(profile), prefs) }
            .filter { it.station.availability != Availability.OUT_OF_SERVICE && !it.farSide }
            .sortedBy { it.detourKm }
            .take(TRIED)
        var best = plan
        val left = LinkedHashSet<String>()
        for (id in near.map { it.station.id }) {
            if (id in best.ids()) continue
            val kept = prefs.pinnedStationIds + best.ids().filter { it in mine } + id
            val next = replan(prefs.copy(pinnedStationIds = kept))
            if (fits(next, plan, kept, id)) best = next else left += id
        }
        return best.copy(
            favouriteExtraS = (best.totalTimeS - plan.totalTimeS).coerceAtLeast(0.0),
            favouritesLeft = left,
        )
    }

    /** [prefs] keeping the favourites of [plan], for what is planned after it. */
    fun holding(plan: ChargePlan, prefs: PlannerPreferences): PlannerPreferences {
        val held = plan.ids().filter { it in prefs.choice.favouriteStations }
        return if (held.isEmpty()) prefs else prefs.copy(pinnedStationIds = prefs.pinnedStationIds + held)
    }

    private fun fits(next: ChargePlan, plain: ChargePlan, kept: Set<String>, id: String): Boolean = next.feasible &&
        !next.pinnedDropped &&
        (plain.lowFirstLeg || !next.lowFirstLeg) &&
        next.stops.size <= plain.stops.size &&
        next.ids().containsAll(kept) &&
        next.stops.none { it.closedThen && it.stationOnRoute.station.id == id } &&
        next.totalTimeS - plain.totalTimeS <= MAX_EXTRA_S

    private fun ChargePlan.ids() = stops.map { it.stationOnRoute.station.id }
}

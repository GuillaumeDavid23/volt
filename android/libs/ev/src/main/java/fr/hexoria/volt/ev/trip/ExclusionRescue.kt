package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan

/**
 * An exclusion (« Retirer », « Laisser VoltNav choisir », VoltNav's own) never makes a trip impossible (campaign 6
 * C1/C5): when the plan without the [excluded] chargers is not feasible, the plan with them ([withAll]) is taken if it
 * is, and the excluded chargers it stops at are returned, to be proposed again ([DriverChoices.release]).
 */
object ExclusionRescue {
    fun choose(first: ChargePlan, excluded: Set<String>, withAll: () -> ChargePlan): Pair<ChargePlan, List<String>> {
        if (first.feasible || excluded.isEmpty()) return first to emptyList()
        val other = withAll()
        if (!other.feasible) return first to emptyList()
        return other to other.stops.map { it.stationOnRoute.station.id }.filter { it in excluded }
    }
}

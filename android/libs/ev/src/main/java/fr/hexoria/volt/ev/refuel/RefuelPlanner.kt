package fr.hexoria.volt.ev.refuel

import kotlin.math.ceil

/**
 * Fuel stops of a long trip, chosen before leaving: as few as the tank allows, each at the station worth it among all
 * those that keep that number, so that a dear motorway station is not the only choice left when the reserve is near.
 */
object RefuelPlanner {
    /**
     * @param stops in the order of the route, [FuelStop.kmAhead] from the departure.
     * @param complete false when the last known station does not lead to the destination: the driver is told, and no
     * stop is made up.
     */
    data class Plan(val stops: List<RefuelChoice>, val complete: Boolean)

    /**
     * @param fullRangeKm prudent range of a full tank; null when its size is unknown: only the first stop is planned.
     * @param reserveKm kept in the tank at each stop and at the destination.
     */
    @JvmStatic
    fun plan(
        stops: List<FuelStop>,
        r: RefuelAdvisor.Request,
        tripKm: Double,
        fullRangeKm: Double?,
        reserveKm: Double,
    ): Plan {
        val chosen = ArrayList<RefuelChoice>()
        val end = tripKm + reserveKm
        var at = 0.0
        var range = r.rangeKm
        while (at + range < end) {
            val more = fullRangeKm?.let { ceil((end - at - range) / (it - reserveKm).coerceAtLeast(1.0)) }
            // Any earlier, and one more stop would be needed further on.
            val earliest = if (more == null) at else end - more * (fullRangeKm - reserveKm) - reserveKm
            val reach = stops.filter { it.kmAhead > at && it.kmAhead + it.detourKm / 2 <= at + range - reserveKm }
            val window = reach.filter { it.kmAhead >= earliest + SLACK_KM }
                .ifEmpty { reach.filter { it.kmAhead >= earliest } }
                // One more stop is needed after all: as far as possible.
                .ifEmpty { reach.filter { it.kmAhead >= at + range - reserveKm - SLACK_KM } }
                .ifEmpty { reach }
                // Nothing before the reserve: the last stations the tank still reaches.
                .ifEmpty { stops.filter { it.kmAhead > at && it.kmAhead + it.detourKm / 2 <= at + range } }
            val from = at
            val request = r.copy(rangeKm = range)
            val best = RefuelAdvisor.choose(window.map { it.copy(kmAhead = it.kmAhead - from) }, request)
                ?: return Plan(chosen, false)
            val km = best.stop.kmAhead + from
            chosen += best.copy(stop = best.stop.copy(kmAhead = km))
            val full = fullRangeKm ?: return Plan(chosen, true)
            range = minOf(full, range - best.stop.kmAhead + best.liters / r.l100km * PER_100_KM)
            at = km
            if (chosen.size >= MAX_STOPS) return Plan(chosen, at + range >= end)
        }
        return Plan(chosen, true)
    }

    private const val MAX_STOPS = 10

    /** Stations are not everywhere: a stop just far enough could leave none at the next one. */
    private const val SLACK_KM = 50.0
    private const val PER_100_KM = 100.0
}

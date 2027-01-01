package fr.hexoria.volt.ev.refuel

import kotlin.math.ceil
import kotlin.math.min

/**
 * Fuel stops of a long trip, chosen before leaving: as few as the tank allows, each at the station worth it among all
 * those that keep that number, so that a dear motorway station is not the only choice left when the reserve is near.
 */
object RefuelPlanner {
    /**
     * @param fullRangeKm prudent range of a full tank; null when its size is unknown: only the first stop is planned.
     * @param reserveKm kept in the tank at each stop and at the destination.
     */
    data class Tank(val fullRangeKm: Double?, val reserveKm: Double)

    /**
     * One stop and the stations it was chosen among.
     *
     * @param fromKm where the previous stop is; [window] counts its km from there.
     */
    class PlannedRefuel(
        val choice: RefuelChoice,
        private val fromKm: Double,
        private val window: List<FuelStop>,
        private val request: RefuelAdvisor.Request,
    ) {
        /** The same place of the trip, ranked otherwise, km from the departure. */
        fun ranked(by: RefuelRank): List<RefuelChoice> =
            RefuelAdvisor.rank(window, request, by).map { it.movedBy(fromKm) }
    }

    /**
     * @param stops in the order of the route, [FuelStop.kmAhead] from the departure.
     * @param coverage whether they lead to the destination: the driver is told when not, and no stop is made up.
     */
    data class Plan(val stops: List<PlannedRefuel>, val coverage: Coverage)

    enum class Coverage {
        /** Down to the destination, with the reserve. */
        COMPLETE,

        /** The last known station does not lead there. */
        INCOMPLETE,

        /** The size of the tank is unknown: nothing tells how far the first stop leads. */
        UNKNOWN,
    }

    /**
     * @param r its litres are those of a first stop; without a volume of the driver's own, each stop fills the tank.
     * @param chosen ids the driver picked instead, used wherever the tank allows.
     */
    @JvmStatic
    @JvmOverloads
    fun plan(
        stops: List<FuelStop>,
        r: RefuelAdvisor.Request,
        tripKm: Double,
        tank: Tank,
        chosen: Set<String> = emptySet(),
    ): Plan {
        val planned = ArrayList<PlannedRefuel>()
        val leg = Leg(stops, tripKm + tank.reserveKm, tank, 0.0, r.rangeKm)
        while (!leg.reachesEnd && planned.size < MAX_STOPS) {
            val window = leg.window().map { it.copy(kmAhead = it.kmAhead - leg.at) }
            val request = r.copy(
                rangeKm = leg.range,
                tank = if (planned.isEmpty()) r.tank ?: leg.tankNow(r.l100km) else leg.tankNow(r.l100km),
            )
            val ranked = RefuelAdvisor.rank(window, request)
            val best =
                ranked.firstOrNull { it.stop.id in chosen } ?: ranked.firstOrNull()
                    ?: return Plan(planned, Coverage.INCOMPLETE)
            planned += PlannedRefuel(best.movedBy(leg.at), leg.at, window, request)
            val full = tank.fullRangeKm ?: return Plan(planned, Coverage.UNKNOWN)
            val filled = if (r.prefs.liters == null) full else best.liters / r.l100km * PER_100_KM
            // Half of the detour empties the tank before the pump, the other half after it.
            val branch = best.stop.detourKm / 2
            leg.range = min(full, leg.range - best.stop.kmAhead - branch + filled) - branch
            leg.at += best.stop.kmAhead
        }
        return Plan(planned, if (leg.reachesEnd) Coverage.COMPLETE else Coverage.INCOMPLETE)
    }

    /** The way from [at], with [range] in the tank. */
    private class Leg(
        private val stops: List<FuelStop>,
        private val end: Double,
        tank: Tank,
        var at: Double,
        var range: Double,
    ) {
        private val full = tank.fullRangeKm
        private val reserveKm = tank.reserveKm
        val reachesEnd get() = at + range >= end

        /** Stations before the reserve that do not cost one more stop further on, or the best that is left. */
        fun window(): List<FuelStop> {
            val reach = upTo(at + range - reserveKm)
            // Any earlier, and one more stop would be needed further on.
            val earliest = full?.let {
                val stage = (it - reserveKm).coerceAtLeast(1.0)
                end - reserveKm - ceil((end - at - range) / stage) * stage
            } ?: at
            return reach.filter { it.kmAhead >= earliest + SLACK_KM }
                .ifEmpty { reach.filter { it.kmAhead >= earliest } }
                // One more stop is needed after all: as far as possible.
                .ifEmpty { reach.filter { it.kmAhead >= at + range - reserveKm - SLACK_KM } }
                .ifEmpty { reach }
                // Nothing before the reserve: the last stations the tank still reaches.
                .ifEmpty { upTo(at + range) }
        }

        fun tankNow(l100km: Double): RefuelAdvisor.TankNow? =
            full?.let { RefuelAdvisor.TankNow(it * l100km / PER_100_KM, range * l100km / PER_100_KM) }

        private fun upTo(km: Double) = stops.filter { it.kmAhead > at && it.kmAhead + it.detourKm / 2 <= km }
    }

    private fun RefuelChoice.movedBy(km: Double) = copy(stop = stop.copy(kmAhead = stop.kmAhead + km))

    private const val MAX_STOPS = 10

    /** Stations are not everywhere: a stop just far enough could leave none at the next one. */
    private const val SLACK_KM = 50.0
    private const val PER_100_KM = 100.0
}

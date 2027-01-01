package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.RouteSegment

/**
 * « At 110 km/h you need no charge, and arrive 4 minutes earlier »: the same road driven at [maxKmh] at most. Both
 * plans are estimates, with the same margins.
 */
data class SlowerDrive(val maxKmh: Int, val planned: ChargePlan, val slower: ChargePlan) {
    val stopsAvoided: Int get() = planned.stops.size - slower.stops.size

    /** Never negative: a slower drive that arrives later is not advised. */
    val savedS: Double get() = planned.totalTimeS - slower.totalTimeS

    companion object {
        /** The fastest first: the smallest effort that is enough. */
        private val SPEEDS = listOf(120, 110)

        /**
         * The highest speed that avoids a charge without arriving later; null when none does, or when the trip needs
         * no charge.
         *
         * @param plan the planner of the trip, with its car, level, chargers and margins.
         */
        fun advise(
            route: List<RouteSegment>,
            planned: ChargePlan,
            plan: (List<RouteSegment>) -> ChargePlan,
        ): SlowerDrive? {
            if (!planned.feasible || planned.stops.isEmpty()) return null
            return SPEEDS.asSequence()
                .filter { max -> route.any { it.speedKmh > max } }
                .map { SlowerDrive(it, planned, plan(capped(route, it.toDouble()))) }
                .firstOrNull { it.slower.feasible && it.stopsAvoided > 0 && it.savedS >= 0 }
        }

        /** [route] at [maxKmh] at most; what follows a slowed part is driven later, in the weather of that time. */
        internal fun capped(route: List<RouteSegment>, maxKmh: Double): List<RouteSegment> {
            var laterS = 0.0
            return route.map { s ->
                val at = s.copy(startS = s.startS + laterS)
                if (s.speedKmh <= maxKmh) {
                    at
                } else {
                    laterS += s.lengthKm * (1 / maxKmh - 1 / s.speedKmh) * S_PER_H
                    at.copy(speedKmh = maxKmh)
                }
            }
        }

        private const val S_PER_H = 3600.0
    }
}

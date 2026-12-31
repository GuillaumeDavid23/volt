package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.traffic.MeasuredTraffic
import fr.hexoria.volt.ev.traffic.StationSpeed
import fr.hexoria.volt.ev.traffic.TrafficLocation
import kotlin.math.roundToLong

/** A route of the trip as worked out before leaving, with the points the engine gave for it. */
class KnownRoute(val figures: RouteFigures, val points: List<RoutePoint>)

/**
 * Another route of the trip that became worth taking on the way.
 *
 * @param savedS time gained by taking it, negative when it takes longer.
 * @param saving money saved, null when a price is missing.
 * @param lostS time the measured slowdowns ahead cost on the route being driven.
 * @param measured false when nothing measures the traffic on the other route: unknown, never « fluid ».
 * @param forkKm distance to where the two routes part.
 */
data class LiveRoute(
    val variant: Int,
    val topic: LiveTopic,
    val savedS: Double,
    val saving: Saving?,
    val lostS: Double,
    val measured: Boolean,
    val forkKm: Double,
) {
    val proposal: LiveProposal
        get() = LiveProposal(topic, "route-$variant", savedS.coerceAtLeast(0.0), saving?.sureEur ?: 0.0)
}

/**
 * Compares, while driving, the route being followed with those the driver was offered before leaving, as long as the
 * place where they part is still ahead. Nothing is computed again by the engine. Without a slowdown measured ahead the
 * comparison is the one of the departure, already decided: nothing is said. Only measured traffic counts, on both.
 */
class LiveRoutes(private val speeds: List<StationSpeed>, private val sites: Map<String, TrafficLocation>) {
    fun find(driven: List<RoutePoint>, passedM: Double, known: List<KnownRoute>, nowMs: Long): List<LiveRoute> {
        val next = driven.indexOfFirst { it.distM > passedM }
        if (next < 0 || driven.size < 2) return emptyList()
        val mine = leftOn(driven, next, nowMs)
        if (mine.lostS < WORTH_LOST_S) return emptyList()
        val forks = known.associateWith { Fork.between(driven, next, it.points) }
        val current = known.firstOrNull { forks[it]?.isTheSame == true }?.figures
        return forks.mapNotNull { (route, fork) ->
            val apart = fork?.takeIf { !it.isTheSame && it.onDriven > next } ?: return@mapNotNull null
            if (!route.figures.feasible || route.figures.stopCount > 0) return@mapNotNull null
            val at = driven[apart.onDriven]
            if (at.timeS - driven[next].timeS < NOTICE_S) return@mapNotNull null
            val other = leftOn(route.points, apart.nextOnOther, nowMs)
            val saving = current?.let { route.figures.money.savedOn(it.money) }
            live(route, mine, other, saving, (at.distM - passedM) / M_PER_KM)
        }
    }

    private fun live(route: KnownRoute, mine: Left, other: Left, saving: Saving?, forkKm: Double): LiveRoute? {
        val savedS = mine.totalS - other.totalS
        val topic = when {
            // What both routes lose before they part says nothing for one of them.
            mine.lostS - other.lostS < WORTH_LOST_S -> return null

            savedS >= LiveAdvice.MIN_S -> LiveTopic.FASTER_ROUTE

            savedS > -LiveAdvice.MIN_S && (saving?.sureEur ?: 0.0) >= LiveAdvice.MIN_EUR -> LiveTopic.CHEAPER_ROUTE

            else -> return null
        }
        return LiveRoute(route.figures.id.variant, topic, savedS, saving, mine.lostS, other.measured, forkKm)
    }

    private class Left(val driveS: Double, val lostS: Double, val measured: Boolean) {
        val totalS get() = driveS + lostS
    }

    /** What is left from the [next] point of a route to its end. */
    private fun leftOn(points: List<RoutePoint>, next: Int, nowMs: Long): Left {
        val traffic = MeasuredTraffic(points)
        val ahead = traffic.ahead(traffic.place(speeds, sites, nowMs), points[next].distM, nowMs)
        return Left(points.last().timeS - points[next].timeS, ahead.delayS.toDouble(), ahead.measuredKm > 0)
    }

    /** Where two routes of the same engine part: on the same road they go by the very same points. */
    private class Fork(val onDriven: Int, val nextOnOther: Int, val isTheSame: Boolean) {
        companion object {
            /** Null when the other route does not go by the next points of the car, or goes elsewhere. */
            fun between(driven: List<RoutePoint>, next: Int, other: List<RoutePoint>): Fork? {
                if (other.size < 2 || !samePoint(other.last(), driven.last())) return null
                val start = driven[next]
                val from = other.indexOfFirst { samePoint(it, start) }
                if (from < 0) return null
                // The first point matched. Walk only the common prefix, without zipping the entire trip.
                val limit = minOf(driven.size - next, other.size - from)
                var n = 1
                while (n < limit && samePoint(driven[next + n], other[from + n])) n++
                return Fork(next + n - 1, from, isTheSame = next + n == driven.size)
            }

            private fun samePoint(a: RoutePoint, b: RoutePoint) =
                (a.lat * PER_DEG).roundToLong() == (b.lat * PER_DEG).roundToLong() &&
                    (a.lon * PER_DEG).roundToLong() == (b.lon * PER_DEG).roundToLong()

            /** About one metre. */
            private const val PER_DEG = 1e5
        }
    }

    companion object {
        /** Less time than this lost ahead is no reason to look at the other routes again. */
        const val WORTH_LOST_S = LiveAdvice.MIN_S

        /** Time to read, answer and have the new route ready before the roads part. */
        const val NOTICE_S = 90.0

        private const val M_PER_KM = 1000.0
    }
}

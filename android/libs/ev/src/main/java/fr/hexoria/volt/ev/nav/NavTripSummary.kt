package fr.hexoria.volt.ev.nav

import fr.hexoria.volt.ev.charge.ArrivalNow
import fr.hexoria.volt.ev.trip.Remaining
import fr.hexoria.volt.ev.trip.TripTimes
import kotlin.math.abs

/**
 * A charging stop still ahead, as the plan describes it.
 *
 * @param kmAhead road distance from the car, null when geometry cannot tell.
 * @param plannedArrivalSocPercent planned battery level on arrival at the stop, null when the plan detail is lost
 * (trip restored after a restart).
 * @param chargeSeconds planned charging duration, null when unknown.
 */
data class StopAhead @JvmOverloads constructor(
    val name: String?,
    val kmAhead: Double?,
    val plannedArrivalSocPercent: Double?,
    val chargeSeconds: Long?,
    /** The driver eats there: [chargeSeconds] counts the meal too. */
    val eats: Boolean = false,
    /** Tells this stop from the others of the route, null when not known. */
    val stopId: String? = null,
)

/** The next charging stop, for the navigation panel and notification. [arrivalMs] is an estimate, null if unknown. */
data class NextStop @JvmOverloads constructor(
    val name: String?,
    val km: Double?,
    val arrivalMs: Long?,
    val plannedArrivalSocPercent: Double?,
    val chargeSeconds: Long?,
    val stopId: String? = null,
)

/**
 * What the driver needs during guidance: arrival at the destination charging included (the router alone only knows
 * driving time, which made a 9 h 42 trip show 7 h 24), and the next charging stop apart from the destination.
 *
 * @param chargeTimeUnknown a stop ahead has no planned duration: [times] then counts less than the real trip.
 */
data class NavTripSummary @JvmOverloads constructor(
    val times: Remaining,
    val remainingKm: Double?,
    val stopsAhead: Int,
    val chargeTimeUnknown: Boolean,
    val next: NextStop?,
    /** Road distance to each stop ahead, in route order (null where geometry cannot tell), for the energy strip. */
    val aheadKms: List<Double?> = emptyList(),
    /** A meal is in the charging time. */
    val eats: Boolean = false,
) {
    /**
     * With the arrival at the next stop worked out from the level now ([live]) in place of the plan's, which stays as
     * it was before leaving: a car shown at 38 % reached a stop 1 km away « at 25 % ». The plan is kept when [live] is
     * unknown or about another stop. Stops are told apart by [NextStop.stopId]; by distance only without one, as the
     * car may have gone kilometres since [live] was worked out.
     */
    fun following(live: ArrivalNow?): NavTripSummary {
        val km = next?.km ?: return this
        val same = live?.takeIf { it.atStop && it.isAbout(next, km) } ?: return this
        return copy(next = next.copy(plannedArrivalSocPercent = same.percent.coerceIn(0.0, FULL)))
    }

    private fun ArrivalNow.isAbout(stop: NextStop, km: Double): Boolean =
        if (stopId != null && stop.stopId != null) stopId == stop.stopId else abs(remainingKm - km) <= SAME_STOP_KM

    /**
     * With [seconds] spent eating at a stop of its own, [kmAhead] from here: the arrival is later, and so is the next
     * charge when it comes after the meal.
     */
    fun eating(seconds: Long, kmAhead: Double): NavTripSummary {
        val later = seconds.coerceAtLeast(0)
        val before = next?.km?.let { kmAhead <= it } == true
        return copy(
            times = times.copy(
                chargeSeconds = times.chargeSeconds + later,
                totalSeconds = times.totalSeconds + later,
                arrivalMs = times.arrivalMs + later * MS_PER_S,
            ),
            next = if (before) next?.copy(arrivalMs = next.arrivalMs?.plus(later * MS_PER_S)) else next,
            eats = true,
        )
    }

    /** Without the level at the next stop: the one now is lost on the road, and the plan's is of another moment. */
    fun withoutLevel(): NavTripSummary = copy(next = next?.copy(plannedArrivalSocPercent = null))

    /**
     * Without a planned arrival at the next stop that the level now ([socPercent]) makes impossible: the car left with
     * less than planned and the plan was not made again. The distance is still told.
     */
    fun believable(socPercent: Double?): NavTripSummary {
        val planned = next?.plannedArrivalSocPercent ?: return this
        if (socPercent == null || planned <= socPercent + DOWNHILL_POINTS) return this
        return copy(next = next.copy(plannedArrivalSocPercent = null))
    }

    companion object {
        /** What a long way down may give back before the stop. */
        private const val DOWNHILL_POINTS = 3.0

        /** The two distances are read at most a few seconds apart. */
        private const val SAME_STOP_KM = 2.0
        private const val FULL = 100.0

        /** A stop this close while a charging session is open is the one being charged. */
        const val AT_STOP_KM = 0.5
        private const val MS_PER_S = 1000L

        /**
         * @param driveSeconds the router's remaining driving time.
         * @param remainingKm the router's remaining distance, null when unknown.
         * @param stops charging stops not passed yet, in route order.
         * @param chargingNowSeconds time left of a charging session in progress, null when not charging.
         */
        fun compute(
            nowMs: Long,
            driveSeconds: Long,
            remainingKm: Double?,
            stops: List<StopAhead>,
            chargingNowSeconds: Long? = null,
        ): NavTripSummary {
            val charging = chargingNowSeconds?.coerceAtLeast(0)
            val first = stops.firstOrNull()
            // The stop being charged at is still "ahead" for the router until the car leaves: its time is the
            // session's, not the plan's.
            val ahead = if (charging != null && first?.kmAhead != null && first.kmAhead <= AT_STOP_KM) {
                stops.drop(1)
            } else {
                stops
            }
            val charges = ahead.mapNotNull { it.chargeSeconds } + listOfNotNull(charging)
            val times = TripTimes.remaining(nowMs, driveSeconds, charges)
            val next = ahead.firstOrNull()?.let { s ->
                NextStop(
                    name = s.name,
                    km = s.kmAhead,
                    arrivalMs = arrivalAt(nowMs, s.kmAhead, remainingKm, times.driveSeconds, charging ?: 0),
                    plannedArrivalSocPercent = s.plannedArrivalSocPercent,
                    chargeSeconds = s.chargeSeconds,
                    stopId = s.stopId,
                )
            }
            return NavTripSummary(
                times = times,
                remainingKm = remainingKm?.takeIf { it.isFinite() && it >= 0 },
                stopsAhead = ahead.size,
                chargeTimeUnknown = ahead.any { it.chargeSeconds == null },
                next = next,
                aheadKms = ahead.map { it.kmAhead?.takeIf { km -> km.isFinite() && km >= 0 } },
                eats = ahead.any { it.eats },
            )
        }

        /** Driving time to the stop in proportion of the distance: the router gives no time to intermediate points. */
        private fun arrivalAt(nowMs: Long, km: Double?, remainingKm: Double?, driveS: Long, waitS: Long): Long? {
            if (km == null || remainingKm == null) return null
            if (!km.isFinite() || !(remainingKm > 0 && remainingKm.isFinite())) return null
            val share = (km / remainingKm).coerceIn(0.0, 1.0)
            return nowMs + (waitS + (driveS * share).toLong()) * MS_PER_S
        }
    }
}

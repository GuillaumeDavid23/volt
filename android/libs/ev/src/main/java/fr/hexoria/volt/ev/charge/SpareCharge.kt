package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile

/**
 * The next planned charge, which the trip can now do without: the driver corrected the level upwards, or the car used
 * less than expected.
 *
 * @param stop that charge, [StationOnRoute.routeKm] counted from the car.
 * @param kept the charges after it, with the levels they have without it.
 * @param arrivalPercent estimated level at the destination without it.
 */
data class SpareCharge(val stop: StationOnRoute, val kept: List<ChargeStop>, val arrivalPercent: Double)

/** Looks for a [SpareCharge], by the rules of the trip preparation. Pure. */
class SpareChargeFinder(
    private val profile: VehicleProfile,
    private val estimator: EnergyConsumptionEstimator,
    private val prefs: PlannerPreferences,
) {
    /**
     * @param rest the route still ahead.
     * @param destination the arrival at the destination without any charge.
     * @param planned the charges ahead in route order, [StationOnRoute.routeKm] counted from the car.
     * @param wayBackPercent the level on arriving the way back counts on.
     */
    fun find(
        rest: List<RouteSegment>,
        destination: ArrivalNow,
        planned: List<StationOnRoute>,
        wayBackPercent: Double? = null,
    ): SpareCharge? {
        val next = planned.firstOrNull()?.takeIf { it.routeKm >= MIN_AHEAD_KM } ?: return null
        val start = destination.percent + estimator.routeKwh(rest) / profile.usableCapacityKwh * FULL
        val reserve = maxOf(prefs.arrivalMinSocPercent, wayBackPercent ?: 0.0).coerceAtMost(FULL)
        val wish = prefs.copy(
            arrivalMinSocPercent = reserve,
            strictArrivalReserve = true,
            pinnedStationIds = planned.drop(1).map { it.station.id }.toSet(),
        )
        val plan = EVRoutePlanner(profile, estimator).plan(rest, start.coerceIn(0.0, FULL), planned.drop(1), wish)
        if (!plan.feasible || plan.pinnedDropped) return null
        val after = planned.getOrNull(1) ?: return SpareCharge(next, emptyList(), destination.percent)
            .takeIf { destination.prudentPercent >= reserve }
        // The charge after it has to be reached even if the road costs more than expected.
        val there = EnRouteChargePlanner(profile, estimator, prefs).at(rest, after.routeKm, destination)
        return SpareCharge(next, plan.stops, plan.arrivalSocPercent)
            .takeIf { there.prudentPercent >= prefs.stationMinSocPercent }
    }

    private companion object {
        const val FULL = 100.0

        /** Closer, the driver is already looking for the way in. */
        const val MIN_AHEAD_KM = 3.0
    }
}

/** When to ask about a [SpareCharge]: once it lasts, and never again for a charge the driver keeps. */
class SpareChargeWatch {
    private val kept = mutableSetOf<String>()
    private var since: Pair<String, Long>? = null

    /** The one to ask about now, null for none. */
    fun update(found: SpareCharge?, nowMs: Long): SpareCharge? {
        val id = found?.stop?.station?.id?.takeIf { it !in kept }
        if (id == null) {
            since = null
            return null
        }
        val seen = since?.takeIf { it.first == id } ?: (id to nowMs).also { since = it }
        return found.takeIf { nowMs - seen.second >= LASTS_MS }
    }

    /** « Garder ». */
    fun keep(stationId: String) {
        kept += stationId
    }

    fun reset() {
        kept.clear()
        since = null
    }

    companion object {
        /** An arrival estimate moves by about a point; a level just typed settles in a few readings. */
        const val LASTS_MS = 30_000L
    }
}

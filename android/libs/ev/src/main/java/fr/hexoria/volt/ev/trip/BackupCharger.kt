package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.ChargeReplanner
import fr.hexoria.volt.ev.charge.EnRouteChargePlanner
import fr.hexoria.volt.ev.charge.PassingTimes
import fr.hexoria.volt.ev.charge.SlowChargers

/**
 * Where to go when a planned charger is broken or taken: another site further on the route ([kmAfter]), reached
 * without charging at the planned one and arriving with [arrivalPercent]. Estimated; never a promise that it is free.
 */
data class BackupCharger(val station: StationOnRoute, val kmAfter: Double, val arrivalPercent: Double)

/** The backup of each stop of a plan made on [route], the route without stops. */
class BackupChargers(
    private val route: List<RouteSegment>,
    private val profile: VehicleProfile,
    private val estimator: EnergyConsumptionEstimator,
    private val prefs: PlannerPreferences,
) {
    /**
     * By station id of the stop. A stop without an entry has no other charger within reach further on.
     *
     * @param stations along [route], without those the driver left out.
     */
    fun of(plan: ChargePlan, stations: List<StationOnRoute>): Map<String, BackupCharger> {
        val open = stations.filter { it.station.availability != Availability.OUT_OF_SERVICE }
            .filter { it.station.powerForKw(profile) >= EnRouteChargePlanner.SLOW_KW }
        return plan.stops.mapIndexedNotNull { i, stop ->
            val times = PassingTimes(route, plan.stops.take(i), prefs)
            val after = open.filter { it.routeKm > stop.stationOnRoute.routeKm }
                .filterNot { ChargeReplanner.isAt(it.station.lat, it.station.lon, stop.stationOnRoute) }
                .filterNot(times::closed)
                .mapNotNull { reached(stop, it) }
            best(after)?.let { stop.stationOnRoute.station.id to it }
        }.toMap()
    }

    /** The first one on the road; a slow one only when nothing faster is within reach. */
    private fun best(within: List<BackupCharger>): BackupCharger? = within
        .filterNot { SlowChargers.isSlow(it.station.station) || it.station.station.powerForKw(profile) < FAST_KW }
        .ifEmpty { within }
        .minByOrNull {
            val s = it.station
            it.kmAfter + s.detourKm + if (s.farSide || s.accessToConfirm) DOUBT_KM else 0.0
        }

    /** Null when the battery may not last until there. */
    private fun reached(stop: ChargeStop, to: StationOnRoute): BackupCharger? {
        val from = stop.stationOnRoute.routeKm
        val km = to.routeKm - from
        val road = EnRouteChargePlanner.until(ChargeReplanner.remaining(route, from), km) +
            listOf(RouteSegment(to.detourKm / 2, prefs.detourSpeedKmh)).filter { it.lengthKm > 0 }
        val left = stop.arrivalSocPercent - points(road.sumOf { estimator.segmentKwh(it) })
        val doubt = points(road.sumOf { estimator.planningMarginKwh(it) })
        val floor = PlannerPreferences.UNCERTAINTY_FLOOR_PERCENT + doubt
        return BackupCharger(to, km, left).takeIf { left >= floor }
    }

    private fun points(kwh: Double) = kwh / profile.usableCapacityKwh * FULL

    private companion object {
        const val FAST_KW = 50.0

        /** A charger whose access is not sure has to be this much closer to be preferred. */
        const val DOUBT_KM = 10.0
        const val FULL = 100.0
    }
}

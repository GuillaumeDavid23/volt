package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.Geo
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationAccess
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.TripConditions

/**
 * What the rest of the trip needs once the driver confirmed the battery level after a charge (A3-4, recalcul après
 * recharge). The route the driver chose is kept whenever the stops already on it are enough; new stations are only
 * proposed when they are not.
 */
sealed interface Replan {
    /** Arrival level at the destination with the stops below, in route order. */
    val arrivalSocPercent: Double?

    /** The planned stops ahead are all still needed; [stops] carry the new arrival and charge targets. */
    data class OnTrack(val stops: List<ChargeStop>, override val arrivalSocPercent: Double) : Replan

    /** The stops ahead in [kept] are enough: [skipped] are no longer needed (more charged than planned). */
    data class FewerStops(
        val kept: List<ChargeStop>,
        val skipped: List<StationOnRoute>,
        override val arrivalSocPercent: Double,
    ) : Replan

    /**
     * The planned stops cannot cover the trip (less charged than planned, or none planned): [plan] uses other stations
     * on the same route, keeping the planned ones it still uses; [replaced] are the planned ones it drops. Changing the
     * stops is the driver's choice.
     */
    data class NewStops(val plan: ChargePlan, val replaced: List<StationOnRoute>) : Replan {
        override val arrivalSocPercent: Double get() = plan.arrivalSocPercent
    }

    /** No known station makes the trip feasible with this level. */
    data class Infeasible(val socPercent: Double) : Replan {
        override val arrivalSocPercent: Double? get() = null
    }
}

/**
 * Re-plans the rest of a route from a confirmed battery level. Pure: the caller gives the route energy profile, how
 * far the car already drove on it, the stations along it and the stops already planned on it.
 */
class ChargeReplanner(private val planner: EVRoutePlanner) {
    /**
     * The rest of a trip as the driver left it, at the charger.
     *
     * @param stations along the route, out-of-service ones marked.
     * @param excluded chargers the driver took off, or the router refused.
     * @param prefs with the level wanted at the destination, for the way back too.
     * @param usual without that level.
     */
    data class Trip(
        val route: List<RouteSegment>,
        val travelledKm: Double,
        val socPercent: Double,
        val stations: List<StationOnRoute>,
        val planned: List<StationOnRoute>,
        val excluded: Set<String>,
        val prefs: PlannerPreferences,
        val usual: PlannerPreferences,
    )

    /**
     * [replan] by the rules of the trip preparation: no new charger taken off, out of service or without a way to it,
     * and the level wanted at the destination. When the trip is impossible so, that level gives way first, then the
     * chargers taken off come back, named to the driver who may refuse them. One out of service or that the router
     * cannot reach never does: charging more here is the safer way out.
     */
    fun replan(trip: Trip): Replan {
        val onRoute = trip.planned.map { it.station.id }.toSet()
        val reachable = StationAccess.reachable(trip.stations, onRoute)
        val allowed = reachable.filter { it.station.id !in trip.excluded || it.station.id in onRoute }
        val tries = sequenceOf(allowed to trip.prefs, allowed to trip.usual, reachable to trip.usual).distinct()
            .map { (stations, prefs) ->
                replan(trip.route, trip.travelledKm, trip.socPercent, stations, trip.planned, prefs)
            }
        return tries.firstOrNull { it !is Replan.Infeasible } ?: tries.first()
    }

    @Suppress("LongParameterList")
    fun replan(
        route: List<RouteSegment>,
        travelledKm: Double,
        socPercent: Double,
        stations: List<StationOnRoute>,
        plannedAhead: List<StationOnRoute>,
        prefs: PlannerPreferences = PlannerPreferences(),
        conditions: TripConditions = TripConditions(),
    ): Replan {
        val rest = remaining(route, travelledKm)
        val planned = ahead(plannedAhead, travelledKm)
        val keep = planner.plan(rest, socPercent, planned, prefs, conditions)
        if (keep.feasible) {
            val used = keep.stops.map { it.stationOnRoute.station.id }.toSet()
            val skipped = planned.filter { it.station.id !in used }.map { it.shiftBy(travelledKm) }
            return if (skipped.isEmpty()) {
                Replan.OnTrack(keep.stops.map { it.shiftBy(travelledKm) }, keep.arrivalSocPercent)
            } else {
                Replan.FewerStops(keep.stops.map { it.shiftBy(travelledKm) }, skipped, keep.arrivalSocPercent)
            }
        }
        val all = planner.plan(rest, socPercent, ahead(stations, travelledKm), prefs, conditions)
        if (!all.feasible) return Replan.Infeasible(socPercent)
        val shifted = all.copy(stops = all.stops.map { it.shiftBy(travelledKm) })
        val used = all.stops.map { it.stationOnRoute.station.id }.toSet()
        return Replan.NewStops(shifted, planned.filter { it.station.id !in used }.map { it.shiftBy(travelledKm) })
    }

    companion object {
        /** A station this close ahead is the one the car is leaving, not a next stop. */
        const val LEAVING_KM = 1.0

        /** A route stop within this distance of a station is that station. */
        const val SAME_PLACE_KM = 0.15
        private const val S_PER_H = 3600.0

        /** The route segments after [travelledKm], the segment being driven cut in proportion. */
        fun remaining(route: List<RouteSegment>, travelledKm: Double): List<RouteSegment> {
            if (travelledKm <= 0) return route
            val out = ArrayList<RouteSegment>()
            var km = 0.0
            for (s in route) {
                val end = km + s.lengthKm
                when {
                    end <= travelledKm -> Unit

                    km >= travelledKm -> out.add(s)

                    else -> {
                        val left = end - travelledKm
                        // Already started: its time moves on, so it never counts the cabin warm-up again.
                        val doneS = (s.lengthKm - left) / s.speedKmh.coerceAtLeast(1.0) * S_PER_H
                        out.add(
                            s.copy(
                                lengthKm = left,
                                elevationDeltaM = s.elevationDeltaM * left / s.lengthKm,
                                startS = if (s.startS.isFinite()) s.startS + doneS else Double.NaN,
                            ),
                        )
                    }
                }
                km = end
            }
            return out
        }

        /**
         * The stations among [stations] that are the route stops at [stops] (lat, lon pairs), so the planned stops
         * ahead are found from the route itself rather than from memory that a rebuild may have made stale.
         */
        fun matching(stations: List<StationOnRoute>, stops: List<Pair<Double, Double>>): List<StationOnRoute> =
            stops.mapNotNull { (lat, lon) ->
                stations.minByOrNull { Geo.distanceKm(lat, lon, it.station.lat, it.station.lon) }
                    ?.takeIf { Geo.distanceKm(lat, lon, it.station.lat, it.station.lon) <= SAME_PLACE_KM }
            }.distinctBy { it.station.id }

        /** Whether a route stop at ([lat], [lon]) is [station]. */
        fun isAt(lat: Double, lon: Double, station: StationOnRoute): Boolean =
            Geo.distanceKm(lat, lon, station.station.lat, station.station.lon) <= SAME_PLACE_KM

        private fun ahead(stations: List<StationOnRoute>, travelledKm: Double) = stations
            .filter { it.routeKm - travelledKm > LEAVING_KM }
            .map { it.shiftBy(-travelledKm) }

        private fun StationOnRoute.shiftBy(km: Double) = copy(routeKm = routeKm + km)

        private fun ChargeStop.shiftBy(km: Double) = copy(stationOnRoute = stationOnRoute.shiftBy(km))
    }
}

package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.Geo
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationAccess
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.TripConditions
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.trip.DestinationCharge
import fr.hexoria.volt.ev.trip.MealBreak
import fr.hexoria.volt.ev.trip.MealStop
import fr.hexoria.volt.ev.trip.PlanCheck
import kotlin.math.roundToInt

/**
 * What the rest of the trip needs once the driver confirmed the battery level after a charge (A3-4, recalcul après
 * recharge). The route the driver chose is kept whenever the stops already on it are enough; new stations are only
 * proposed when they are not.
 */
sealed interface Replan {
    /** Arrival level at the destination with the stops below, in route order. */
    val arrivalSocPercent: Double?

    /**
     * The usual reserve, when the arrival is under it: a charge for a few points just before arriving is not proposed
     * ([ChargePlan.topUp]), but the driver is told.
     */
    val underReservePercent: Double? get() = null

    /**
     * The planned stops ahead are all still needed; [stops] carry the new arrival and charge targets.
     *
     * @param forWayBack the way out alone would do without one of them: it is kept for the way back.
     */
    data class OnTrack(
        val stops: List<ChargeStop>,
        override val arrivalSocPercent: Double,
        val forWayBack: Boolean = false,
        override val underReservePercent: Double? = null,
    ) : Replan

    /** The stops ahead in [kept] are enough: [skipped] are no longer needed (more charged than planned). */
    data class FewerStops(
        val kept: List<ChargeStop>,
        val skipped: List<StationOnRoute>,
        override val arrivalSocPercent: Double,
        val forWayBack: Boolean = false,
        override val underReservePercent: Double? = null,
    ) : Replan

    /**
     * The planned stops cannot cover the trip (less charged than planned, or none planned): [plan] uses other stations
     * on the same route, keeping the planned ones it still uses; [replaced] are the planned ones it drops. Changing the
     * stops is the driver's choice.
     */
    data class NewStops(
        val plan: ChargePlan,
        val replaced: List<StationOnRoute>,
        override val underReservePercent: Double? = null,
    ) : Replan {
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
     * @param wayBackPercent level on arriving that spares a public charge on the way back
     * ([DestinationCharge.wayBackPercent]); null when none is planned, or its length is not known.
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
        val wayBackPercent: Double? = null,
        /** Where the driver is to eat, by station id: kept whatever charge the stop still needs. */
        val meals: Map<String, MealStop> = emptyMap(),
    ) {
        internal fun withMeals(stops: List<ChargeStop>): List<ChargeStop> =
            stops.map { MealBreak.eatingAt(it, meals[it.stationOnRoute.station.id]) }
    }

    /** A charging stop of the route, with the station VoltNav put there when it did. */
    data class RouteStop(val lat: Double, val lon: Double, val stationId: String? = null)

    /** What the planned stops give when the driver keeps them all. */
    data class Kept(val stops: List<ChargeStop>, val arrivalSocPercent: Double)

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
        val found = tries.firstOrNull { it !is Replan.Infeasible } ?: tries.first()
        val chosen = (found as? Replan.FewerStops)?.let { keptForWayBack(trip, it) } ?: found
        val reserve = trip.usual.arrivalMinSocPercent
        val under = reserve.takeIf { chosen.arrivalSocPercent?.let { it.roundToInt() < reserve.roundToInt() } == true }
        return when (chosen) {
            is Replan.OnTrack -> chosen.copy(stops = trip.withMeals(chosen.stops), underReservePercent = under)

            is Replan.FewerStops -> chosen.copy(kept = trip.withMeals(chosen.kept), underReservePercent = under)

            is Replan.NewStops ->
                chosen.copy(chosen.plan.copy(stops = trip.withMeals(chosen.plan.stops)), underReservePercent = under)

            is Replan.Infeasible -> chosen
        }
    }

    /**
     * A stop the way out can do without is still useful when the way back depends on it: the planned stops are tried
     * again for the level the way back needs, or the closest they can give. Null when they change nothing.
     */
    private fun keptForWayBack(trip: Trip, fewer: Replan.FewerStops): Replan? {
        val target = trip.wayBackPercent?.coerceAtMost(DestinationCharge.MAX_RAISED_PERCENT) ?: return null
        return generateSequence(target) { it - WAY_BACK_STEP_PERCENT }
            .takeWhile { it > fewer.arrivalSocPercent }
            .map { level ->
                // Strict: a few points short are otherwise forgiven, and the stop dropped again.
                val prefs = trip.prefs.copy(arrivalMinSocPercent = level, strictArrivalReserve = true)
                replan(trip.route, trip.travelledKm, trip.socPercent, trip.planned, trip.planned, prefs)
            }
            .firstNotNullOfOrNull { r ->
                when (r) {
                    is Replan.OnTrack -> r.copy(forWayBack = true)
                    is Replan.FewerStops -> r.takeIf { it.skipped.size < fewer.skipped.size }?.copy(forWayBack = true)
                    else -> null
                }
            }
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
        val rest = fromNow(remaining(route, travelledKm))
        val planned = ahead(plannedAhead, travelledKm)
        fun planWith(on: List<StationOnRoute>, p: PlannerPreferences) =
            planner.plan(rest, socPercent, on, p, conditions)
        val keep = planWith(planned, prefs)
        val plan = keep.takeIf { it.feasible } ?: lasting(ahead(stations, travelledKm), prefs, ::planWith)
        if (!plan.feasible) return Replan.Infeasible(socPercent)
        val stops = plan.stops.map { it.shiftBy(travelledKm) }
        val used = stops.map { it.stationOnRoute.station.id }.toSet()
        val unused = planned.filter { it.station.id !in used }.map { it.shiftBy(travelledKm) }
        return when {
            // Also when every station was looked at: one just before arriving, not worth stopping at, lets the car go
            // on directly. Nothing is then new, and an empty list of chargers was proposed.
            planned.map { it.station.id }.containsAll(used) ->
                if (unused.isEmpty()) {
                    Replan.OnTrack(stops, plan.arrivalSocPercent)
                } else {
                    Replan.FewerStops(stops, unused, plan.arrivalSocPercent)
                }

            else -> Replan.NewStops(plan.copy(stops = stops), unused)
        }
    }

    /**
     * New stops the driver accepts, then the route is built through them and checked: a kilometre more than estimated
     * refused chargers that were the very limit. When others leave [ROOM_POINTS] more on arriving, without one more
     * stop nor much more time, they are proposed instead, with their usual figures.
     */
    private fun lasting(
        stations: List<StationOnRoute>,
        prefs: PlannerPreferences,
        plan: (List<StationOnRoute>, PlannerPreferences) -> ChargePlan,
    ): ChargePlan {
        val first = plan(stations, prefs)
        if (!first.feasible || first.stops.isEmpty()) return first
        val raised = prefs.copy(
            stationMinSocPercent = prefs.stationMinSocPercent + ROOM_POINTS,
            marginRaisePercent = prefs.marginRaisePercent + ROOM_POINTS,
        )
        val roomy = plan(stations, raised)
        if (!roomy.feasible || roomy.stops.size > first.stops.size) return first
        val same = plan(roomy.stops.map { it.stationOnRoute }, prefs)
        val lasts = same.feasible && same.stops.size == roomy.stops.size
        return same.takeIf { lasts && it.timeS <= first.timeS + ROOM_MAX_S } ?: first
    }

    private val ChargePlan.timeS get() = driveTimeS + chargeTimeS

    companion object {
        /** More than what the road really built through a charger costs over its estimate, 1 to 2 km. */
        private const val ROOM_POINTS = 2.0
        private const val ROOM_MAX_S = 600.0

        /** A station this close ahead is the one the car is leaving, not a next stop. */
        const val LEAVING_KM = 1.0

        /** A route stop within this distance of a station is that station. */
        const val SAME_PLACE_KM = 0.15
        private const val S_PER_H = 3600.0
        private const val WAY_BACK_STEP_PERCENT = 5.0

        /** The levels of [trip] with every planned stop ahead kept, whatever they are worth. */
        fun kept(trip: Trip, profile: VehicleProfile, estimator: EnergyConsumptionEstimator): Kept {
            val planned = ahead(trip.planned, trip.travelledKm).sortedBy { it.routeKm }
            val check = PlanCheck.run(
                fromNow(remaining(trip.route, trip.travelledKm)),
                planned.map { it.routeKm },
                planned.map { ChargeStop(it, 0.0, 0.0, 0.0) },
                trip.socPercent,
                profile,
                estimator,
                trip.prefs,
            )
            val stops = check.legs.mapNotNull { leg ->
                leg.stop?.copy(
                    arrivalSocPercent = leg.socArrival,
                    departureSocPercent = leg.chargeTo ?: leg.socArrival,
                    chargeTimeS = leg.chargeTimeS,
                )?.shiftBy(trip.travelledKm)
            }
            return Kept(trip.withMeals(stops), check.arrivalSocPercent)
        }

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

        /** [rest] with its times counted from its start: the car leaves now, whatever the trip planned. */
        private fun fromNow(rest: List<RouteSegment>): List<RouteSegment> {
            val start = rest.firstOrNull()?.startS?.takeIf { it.isFinite() && it != 0.0 } ?: return rest
            return rest.map { it.copy(startS = it.startS - start) }
        }

        /**
         * The stations among [stations] that are the route stops at [stops], so the planned stops ahead are found
         * from the route itself rather than from memory that a rebuild may have made stale. Two operators may share a
         * car park: the station the stop was planned at goes first, then the nearest one.
         */
        fun matching(stations: List<StationOnRoute>, stops: List<RouteStop>): List<StationOnRoute> =
            stops.mapNotNull { stop ->
                val there = stations.filter { isAt(stop.lat, stop.lon, it) }
                there.firstOrNull { it.station.id == stop.stationId }
                    ?: there.minByOrNull { Geo.distanceKm(stop.lat, stop.lon, it.station.lat, it.station.lon) }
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

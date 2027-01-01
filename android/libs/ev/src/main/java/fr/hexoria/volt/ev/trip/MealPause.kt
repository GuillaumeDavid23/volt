package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.charge.PassingTimes
import fr.hexoria.volt.ev.refuel.LocalTime
import kotlin.math.abs

/**
 * A place to stop and eat, without charging. The road through it is not built yet: [detourS] is estimated.
 *
 * @param at when the car gets there.
 */
data class MealPause(
    val stop: MealStop,
    val lat: Double,
    val lon: Double,
    val routeKm: Double,
    val at: LocalTime,
    val detourS: Double,
)

/**
 * « S'arrêter manger » on a trip whose charges leave no meal, or that needs none: any car, whatever it runs on. The
 * places are those known next to the fast chargers, shopping areas and motorway services, wherever the car charges.
 */
object MealPauses {
    /** Shorter, one eats before leaving or once there. */
    const val MIN_DRIVE_S = 2 * 3600.0

    private const val OFFERED = 3
    private const val APART_KM = 10.0
    private const val UNKNOWN_MIN = 15.0
    private const val S_PER_MIN = 60.0

    /**
     * Up to three places for [meal], the best first and apart from each other. The brand wished comes first when it
     * is on the way, then the rest.
     *
     * @param stops the charges of the trip, whose time counts.
     */
    fun along(
        route: List<RouteSegment>,
        stations: List<StationOnRoute>,
        stops: List<ChargeStop>,
        prefs: PlannerPreferences,
        meal: Meal,
    ): List<MealPause> {
        val times = PassingTimes(route, stops, prefs)
        val near = stations.filter { it.detourS(prefs.detourSpeedKmh) <= MealBreak.MAX_EXTRA_S && !it.accessToConfirm }
        val found = prefs.meal.choices.flatMap { wanted ->
            near.mapNotNull { on ->
                val at = times.at(on.routeKm) ?: return@mapNotNull null
                val stop = MealBreak.eating(on, meal, at, prefs, wanted) ?: return@mapNotNull null
                val (lat, lon) = stop.place.position(on.station.lat, on.station.lon)
                MealPause(stop, lat, lon, on.routeKm, at, on.detourS(prefs.detourSpeedKmh))
            }.sortedBy { cost(it, prefs.meal.times.of(meal)) }
        }
        return found.fold(emptyList()) { kept, p ->
            if (kept.size == OFFERED || kept.any { abs(it.routeKm - p.routeKm) < APART_KM }) kept else kept + p
        }
    }

    private fun cost(p: MealPause, ideal: Int): Double =
        abs(p.at.minute - ideal) + p.detourS / S_PER_MIN + if (p.stop.open) 0.0 else UNKNOWN_MIN
}

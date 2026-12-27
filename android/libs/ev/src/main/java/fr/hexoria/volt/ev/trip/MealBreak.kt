package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.charge.FoodPlace
import fr.hexoria.volt.ev.charge.PassingTimes
import kotlin.math.abs
import kotlin.math.max

/**
 * A meal of the day, in minutes after midnight.
 *
 * @param from [until] when a stop to eat makes sense, best at [ideal].
 * @param leaveBy leaving later, the driver has eaten or eats before leaving.
 * @param arriveAfter arriving earlier, the driver eats there.
 */
enum class Meal(val from: Int, val until: Int, val ideal: Int, val leaveBy: Int, val arriveAfter: Int) {
    LUNCH(11 * 60 + 30, 14 * 60, 12 * 60 + 30, 12 * 60 + 45, 13 * 60 + 15),
    DINNER(18 * 60 + 45, 21 * 60 + 15, 19 * 60 + 45, 20 * 60, 20 * 60 + 15),
}

/** A charge that is also the [meal], at [place]. [open]: its declared hours say so; false when they are unknown. */
data class MealStop(val meal: Meal, val place: FoodPlace, val open: Boolean) {
    /** Time on site, plugging in included: the car charges meanwhile, the two are never added. */
    val stayS: Double get() = ACCESS_S + place.kind.minutes * S_PER_MIN

    private companion object {
        /** Parking, plugging in and walking there and back. */
        const val ACCESS_S = 5 * 60.0
        const val S_PER_MIN = 60.0
    }
}

/** « Manger pendant la recharge » : when to ask, and which charge of the trip is the meal. */
object MealBreak {
    /** A meal never costs more than this on top of the time spent eating. VoltNav's choice. */
    const val MAX_EXTRA_S = 15 * 60.0

    /** Chargers tried for one meal: each costs a planner run. */
    private const val TRIED = 6
    private const val PER_BUCKET = 2
    private const val BUCKET_KM = 10.0

    /** An unknown opening counts as this many minutes away from the best time. */
    private const val UNKNOWN_MIN = 15.0
    private const val S_PER_MIN = 60.0
    private const val DAY = 24 * 60

    /**
     * The meals a trip of [durationS] seconds, charges included, runs over when it leaves at [departureMinuteOfDay].
     * Empty: nothing to ask. In the order of the trip.
     */
    @JvmStatic
    fun meals(departureMinuteOfDay: Int, durationS: Double): List<Meal> {
        val end = departureMinuteOfDay + durationS / S_PER_MIN
        return (0..1).flatMap { day -> Meal.entries.map { it to day * DAY } }
            .filter { (m, day) -> departureMinuteOfDay <= day + m.leaveBy && end >= day + m.arriveAfter }
            .map { it.first }
            .distinct()
    }

    /**
     * [plan] with a charge to eat at for each meal it runs over, when the driver wants to eat
     * ([PlannerPreferences.mealKinds]): one it already has, else the charger that costs the least
     * within [MAX_EXTRA_S]. A meal without any is in [ChargePlan.missedMeals]. Never adds a charge to a trip that
     * needs none.
     *
     * @param replan plans again with other preferences.
     */
    internal fun applied(
        plan: ChargePlan,
        route: List<RouteSegment>,
        candidates: List<StationOnRoute>,
        prefs: PlannerPreferences,
        replan: (PlannerPreferences) -> ChargePlan,
    ): ChargePlan {
        val departure = prefs.departure?.takeIf { prefs.food != null && prefs.mealKinds.isNotEmpty() } ?: return plan
        if (!plan.feasible || plan.stops.isEmpty()) return plan
        val search = Search(route, candidates, prefs, replan)
        val missed = LinkedHashSet<Meal>()
        val withMeals = meals(departure.minute, plan.totalTimeS).fold(plan) { p, meal ->
            search.eatingAt(p, meal) ?: p.also { missed += meal }
        }
        return withMeals.copy(missedMeals = missed)
    }

    /**
     * [stops] of a trip under way or resumed, none added: the best one for each meal time still ahead, when the
     * driver wants to eat.
     */
    fun during(stops: List<ChargeStop>, route: List<RouteSegment>, prefs: PlannerPreferences): List<ChargeStop> {
        if (prefs.departure == null || prefs.mealKinds.isEmpty()) return stops
        val search = Search(route, emptyList(), prefs) { error("Nothing is planned again") }
        val plan = ChargePlan(true, stops, 0.0, 0.0, 0.0)
        return Meal.entries.fold(plan) { p, meal -> search.planned(p, meal) ?: p }.stops
    }

    /** [stop] with a meal: the longer of the two times, never their sum. */
    fun eatingAt(stop: ChargeStop, meal: MealStop?): ChargeStop =
        if (meal == null) stop else stop.copy(meal = meal, chargeTimeS = max(stop.chargeTimeS, meal.stayS))

    private class Search(
        private val route: List<RouteSegment>,
        private val candidates: List<StationOnRoute>,
        private val prefs: PlannerPreferences,
        private val replan: (PlannerPreferences) -> ChargePlan,
    ) {
        fun eatingAt(plan: ChargePlan, meal: Meal): ChargePlan? = planned(plan, meal)
            ?: tried(plan, meal).mapNotNull { through(plan, it.on, meal) }.minByOrNull { it.second }?.first

        /** [plan] eating at a charge it already has; null when none suits. */
        fun planned(plan: ChargePlan, meal: Meal): ChargePlan? {
            val times = PassingTimes(route, plan.stops, prefs)
            return plan.stops.filter { it.meal == null }
                .mapNotNull { option(it.stationOnRoute, meal, times) }
                .minByOrNull { it.minutesOff }
                ?.let { marked(plan, it) }
        }

        /** [plan] made again with a charge at [on] to eat there, and what it costs in seconds; null when too much. */
        private fun through(plan: ChargePlan, on: StationOnRoute, meal: Meal): Pair<ChargePlan, Double>? {
            val eaten = plan.stops.filter { it.meal != null }.associate { it.stationOnRoute.station.id to it.meal }
            val next = replan(prefs.copy(pinnedStationIds = prefs.pinnedStationIds + eaten.keys + on.station.id))
            if (!next.feasible || next.pinnedDropped != plan.pinnedDropped) return null
            val same = with(next, next.stops.map { eatingAt(it, eaten[it.stationOnRoute.station.id]) })
            val ids = same.stops.map { it.stationOnRoute.station.id }
            val extraS = same.totalTimeS - plan.totalTimeS
            if (on.station.id !in ids || !ids.containsAll(eaten.keys) || extraS > MAX_EXTRA_S) return null
            // Judged at the time this plan really gets there.
            val option = option(on, meal, PassingTimes(route, same.stops, prefs)) ?: return null
            return marked(same, option) to extraS + option.minutesOff * S_PER_MIN / 2
        }

        /** The best few to try, spread along the road rather than all in the same shopping area. */
        private fun tried(plan: ChargePlan, meal: Meal): List<Option> {
            val times = PassingTimes(route, plan.stops, prefs)
            val taken = plan.stops.map { it.stationOnRoute.station.id }.toSet()
            val found = candidates
                .filter { it.station.id !in taken && it.station.maxPowerKw >= prefs.minStationPowerKw }
                .filter { it.station.availability != Availability.OUT_OF_SERVICE }
                .filterNot { prefs.choice.isAvoided(it.station.network) || times.closed(it) }
                .mapNotNull { option(it, meal, times) }
                .sortedBy { it.minutesOff + it.on.detourS(prefs.detourSpeedKmh) / S_PER_MIN }
            return found.groupBy { (it.on.routeKm / BUCKET_KM).toInt() }.values
                .flatMap { it.take(PER_BUCKET) }
                .take(TRIED)
        }

        private fun option(on: StationOnRoute, meal: Meal, times: PassingTimes): Option? {
            val at = times.at(on.routeKm)?.takeIf { it.minute in meal.from..meal.until } ?: return null
            val places = prefs.food?.near(on.station.id).orEmpty()
                .filter { it.kind in prefs.mealKinds && it.isOpen(at) != false }
                .sortedBy { it.isOpen(at) == null }
            val first = places.firstOrNull() ?: return null
            val unknown = if (first.isOpen(at) == null) UNKNOWN_MIN else 0.0
            return Option(on, MealStop(meal, first, first.isOpen(at) == true), abs(at.minute - meal.ideal) + unknown)
        }

        private fun marked(plan: ChargePlan, option: Option): ChargePlan = with(
            plan,
            plan.stops.map { s ->
                if (s.stationOnRoute.station.id == option.on.station.id) eatingAt(s, option.stop) else s
            },
        )

        private fun with(plan: ChargePlan, stops: List<ChargeStop>): ChargePlan {
            val timed = PassingTimes(route, stops, prefs).timed()
            return plan.copy(stops = timed, chargeTimeS = timed.sumOf { it.chargeTimeS })
        }

        private fun eatingAt(stop: ChargeStop, meal: MealStop?) = MealBreak.eatingAt(stop, meal)
    }

    /** A charger to eat at, [minutesOff] the best time for the meal. */
    private class Option(val on: StationOnRoute, val stop: MealStop, val minutesOff: Double)
}

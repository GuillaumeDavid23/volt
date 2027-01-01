package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.charge.FoodPlace
import fr.hexoria.volt.ev.charge.MealKind
import fr.hexoria.volt.ev.charge.PassingTimes
import fr.hexoria.volt.ev.refuel.LocalTime
import kotlin.math.abs
import kotlin.math.max

/** A meal of the day, [usual] being the hour VoltNav takes until the driver sets theirs ([MealTimes]). */
enum class Meal(val usual: Int) { LUNCH(12 * 60 + 30), DINNER(19 * 60 + 45) }

/** When the driver eats, in minutes after midnight. */
data class MealTimes(val lunch: Int = Meal.LUNCH.usual, val dinner: Int = Meal.DINNER.usual) {
    fun of(meal: Meal): Int = if (meal == Meal.LUNCH) lunch else dinner

    /** A stop to eat makes sense within this. */
    fun window(meal: Meal): IntRange = of(meal) - BEFORE..of(meal) + AFTER

    /** The trip runs over the meal: left later, the driver has eaten; there earlier, they eat there. */
    internal fun runsOver(meal: Meal, leaves: Int, arrives: Double): Boolean =
        leaves <= of(meal) + LEFT_AFTER && arrives >= of(meal) + THERE_BY

    private companion object {
        const val BEFORE = 60
        const val AFTER = 90
        const val LEFT_AFTER = 15
        const val THERE_BY = 45
    }
}

/**
 * What the driver wants to eat: something of [kinds], at one of [brands] when a charge allows it without a long
 * detour. Nothing at all when [kinds] is empty: [brands] then only weigh on the choice of chargers.
 */
data class MealWish(
    val kinds: Set<MealKind> = emptySet(),
    val brands: Set<String> = emptySet(),
    val times: MealTimes = MealTimes(),
) {
    /** From the most wanted to the least: the brands alone, then anything of the kinds. */
    internal val choices: List<(FoodPlace) -> Boolean>
        get() = listOfNotNull(
            { p: FoodPlace -> p.kind in kinds && p.name in brands }.takeIf { brands.isNotEmpty() },
            { p: FoodPlace -> p.kind in kinds },
        )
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
    @JvmOverloads
    fun meals(departureMinuteOfDay: Int, durationS: Double, times: MealTimes = MealTimes()): List<Meal> {
        val end = departureMinuteOfDay + durationS / S_PER_MIN
        return (0..1).flatMap { day -> Meal.entries.map { it to day * DAY } }
            .filter { (meal, day) -> times.runsOver(meal, departureMinuteOfDay - day, end - day) }
            .map { it.first }
            .distinct()
    }

    /**
     * [plan] with a charge to eat at for each meal it runs over, when the driver wants to eat
     * ([PlannerPreferences.meal]): one it already has, else the charger that costs the least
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
        val departure = prefs.departure?.takeIf { prefs.food != null && prefs.meal.kinds.isNotEmpty() } ?: return plan
        if (!plan.feasible || plan.stops.isEmpty()) return plan
        val search = Search(route, candidates, prefs, replan)
        val missed = LinkedHashSet<Meal>()
        val withMeals = meals(departure.minute, plan.totalTimeS, prefs.meal.times).fold(plan) { p, meal ->
            search.eatingAt(p, meal) ?: p.also { missed += meal }
        }
        return withMeals.copy(missedMeals = missed)
    }

    /**
     * [stops] of a trip under way or resumed, none added: the best one for each meal time still ahead, when the
     * driver wants to eat.
     */
    fun during(stops: List<ChargeStop>, route: List<RouteSegment>, prefs: PlannerPreferences): List<ChargeStop> {
        if (prefs.departure == null || prefs.meal.kinds.isEmpty()) return stops
        val search = Search(route, emptyList(), prefs) { error("Nothing is planned again") }
        val plan = ChargePlan(true, stops, 0.0, 0.0, 0.0)
        return Meal.entries.fold(plan) { p, meal -> search.planned(p, meal) ?: p }.stops
    }

    /** [stop] with a meal: the longer of the two times, never their sum. */
    fun eatingAt(stop: ChargeStop, meal: MealStop?): ChargeStop =
        if (meal == null) stop else stop.copy(meal = meal, chargeTimeS = max(stop.chargeTimeS, meal.stayS))

    /** Where to eat next to [on] when the car is there [at]; null when it is not the time, or nothing suits. */
    internal fun eating(
        on: StationOnRoute,
        meal: Meal,
        at: LocalTime,
        prefs: PlannerPreferences,
        wanted: (FoodPlace) -> Boolean,
    ): MealStop? {
        if (at.minute !in prefs.meal.times.window(meal)) return null
        val places = prefs.food?.near(on.station.id).orEmpty().filter { wanted(it) && it.isOpen(at) != false }
        val place = places.firstOrNull { it.isOpen(at) == true } ?: places.firstOrNull() ?: return null
        return MealStop(meal, place, place.isOpen(at) == true)
    }

    private class Search(
        private val route: List<RouteSegment>,
        private val candidates: List<StationOnRoute>,
        private val prefs: PlannerPreferences,
        private val replan: (PlannerPreferences) -> ChargePlan,
    ) {
        fun eatingAt(plan: ChargePlan, meal: Meal): ChargePlan? = prefs.meal.choices.firstNotNullOfOrNull { wanted ->
            planned(plan, meal, wanted) ?: tried(plan, meal, wanted)
                .mapNotNull { through(plan, it.on, meal, wanted) }.minByOrNull { it.second }?.first
        }

        /** [plan] eating at a charge it already has; null when none suits. */
        fun planned(plan: ChargePlan, meal: Meal): ChargePlan? =
            prefs.meal.choices.firstNotNullOfOrNull { planned(plan, meal, it) }

        private fun planned(plan: ChargePlan, meal: Meal, wanted: (FoodPlace) -> Boolean): ChargePlan? {
            val times = PassingTimes(route, plan.stops, prefs)
            return plan.stops.filter { it.meal == null }
                .mapNotNull { option(it.stationOnRoute, meal, times, wanted) }
                .minByOrNull { it.minutesOff }
                ?.let { marked(plan, it) }
        }

        /** [plan] made again with a charge at [on] to eat there, and what it costs in seconds; null when too much. */
        private fun through(
            plan: ChargePlan,
            on: StationOnRoute,
            meal: Meal,
            wanted: (FoodPlace) -> Boolean,
        ): Pair<ChargePlan, Double>? {
            val eaten = plan.stops.filter { it.meal != null }.associate { it.stationOnRoute.station.id to it.meal }
            val next = replan(prefs.copy(pinnedStationIds = prefs.pinnedStationIds + eaten.keys + on.station.id))
            if (!next.feasible || next.pinnedDropped != plan.pinnedDropped) return null
            val same = with(next, next.stops.map { eatingAt(it, eaten[it.stationOnRoute.station.id]) })
            val ids = same.stops.map { it.stationOnRoute.station.id }
            val extraS = same.totalTimeS - plan.totalTimeS
            if (on.station.id !in ids || !ids.containsAll(eaten.keys) || extraS > MAX_EXTRA_S) return null
            // Judged at the time this plan really gets there.
            val option = option(on, meal, PassingTimes(route, same.stops, prefs), wanted) ?: return null
            return marked(same, option) to extraS + option.minutesOff * S_PER_MIN / 2
        }

        /** The best few to try, spread along the road rather than all in the same shopping area. */
        private fun tried(plan: ChargePlan, meal: Meal, wanted: (FoodPlace) -> Boolean): List<Option> {
            val times = PassingTimes(route, plan.stops, prefs)
            val taken = plan.stops.map { it.stationOnRoute.station.id }.toSet()
            val found = candidates
                .filter { it.station.id !in taken && it.station.maxPowerKw >= prefs.minStationPowerKw }
                .filter { it.station.availability != Availability.OUT_OF_SERVICE }
                .filterNot { prefs.choice.isAvoided(it.station.network) || times.closed(it) }
                .mapNotNull { option(it, meal, times, wanted) }
                .sortedBy { it.minutesOff + it.on.detourS(prefs.detourSpeedKmh) / S_PER_MIN }
            return found.groupBy { (it.on.routeKm / BUCKET_KM).toInt() }.values
                .flatMap { it.take(PER_BUCKET) }
                .take(TRIED)
        }

        private fun option(
            on: StationOnRoute,
            meal: Meal,
            times: PassingTimes,
            wanted: (FoodPlace) -> Boolean,
        ): Option? {
            val at = times.at(on.routeKm) ?: return null
            val stop = eating(on, meal, at, prefs, wanted) ?: return null
            val unknown = if (stop.open) 0.0 else UNKNOWN_MIN
            return Option(on, stop, abs(at.minute - prefs.meal.times.of(meal)) + unknown)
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

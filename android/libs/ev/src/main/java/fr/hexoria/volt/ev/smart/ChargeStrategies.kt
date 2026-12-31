package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.cost.Money
import kotlin.math.roundToInt

/** A way to charge on one route. */
enum class ChargeWay {
    /** The driver's settings: the plan every screen shows. */
    PLANNED,

    /** Shortest trip: strong chargers and short charges, as many stops as it takes. */
    QUICKEST,

    /** Longer charges, fewer times. */
    FEWER_STOPS,

    /** The lowest bill, within the driver's reserves. */
    CHEAPEST,

    /** Chargers by the road only. */
    NO_DETOUR,

    /** Arrives lower because the driver can plug in there: only when asked for. */
    CHARGE_THERE,
}

/** The same route charged another way. */
data class ChargeOption(val way: ChargeWay, val studied: StudiedPlan, val headline: Headline) {
    val stationIds: List<String> get() = studied.plan.stops.map { it.stationOnRoute.station.id }
}

/**
 * Compares ways to charge on one route with the planner of the trip: same car, level, weather, chargers and reserves,
 * only the wishes change. Every plan is validated like the shown one; none ever arrives under the driver's reserve,
 * except [ChargeWay.CHARGE_THERE], which the driver asks for.
 */
class ChargeStrategies(private val study: ElectricStudy) {
    /**
     * The ways worth proposing beside [planned], best first, at most [MAX_OPTIONS]. Empty when the trip needs no
     * charge, and when no other way brings anything real.
     *
     * @param chargeAtDestination the driver said a charger waits at the destination.
     */
    fun compare(
        road: RoadChoice,
        planned: StudiedPlan,
        chargeAtDestination: Boolean = false,
        wanted: () -> Boolean = { true },
    ): List<ChargeOption> {
        if (!planned.plan.feasible || planned.plan.stops.isEmpty()) return emptyList()
        val seen = mutableSetOf(signature(planned.plan))
        // Stop before planning the next strategy once the cards are full or the driver picked another route.
        return ways(chargeAtDestination).asSequence().takeWhile { wanted() }.mapNotNull { way ->
            val studied = study.study(road, with = wishes(way))
            val usable = studied.figures.feasible || (way == ChargeWay.CHARGE_THERE && studied.plan.feasible)
            val headline = Headline.of(studied.figures, planned.figures)
            ChargeOption(way, studied, headline)
                .takeIf { usable && seen.add(signature(studied.plan)) && brings(way, it, planned) }
        }.take(MAX_OPTIONS).toList()
    }

    private fun ways(chargeAtDestination: Boolean) =
        ChargeWay.entries.filter { it != ChargeWay.PLANNED && (it != ChargeWay.CHARGE_THERE || chargeAtDestination) }

    internal fun wishes(way: ChargeWay): PlannerPreferences {
        val base = study.prefs
        // A way that promises time, money or no detour keeps that promise rather than the preferred chargers.
        val free = base.choice.copy(favouriteStations = emptyMap())
        return when (way) {
            ChargeWay.PLANNED -> base

            ChargeWay.QUICKEST -> base.copy(extraStopPenaltyS = 0.0, choice = free.copy(secondsPerEuro = 0.0))

            ChargeWay.FEWER_STOPS -> base.copy(extraStopPenaltyS = FEWER_STOPS_S)

            ChargeWay.CHEAPEST -> base.copy(
                extraStopPenaltyS = CHEAP_STOP_S,
                choice = free.copy(secondsPerEuro = TripStyle.ECONOMY.secondsPerEuro),
            )

            ChargeWay.NO_DETOUR -> base.copy(choice = free.copy(maxDetourMin = NO_DETOUR_MIN))

            ChargeWay.CHARGE_THERE -> base.copy(
                arrivalMinSocPercent = minOf(base.arrivalMinSocPercent, base.stationMinSocPercent),
                strictArrivalReserve = false,
            )
        }
    }

    /** What the way promises must be there: a « cheaper » plan is cheaper for sure, a « quicker » one by minutes. */
    private fun brings(way: ChargeWay, option: ChargeOption, planned: StudiedPlan): Boolean {
        val mine = option.studied.figures
        val its = planned.figures
        val fasterMin = ((its.totalS - mine.totalS) / S_PER_MIN).roundToInt()
        return when (way) {
            ChargeWay.PLANNED -> false

            ChargeWay.QUICKEST -> fasterMin >= Headline.WORTH_MINUTES

            ChargeWay.FEWER_STOPS -> mine.stopCount < its.stopCount

            ChargeWay.CHEAPEST -> mine.money.savedOn(its.money)?.isReal() == true && spendsLess(mine, its)

            ChargeWay.NO_DETOUR -> detourKm(option.studied.plan) + WORTH_DETOUR_KM <= detourKm(planned.plan) &&
                fasterMin > -MAX_NO_DETOUR_LOSS_MIN

            ChargeWay.CHARGE_THERE -> fasterMin >= Headline.WORTH_MINUTES || mine.stopCount < its.stopCount
        }
    }

    /** Cheaper on the whole, not by leaving the bill for later: what is paid on the way falls too. */
    private fun spendsLess(mine: RouteFigures, its: RouteFigures): Boolean {
        val a = mine.money.paidOnTheWay as? Money.Known ?: return false
        val b = its.money.paidOnTheWay as? Money.Known ?: return false
        return a.eur < b.eur
    }

    private fun detourKm(plan: ChargePlan) = plan.stops.sumOf { it.stationOnRoute.detourKm }

    /** Two plans with the same chargers and charges within a few points are the same plan. */
    private fun signature(plan: ChargePlan) =
        plan.stops.map { it.stationOnRoute.station.id to (it.departureSocPercent / SAME_POINTS).roundToInt() }

    companion object {
        const val MAX_OPTIONS = 3
        private const val S_PER_MIN = 60.0
        private const val FEWER_STOPS_S = 45 * S_PER_MIN
        private const val CHEAP_STOP_S = 5 * S_PER_MIN
        private const val NO_DETOUR_MIN = 2.0
        private const val WORTH_DETOUR_KM = 2.0
        private const val MAX_NO_DETOUR_LOSS_MIN = 15
        private const val SAME_POINTS = 5.0
    }
}

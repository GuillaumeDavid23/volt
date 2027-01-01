package fr.hexoria.volt.ev.smart

import kotlin.math.abs

/**
 * « Be there before 08:30 »: the departure to ask for, trip after trip. A trip depends on its departure (weather,
 * charger hours, closed streets), so each answer of the planner may move it; the search ends after [MAX_PASSES].
 *
 * @param marginS kept before [targetMs] for what nobody can foresee.
 */
class ArriveBy(val targetMs: Long, private val marginS: Double = DepartureStudy.MARGIN_S) {
    sealed interface Step {
        /** Plan the trip again for this departure. */
        data class Leave(val departMs: Long) : Step

        /** The trip shown arrives in time. */
        data object Kept : Step

        /** Leaving now arrives after the target, margin included or not: [arriveMs] is said, nothing is promised. */
        data class TooLate(val arriveMs: Long) : Step
    }

    private var passes = 0

    /** What to do of the trip shown, which leaves at [departMs] and lasts [totalS]. */
    fun next(departMs: Long, totalS: Double, nowMs: Long): Step {
        val arrive = departMs + (totalS * MS).toLong()
        val wanted = targetMs - ((marginS + totalS) * MS).toLong()
        val inTime = arrive <= targetMs
        return when {
            wanted <= nowMs && departMs <= nowMs + SAME_MS -> if (inTime) Step.Kept else Step.TooLate(arrive)
            inTime && (abs(wanted - departMs) <= SAME_MS || passes >= MAX_PASSES) -> Step.Kept
            passes >= MAX_PASSES -> Step.TooLate(arrive)
            else -> Step.Leave(maxOf(wanted, nowMs)).also { passes++ }
        }
    }

    companion object {
        const val MAX_PASSES = 3

        /** Departures this close are the same one: the trip is not worked out again for them. */
        private const val SAME_MS = 5 * 60_000L
        private const val MS = 1000.0
    }
}

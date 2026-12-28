package fr.hexoria.volt.ev.trip

/** What VoltNav asks before a long trip, one at a time. */
enum class TripQuestion { LEVEL, DEPARTURE, ARRIVAL, AFTER, MEAL }

/** The few questions before a long trip: which one comes next, from what is already known. */
object TripQuestions {
    /** Driving time from which a trip is long, shorter when it has a charge to plan. VoltNav's choice. */
    const val LONG_S = 2 * 3600.0
    const val LONG_WITH_CHARGE_S = 3600.0

    /** Beyond, a preparation is a form; what is left stays on the sheet. */
    const val MOST = 4

    /** A plan not ready yet may take this much longer than the drive: enough to know that no meal is on the way. */
    private const val WITH_CHARGES = 1.6

    /**
     * @param charges charges planned, 0 while they are not known.
     * @param levelMissing no recent battery or fuel level.
     * @param working the plan is still being made.
     * @param departureKnown the driver chose a departure time already.
     * @param leaveMinute departure, in minutes after midnight; null when no meal can be proposed.
     * @param mealAsked the plan runs over a meal nobody answered about.
     * @param arrivalAsked charging at the destination would change the plan, or the way back.
     * @param arrivalPending the plan being made has yet to tell [arrivalAsked].
     * @param afterAsked no charger there, and what the car does then was not said.
     */
    data class Trip(
        val driveS: Double,
        val charges: Int = 0,
        val levelMissing: Boolean = false,
        val working: Boolean = false,
        val departureKnown: Boolean = false,
        val leaveMinute: Int? = null,
        val mealAsked: Boolean = false,
        val arrivalAsked: Boolean = false,
        val arrivalPending: Boolean = false,
        val afterAsked: Boolean = false,
    )

    sealed interface Step {
        data class Ask(val question: TripQuestion) : Step

        /** The next question depends on the plan being made. */
        data object Wait : Step

        data object Done : Step
    }

    fun isLong(trip: Trip): Boolean = trip.driveS >= if (trip.charges > 0) LONG_WITH_CHARGE_S else LONG_S

    /** The first question of [trip] that is not [done], answered or passed. */
    fun next(trip: Trip, done: Set<TripQuestion>): Step {
        if (done.size >= MOST) return Step.Done
        val question = TripQuestion.entries.firstOrNull { it !in done && asks(trip, it) }
        val meal = TripQuestion.MEAL !in done && mealPossible(trip)
        val waits = trip.working && (meal || (trip.arrivalPending && TripQuestion.ARRIVAL !in done))
        return when {
            question != null -> Step.Ask(question)
            waits -> Step.Wait
            else -> Step.Done
        }
    }

    private fun asks(trip: Trip, question: TripQuestion): Boolean = when (question) {
        TripQuestion.LEVEL -> trip.levelMissing

        TripQuestion.DEPARTURE -> !trip.departureKnown

        // What an unfinished plan says is that of the trip before the last answer.
        TripQuestion.MEAL -> trip.mealAsked && !trip.working

        TripQuestion.ARRIVAL -> trip.arrivalAsked

        TripQuestion.AFTER -> trip.afterAsked
    }

    private fun mealPossible(trip: Trip): Boolean =
        trip.leaveMinute != null && MealBreak.meals(trip.leaveMinute, trip.driveS * WITH_CHARGES).isNotEmpty()
}

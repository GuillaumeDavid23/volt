package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.trip.TripQuestion.ARRIVAL
import fr.hexoria.volt.ev.trip.TripQuestion.DEPARTURE
import fr.hexoria.volt.ev.trip.TripQuestion.LEVEL
import fr.hexoria.volt.ev.trip.TripQuestion.MEAL
import fr.hexoria.volt.ev.trip.TripQuestions.Step
import fr.hexoria.volt.ev.trip.TripQuestions.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripQuestionsTest {
    private val h = 3600.0
    private val morning = 9 * 60

    private fun next(trip: Trip, vararg done: TripQuestion) = TripQuestions.next(trip, done.toSet())

    @Test
    fun aTripIsLongFromTwoHoursOrFromOneWithACharge() {
        assertFalse(TripQuestions.isLong(Trip(1.9 * h)))
        assertTrue(TripQuestions.isLong(Trip(2 * h)))
        assertTrue(TripQuestions.isLong(Trip(1 * h, charges = 1)))
        assertFalse(TripQuestions.isLong(Trip(0.5 * h, charges = 1)))
    }

    @Test
    fun everythingUnknownIsAskedInOrder() {
        val trip = Trip(5 * h, levelMissing = true, leaveMinute = morning, mealAsked = true, arrivalAsked = true)
        val asked = generateSequence(emptyList<TripQuestion>()) { done ->
            (TripQuestions.next(trip, done.toSet()) as? Step.Ask)?.let { done + it.question }
        }.last()
        assertEquals(listOf(LEVEL, DEPARTURE, MEAL, ARRIVAL), asked)
    }

    @Test
    fun whatIsKnownIsNotAsked() {
        assertEquals(Step.Ask(DEPARTURE), next(Trip(3 * h)))
        assertEquals(Step.Done, next(Trip(3 * h, departureKnown = true)))
        assertEquals(Step.Done, next(Trip(3 * h), DEPARTURE))
    }

    @Test
    fun theMealWaitsForThePlanOnlyWhenOneIsOnTheWay() {
        val working = Trip(5 * h, working = true, leaveMinute = morning, mealAsked = true)
        assertEquals(Step.Wait, next(working, DEPARTURE))
        assertEquals(Step.Ask(MEAL), next(working.copy(working = false), DEPARTURE))
        assertEquals(Step.Done, next(working, DEPARTURE, MEAL))
        // Leaving at 14:00 for two hours and a half: no meal, nothing to wait for.
        assertEquals(Step.Done, next(Trip(2.5 * h, working = true, leaveMinute = 14 * 60), DEPARTURE))
        assertEquals(Step.Done, next(working.copy(leaveMinute = null), DEPARTURE))
    }

    @Test
    fun theDestinationIsAskedWhileThePlanIsMade() {
        val trip = Trip(5 * h, working = true, leaveMinute = morning, arrivalAsked = true)
        assertEquals(Step.Ask(ARRIVAL), next(trip, DEPARTURE))
    }
}

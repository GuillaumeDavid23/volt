package fr.hexoria.volt.ev.feedback

import fr.hexoria.volt.ev.feedback.TripPromptPolicy.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripPromptPolicyTest {
    private val day = 86_400_000L
    private val now = 100 * day
    private val trip = 20 * 60_000L

    private fun ask(s: State, guided: Long = trip, recalc: Int = 0, markers: Int = 0) =
        TripPromptPolicy.shouldAsk(s, now, guided, recalc, markers)

    @Test
    fun firstTripThenEveryFewDays() {
        assertTrue(ask(State()))
        assertFalse(ask(State(now - 2 * day)))
        assertTrue(ask(State(now - 4 * day)))
        assertFalse(ask(State(), guided = 60_000))
    }

    @Test
    fun aTroubledTripIsAskedSoonerButNotTwiceADay() {
        assertTrue(ask(State(now - 2 * day), recalc = 5))
        assertFalse(ask(State(now - day / 2), recalc = 5))
        assertTrue(ask(State(now - 1), guided = 0, markers = 1))
    }

    @Test
    fun silenceSpacesTheQuestions() {
        var s = State()
        repeat(6) { s = TripPromptPolicy.asked(s, now - 12 * day, answered = false) }
        assertFalse(ask(s))
        assertFalse(ask(s, recalc = 9))
        assertEquals(0, TripPromptPolicy.asked(s, now, answered = true).ignored)
    }

    @Test
    fun aClockSetBackDoesNotSilenceForever() = assertTrue(ask(State(now + 400 * day)))
}

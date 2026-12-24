package fr.hexoria.volt.ev.energy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SteadyArrivalTest {
    @Test
    fun wanderAroundHalfAPointNeverChangesTheShownFigure() {
        val s = SteadyArrival()
        val shown = mutableSetOf<Long>()
        // 23.5 ± 0.25: rounded, it would alternate between 23 and 24 every reading.
        for (i in 0..200) {
            val c = 23.5 + 0.25 * kotlin.math.sin(i / 3.0)
            shown += Math.round(s.steady(c, c - 3.0).first)
        }
        assertEquals(1, shown.size)
    }

    @Test
    fun aRealChangePassesAtOnceAndADriftIsFollowed() {
        val s = SteadyArrival()
        s.steady(30.0, 27.0)
        assertEquals(28.5, s.steady(28.5, 25.5).first, 0.0)
        // A slow drift of 0.1 point per reading is followed by steps of at most the dead band.
        var c = 28.5
        repeat(30) {
            c -= 0.1
            val shown = s.steady(c, c - 3).first
            assertTrue(shown - c < SteadyArrival.DEADBAND_POINTS)
        }
    }

    @Test
    fun theLowStateDoesNotFlickerAtTheReserve() {
        val s = SteadyArrival()
        val reserve = 10.0
        val states = (0..100).map { i ->
            val prudent = reserve + 0.2 * kotlin.math.sin(i.toDouble())
            s.steady(prudent + 3, prudent).second < reserve
        }
        assertEquals(1, states.toSet().size)
    }

    @Test
    fun resetTakesTheNextFigureAsIs() {
        val s = SteadyArrival()
        s.steady(20.0, 17.0)
        s.reset()
        assertEquals(20.3, s.steady(20.3, 17.3).first, 0.0)
        assertEquals(17.3, s.steady(20.3, 17.3).second, 0.0)
    }
}

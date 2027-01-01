package fr.hexoria.volt.ev.smart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArriveByTest {
    private val min = 60_000L
    private val target = 600 * min

    @Test
    fun leavesTheMarginBeforeTheTarget() {
        val search = ArriveBy(target)
        assertEquals(ArriveBy.Step.Leave(490 * min), search.next(0, 100 * 60.0, 0))
        assertEquals(ArriveBy.Step.Kept, search.next(490 * min, 100 * 60.0, 0))
    }

    @Test
    fun followsATripThatIsLongerAtThatHour() {
        val search = ArriveBy(target)
        val trip = { depart: Long -> if (depart > 200 * min) 130 * 60.0 else 100 * 60.0 }
        var depart = 0L
        while (true) {
            val step = search.next(depart, trip(depart), 0)
            if (step !is ArriveBy.Step.Leave) break
            depart = step.departMs
        }
        assertEquals(460 * min, depart)
    }

    @Test
    fun aTripThatKeepsChangingEnds() {
        val search = ArriveBy(target)
        var depart = 0L
        var asked = 0
        var last: ArriveBy.Step
        do {
            last = search.next(depart, if (asked % 2 == 0) 60 * 60.0 else 180 * 60.0, 0)
            if (last is ArriveBy.Step.Leave) depart = last.departMs
            asked++
        } while (last is ArriveBy.Step.Leave)
        assertTrue(asked <= ArriveBy.MAX_PASSES + 1)
    }

    @Test
    fun saysItIsTooLateInsteadOfPromising() {
        val now = 550 * min
        assertEquals(ArriveBy.Step.TooLate(650 * min), ArriveBy(target).next(now, 100 * 60.0, now))
        // In time, but inside the margin: leave now.
        assertEquals(ArriveBy.Step.Kept, ArriveBy(target).next(now, 45 * 60.0, now))
    }
}

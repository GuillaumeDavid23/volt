package fr.hexoria.volt.ev.smart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveAdviceTest {
    private val route = LiveProposal(LiveTopic.FASTER_ROUTE, "A29", savedS = 480.0)
    private val min = 60_000L

    @Test
    fun aGainMustLastBeforeItIsTold() {
        val live = LiveAdvice()
        assertNull(live.next(listOf(route), 0))
        assertNull(live.next(listOf(route), min))
        assertEquals(route, live.next(listOf(route), 2 * min))
    }

    @Test
    fun aGainThatComesAndGoesStartsOver() {
        val live = LiveAdvice()
        live.next(listOf(route), 0)
        live.next(emptyList(), min)
        assertNull(live.next(listOf(route), 2 * min))
        assertEquals(route, live.next(listOf(route), 4 * min))
    }

    @Test
    fun aFewSecondsOrCentsDisturbNobody() {
        val live = LiveAdvice()
        val small = LiveProposal(LiveTopic.CHEAPER_ROUTE, "D1", savedS = 60.0, savedEur = 1.0)
        live.next(listOf(small), 0)
        assertNull(live.next(listOf(small), 10 * min))
    }

    @Test
    fun oneQuestionAtATime() {
        val live = LiveAdvice()
        live.next(listOf(route), 0)
        live.asked(2 * min)
        val other = LiveProposal(LiveTopic.BETTER_CHARGER, "station", savedS = 600.0)
        assertNull(live.next(listOf(other), 3 * min))
        assertNull(live.next(listOf(other), 8 * min))
        assertEquals(other, live.next(listOf(other), 12 * min))
    }

    @Test
    fun aRefusalIsRemembered() {
        val live = LiveAdvice()
        live.next(listOf(route), 0)
        live.asked(2 * min)
        live.refused(route, 2 * min)
        assertNull(live.next(listOf(route), 15 * min))
        assertNull(live.next(listOf(route), 60 * min))
        // Twice as good, and much later: a new offer.
        val better = route.copy(savedS = 1000.0)
        assertEquals(better, live.next(listOf(better), 61 * min))
    }

    @Test
    fun anEmergencyDoesNotWait() {
        val live = LiveAdvice()
        live.asked(0)
        val down = LiveProposal(LiveTopic.CHARGER_DOWN, "station")
        assertEquals(down, live.next(listOf(route, down), 1))
        live.refused(down, 1)
        assertNull(live.next(listOf(down), min))
    }

    @Test
    fun theAppKilledDoesNotAskAgain() {
        val live = LiveAdvice()
        live.next(listOf(route), 0)
        live.asked(2 * min)
        live.refused(route, 2 * min)
        val again = LiveAdvice(live.save())
        again.next(listOf(route), 15 * min)
        assertNull(again.next(listOf(route), 30 * min))
        val other = LiveProposal(LiveTopic.BETTER_CHARGER, "s", savedS = 600.0)
        val third = LiveAdvice(live.save())
        third.next(listOf(other), 3 * min)
        assertNull(third.next(listOf(other), 6 * min))
        // A damaged file starts afresh instead of failing.
        assertEquals("", LiveAdvice("no\tX\t\nasked\tfoo\n\n").save())
    }
}

package fr.hexoria.volt.ev.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchThrottleTest {
    private val throttle = SearchThrottle(minLifeMs = 800)

    @Test
    fun noRunningSearchStartsAtOnce() {
        assertEquals(0, throttle.delayBeforeStartMs(1_000))
    }

    @Test
    fun aYoungSearchIsNotReplacedBeforeItsMinimumLife() {
        throttle.onSearchStarted(1_000)
        assertEquals(800, throttle.delayBeforeStartMs(1_000))
        assertEquals(600, throttle.delayBeforeStartMs(1_200))
        assertEquals(0, throttle.delayBeforeStartMs(1_800))
        assertEquals(0, throttle.delayBeforeStartMs(5_000))
    }

    @Test
    fun anEndedSearchNoLongerDelays() {
        throttle.onSearchStarted(1_000)
        throttle.onSearchEnded()
        assertEquals(0, throttle.delayBeforeStartMs(1_100))
    }

    @Test
    fun typingAtFiveLettersPerSecondStillLetsSearchesRun() {
        // Keystrokes every 200 ms: a search started at t = 0 is kept until t = 800, then replaced.
        throttle.onSearchStarted(0)
        val delays = (1..4).map { throttle.delayBeforeStartMs(it * 200L) }
        assertEquals(listOf(600L, 400L, 200L, 0L), delays)
    }

    @Test
    fun aClockGoingBackwardsDoesNotBlock() {
        throttle.onSearchStarted(1_000)
        assertEquals(0, throttle.delayBeforeStartMs(500))
    }

    @Test
    fun resultsOfTheTextTypedSoFarStayWhileTyping() {
        assertTrue(SearchThrottle.resultsFit("boul", "boulangerie"))
        assertTrue(SearchThrottle.resultsFit("boulangerie", "boulangerie"))
        assertTrue(SearchThrottle.resultsFit("Rue  Saint", "rue saint-gilles"))
        assertTrue(SearchThrottle.resultsFit("carrefour ", "carrefour"))
    }

    @Test
    fun resultsAreHiddenAfterADeletionOrAnotherQuery() {
        assertFalse(SearchThrottle.resultsFit("boulan", "boula"))
        assertFalse(SearchThrottle.resultsFit("boulangerie", "pharmacie"))
        assertFalse(SearchThrottle.resultsFit("boulangerie", ""))
        assertFalse(SearchThrottle.resultsFit(null, "boulangerie"))
        assertFalse(SearchThrottle.resultsFit("  ", "boulangerie"))
    }
}

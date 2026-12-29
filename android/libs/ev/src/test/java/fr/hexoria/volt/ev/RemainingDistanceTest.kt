package fr.hexoria.volt.ev

import org.junit.Assert.assertEquals
import org.junit.Test

class RemainingDistanceTest {
    @Test
    fun theCompletionGivesTheDistanceTheDisplayRounds() {
        // 26.9 km route, 41.3 % done: 15.79 km left, displayed « 16 km ».
        assertEquals(26.9 * (1 - 0.413), RemainingDistance.km(16.0, 26.9, 41.3), 1e-9)
    }

    @Test
    fun theEnergyLeftMovesEveryMetreNotEveryKilometre() {
        val left = (0..40).map { i -> RemainingDistance.km(16.0, 26.9, 40.0 + i * 0.05) }
        assertEquals(40, left.zipWithNext().count { (a, b) -> b < a })
    }

    @Test
    fun anotherRouteOrNoLengthKeepsTheDisplayedDistance() {
        assertEquals(16.0, RemainingDistance.km(16.0, null, 41.3), 0.0)
        // A length of another route (40 km left by it, 16 shown): the router's figure wins.
        assertEquals(16.0, RemainingDistance.km(16.0, 80.0, 50.0), 0.0)
        assertEquals(16.0, RemainingDistance.km(16.0, 26.9, Double.NaN), 0.0)
    }

    /** Rebuilt 5 km after the start, the route of 209 km shows a percentage of the whole trip: 5 km too few left. */
    @Test
    fun aRouteRebuiltOnTheWayDoesNotSwing() {
        val passed = 5.0
        val length = 209.0
        val left = (0..600).map { i ->
            val driven = i / 100.0
            val shown = Math.round(length - driven).toDouble()
            val percent = 100 * (passed + driven) / (passed + length)
            RemainingDistance.km(shown, length, percent, driven) to RemainingDistance.km(shown, length, percent)
        }
        left.forEachIndexed { i, (precise, _) -> assertEquals(length - i / 100.0, precise, 1e-9) }
        // Without the distance driven, never more than the rounding of the display.
        left.forEachIndexed { i, (_, fallback) -> assertEquals(length - i / 100.0, fallback, 0.6) }
    }
}

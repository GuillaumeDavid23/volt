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
}

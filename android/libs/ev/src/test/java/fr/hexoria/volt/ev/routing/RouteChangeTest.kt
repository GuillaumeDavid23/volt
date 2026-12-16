package fr.hexoria.volt.ev.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteChangeTest {
    private val start = RouteStop(49.89, 2.30, intermediate = false)
    private val finish = RouteStop(50.95, 1.86, intermediate = false)
    private fun stop(lat: Double) = RouteStop(lat, 2.0, intermediate = true)

    private fun snapshot(timeS: Double, tollM: Double = 0.0, kwh: Double? = 20.0) =
        RouteSnapshot(listOf(start, finish), 100_000.0, timeS, tollM, kwh)

    @Test
    fun findsTheAddedStopAndKeepsTheOrder() {
        val a = stop(50.1)
        val b = stop(50.5)
        assertEquals(listOf(1), RouteChange.addedStops(listOf(start, finish), listOf(start, a, finish)))
        assertEquals(listOf(2), RouteChange.addedStops(listOf(start, a, finish), listOf(start, a, b, finish)))
        assertEquals(
            listOf(1, 3),
            RouteChange.addedStops(listOf(start, a, finish), listOf(start, b, a, stop(50.7), finish)),
        )
    }

    @Test
    fun unrelatedRoutesAreNotComparedAsAnAddedStop() {
        val a = stop(50.1)
        assertNull("new finish", RouteChange.addedStops(listOf(start, finish), listOf(start, a, stop(51.0))))
        assertNull("no new stop", RouteChange.addedStops(listOf(start, a, finish), listOf(start, a, finish)))
        assertNull("stop removed", RouteChange.addedStops(listOf(start, a, finish), listOf(start, stop(50.2), finish)))
        assertNull(RouteChange.addedStops(emptyList(), listOf(start, a, finish)))
    }

    @Test
    fun importanceUsesTheSwitchThresholds() {
        val before = snapshot(3600.0)
        assertFalse(RouteChange.isImportant(before, RouteChange.delta(before, snapshot(3600.0 + 120))))
        // 8 % of one hour is 288 s, above the 3 min floor.
        assertFalse(RouteChange.isImportant(before, RouteChange.delta(before, snapshot(3600.0 + 280))))
        assertTrue(RouteChange.isImportant(before, RouteChange.delta(before, snapshot(3600.0 + 300))))
        assertTrue("new toll", RouteChange.isImportant(before, RouteChange.delta(before, snapshot(3600.0, 5000.0))))
        assertTrue("energy", RouteChange.isImportant(before, RouteChange.delta(before, snapshot(3600.0, kwh = 21.5))))
    }

    @Test
    fun energyIsOnlyComparedWhenBothRoutesHaveIt() {
        val before = snapshot(3600.0, kwh = null)
        val delta = RouteChange.delta(before, snapshot(3600.0, kwh = 40.0))
        assertNull(delta.energyKwh)
        assertFalse(RouteChange.isImportant(before, delta))
    }
}

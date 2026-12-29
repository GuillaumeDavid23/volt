package fr.hexoria.volt.ev.trip

import org.junit.Assert.assertEquals
import org.junit.Test

class StopPlacementTest {
    private val car = 49.0 to 2.0
    private val charger = 49.0 to 3.0
    private val end = 49.0 to 4.0

    @Test
    fun aTownAwayFromTheRouteGoesWhereItCostsLeast() {
        assertEquals(0, StopPlacement.leastDetour(listOf(car, charger, end), 49.4 to 2.5))
        assertEquals(1, StopPlacement.leastDetour(listOf(car, charger, end), 49.4 to 3.5))
    }

    @Test
    fun withoutOtherStopsItIsTheNextOne() {
        assertEquals(0, StopPlacement.leastDetour(listOf(car, end), 50.0 to 9.0))
        assertEquals(0, StopPlacement.leastDetour(listOf(car), 50.0 to 9.0))
    }
}

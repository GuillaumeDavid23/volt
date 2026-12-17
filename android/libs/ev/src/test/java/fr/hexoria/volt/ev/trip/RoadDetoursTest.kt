package fr.hexoria.volt.ev.trip

import org.junit.Assert.assertEquals
import org.junit.Test

class RoadDetoursTest {
    @Test
    fun theDistanceGainedAfterAStopIsItsDetour() {
        // 600 km route, stops planned at 150, 300, 450. The second one costs 30 km, the others 2 km.
        val final = listOf(151.0, 303.0, 484.0)
        val d = RoadDetours.perStop(listOf(150.0, 300.0, 450.0), final, 600.0, 636.0)
        assertEquals(listOf(3.0, 31.0, 2.0), d.map { Math.round(it).toDouble() })
        assertEquals(listOf(1), RoadDetours.excessive(d, listOf(2.0, 2.0, 2.0)))
    }

    @Test
    fun aDetourTheEstimateExpectedIsNotFlagged() {
        val d = RoadDetours.perStop(listOf(100.0), listOf(100.0), 200.0, 212.0)
        assertEquals(emptyList<Int>(), RoadDetours.excessive(d, listOf(10.0)))
    }
}

package fr.hexoria.volt.ev.traffic

import fr.hexoria.volt.ev.RoutePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeasuredTrafficTest {
    private val source = TrafficSource("test", "Test", "Licence Ouverte 2.0")
    private val t0 = 1_800_000_000_000L

    /** A straight road due north, 20 km at 90 km/h: one point every kilometre. */
    private val route = (0..20).map { RoutePoint(45.0 + it * KM_LAT, 4.0, it * 1000.0, it * 40.0) }

    private fun site(fromKm: Double, toKm: Double, lonShift: Double = 0.0) = TrafficLocation(
        listOf(GeoPoint(45.0 + fromKm * KM_LAT, 4.0 + lonShift), GeoPoint(45.0 + toKm * KM_LAT, 4.0 + lonShift)),
        "N7",
        EventDirection.ALONG,
    )

    private fun speed(id: String, kmh: Double, atMs: Long = t0) = SpeedObservation(id, kmh, 1000, atMs, null, source)

    @Test
    fun aSlowStationOnTheRouteDelaysTheArrivalOnItsLengthOnly() {
        val m = MeasuredTraffic(route)
        val placed = m.place(listOf(speed("S1", 30.0)), mapOf("S1" to site(5.0, 7.0)), t0)
        assertEquals(1, placed.size)
        val s = placed.single()
        assertEquals(5000.0, s.startM, 15.0)
        assertEquals(90.0, s.expectedKmh, 1.0)
        assertTrue(s.slow)
        // 2 km at 30 instead of 90 km/h: 240 s instead of 80 s.
        val ahead = m.ahead(placed, 0.0, t0)
        assertEquals(160.0, ahead.delayS.toDouble(), 3.0)
        assertEquals(2.0, ahead.measuredKm, 0.05)
        assertEquals("S1", ahead.nextSlow?.siteId)
    }

    @Test
    fun aStationALittleSlowerThanTheRouteIsNotTraffic() {
        val m = MeasuredTraffic(route)
        val placed = m.place(listOf(speed("S1", 70.0)), mapOf("S1" to site(5.0, 7.0)), t0)
        assertFalse(placed.single().slow)
        val ahead = m.ahead(placed, 0.0, t0)
        assertEquals(0L, ahead.delayS)
        // Still measured: the route there is known, not unknown.
        assertEquals(2.0, ahead.measuredKm, 0.05)
        assertNull(ahead.nextSlow)
    }

    @Test
    fun theOtherCarriagewayIsLeftOut() {
        val m = MeasuredTraffic(route)
        assertTrue(m.place(listOf(speed("S1", 20.0)), mapOf("S1" to site(7.0, 5.0)), t0).isEmpty())
    }

    @Test
    fun aParallelRoadIsLeftOut() {
        val m = MeasuredTraffic(route)
        // About 400 m east of the route.
        assertTrue(m.place(listOf(speed("S1", 20.0)), mapOf("S1" to site(5.0, 7.0, 0.005)), t0).isEmpty())
    }

    @Test
    fun aStationMeasuredAtOnePointOnlyIsLeftOut() {
        val point = TrafficLocation(listOf(GeoPoint(45.0 + 5 * KM_LAT, 4.0)), "N7", EventDirection.UNKNOWN)
        assertTrue(MeasuredTraffic(route).place(listOf(speed("S1", 20.0)), mapOf("S1" to point), t0).isEmpty())
    }

    @Test
    fun anOldMeasurementIsLeftOut() {
        val old = speed("S1", 20.0, t0 - MeasuredTraffic.MAX_AGE_MS - 1)
        assertTrue(MeasuredTraffic(route).place(listOf(old), mapOf("S1" to site(5.0, 7.0)), t0).isEmpty())
    }

    @Test
    fun aMeasurementThatGetsOldWhileDrivingStopsCounting() {
        val m = MeasuredTraffic(route)
        val placed = m.place(listOf(speed("S1", 30.0)), mapOf("S1" to site(5.0, 7.0)), t0)
        val later = m.ahead(placed, 0.0, t0 + MeasuredTraffic.MAX_AGE_MS + 1)
        assertEquals(0L, later.delayS)
        assertTrue(later.stretches.isEmpty())
    }

    @Test
    fun aStationWithoutSiteIsLeftOut() {
        assertTrue(MeasuredTraffic(route).place(listOf(speed("S9", 20.0)), emptyMap(), t0).isEmpty())
    }

    @Test
    fun aSlowdownPassedOrTooFarAheadDoesNotChangeTheArrival() {
        // 80 km at 90 km/h, from km 10: B is reached after 17 min, C after 33 min, beyond the 30 min horizon.
        val long = (0..80).map { RoutePoint(45.0 + it * KM_LAT, 4.0, it * 1000.0, it * 40.0) }
        val m = MeasuredTraffic(long)
        val sites = mapOf("A" to site(2.0, 3.0), "B" to site(35.0, 36.0), "C" to site(60.0, 61.0))
        val placed = m.place(listOf(speed("A", 20.0), speed("B", 30.0), speed("C", 30.0)), sites, t0)
        assertEquals(3, placed.size)
        val ahead = m.ahead(placed, 10_000.0, t0)
        assertEquals(listOf("B", "C"), ahead.stretches.map { it.siteId })
        // Only B: 1 km at 30 instead of 90 km/h.
        assertEquals(80.0, ahead.delayS.toDouble(), 2.0)
        assertEquals("B", ahead.nextSlow?.siteId)
    }

    @Test
    fun noMeasurementSaysNothingRatherThanFluid() {
        val ahead = MeasuredTraffic(route).ahead(emptyList(), 0.0, t0)
        assertEquals(0.0, ahead.measuredKm, 0.0)
        assertNull(ahead.measuredAtMs)
    }

    private companion object {
        const val KM_LAT = 1.0 / 111.32
    }
}

package fr.hexoria.volt.ev.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AvoidCrossingTest {
    // Amiens cathedral.
    private val zone = AvoidZone("z", "Centre", 49.8944, 2.3022, 1000.0)

    @Test
    fun aRouteThroughTheCentreCountsTheDiameter() {
        // West to east through the centre, nodes 1.5 km apart: both ends outside the circle.
        val lats = doubleArrayOf(49.8944, 49.8944, 49.8944)
        val lons = doubleArrayOf(2.2812, 2.3022, 2.3232)
        val crossed = AvoidCrossing.strictKm(lats, lons, listOf(zone), 0)
        assertEquals(1, crossed.size)
        assertEquals(2.0, crossed[0].second, 0.02)
    }

    @Test
    fun aRoutePassingByOrAPreferredZoneIsNotReported() {
        val lats = doubleArrayOf(49.9100, 49.9100)
        val lons = doubleArrayOf(2.2812, 2.3232)
        assertTrue(AvoidCrossing.strictKm(lats, lons, listOf(zone), 0).isEmpty())
        val through = doubleArrayOf(49.8944, 49.8944)
        val prefer = zone.copy(strict = false)
        assertTrue(AvoidCrossing.strictKm(through, lons, listOf(prefer), 0).isEmpty())
        val off = zone.copy(enabled = false)
        assertTrue(AvoidCrossing.strictKm(through, lons, listOf(off), 0).isEmpty())
        val expired = zone.copy(expiresAtMs = 10)
        assertTrue(AvoidCrossing.strictKm(through, lons, listOf(expired), 10).isEmpty())
    }

    @Test
    fun aFinishInsideCountsOnlyTheWayIn() {
        val lats = doubleArrayOf(49.8944, 49.8944)
        val lons = doubleArrayOf(2.2812, 2.3022)
        assertEquals(1.0, AvoidCrossing.strictKm(lats, lons, listOf(zone), 0)[0].second, 0.02)
    }
}

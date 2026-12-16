package fr.hexoria.volt.ev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RouteCorridorAheadTest {
    /** Straight route due north along lon 2.0, 100 km, one router point every 10 km. */
    private val corridor = RouteCorridor(
        (0..10).map { RoutePoint(47.0 + it * 10 / Geo.KM_PER_DEGREE_LAT, 2.0, it * 10_000.0, it * 360.0) },
    )

    private fun latAtKm(km: Double) = 47.0 + km / Geo.KM_PER_DEGREE_LAT

    @Test
    fun stopAheadIsMeasuredAlongTheRoute() {
        // 30 km driven, stop at km 80: 50 km to go.
        assertEquals(50.0, corridor.kmAhead(latAtKm(80.0), 2.0, remainingKm = 70.0)!!, 1.0)
    }

    @Test
    fun stopBesideTheRoadSnapsToTheClosestPoint() {
        // 2 km east of the road at km 40, from the start.
        val ahead = corridor.kmAhead(latAtKm(40.0), 2.0 + 2.0 / Geo.KM_PER_DEGREE_LAT, remainingKm = 100.0)
        assertEquals(40.0, ahead!!, 1.0)
    }

    @Test
    fun stopJustReachedIsZeroNotNegative() {
        val ahead = corridor.kmAhead(latAtKm(60.0), 2.0, remainingKm = 39.6)
        assertNotNull(ahead)
        assertEquals(0.0, ahead!!, 0.0)
    }

    @Test
    fun stopLeftBehindIsNull() {
        assertNull(corridor.kmAhead(latAtKm(20.0), 2.0, remainingKm = 30.0))
    }
}

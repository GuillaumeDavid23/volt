package fr.hexoria.volt.ev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RouteCorridorAheadTest {
    private fun latAtKm(km: Double) = 47.0 + km / Geo.KM_PER_DEGREE_LAT

    /** Straight route due north along lon 2.0, 100 km, one router point every 10 km. */
    private val corridor = RouteCorridor(
        (0..10).map { RoutePoint(latAtKm(it * 10.0), 2.0, it * 10_000.0, it * 360.0) },
    )

    /** Due north 50 km on lon 2.0, then back south 50 km on a parallel road 1 km east (out and back). */
    private val parallelLonDelta = 1.0 / (Geo.KM_PER_DEGREE_LAT * kotlin.math.cos(Math.toRadians(47.2)))
    private val outAndBack = RouteCorridor(
        (0..5).map { RoutePoint(latAtKm(it * 10.0), 2.0, it * 10_000.0, it * 360.0) } +
            (1..5).map {
                RoutePoint(latAtKm(50.0 - it * 10.0), 2.0 + parallelLonDelta, 51_000.0 + it * 10_000.0, 0.0)
            },
    )

    @Test
    fun stopAheadIsMeasuredAlongTheRoute() {
        // 30 km driven, stop at km 80: 50 km to go.
        assertEquals(50.0, corridor.kmAhead(latAtKm(80.0), 2.0, remainingKm = 70.0)!!, 1.0)
    }

    @Test
    fun stopBesideTheRoadSnapsToTheClosestPoint() {
        // 2 km east of the road at km 40, from the start.
        val ahead = corridor.kmAhead(latAtKm(40.0), 2.0 + 2 * parallelLonDelta, remainingKm = 100.0)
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

    @Test
    fun parallelRoadBackDoesNotStealTheStop() {
        // Stop on the way out at km 30; the way back passes 1 km away at km ~71.
        assertEquals(30.0, outAndBack.kmAhead(latAtKm(30.0), 2.0, remainingKm = outAndBack.lengthKm)!!, 1.0)
    }

    @Test
    fun stopOnTheWayBackIsFoundOnceTheWayOutIsBehind() {
        // Stop on the parallel road, near km 30 out (1 km away) and km ~71 back (on it). From the start, the way
        // back is the true pass: the way out is not within the pass tolerance.
        val fromStart = outAndBack.kmAhead(latAtKm(30.0), 2.0 + parallelLonDelta, outAndBack.lengthKm)!!
        assertEquals(71.0, fromStart, 1.5)
        // 60 km driven: still ahead.
        val later = outAndBack.kmAhead(latAtKm(30.0), 2.0 + parallelLonDelta, outAndBack.lengthKm - 60.0)!!
        assertEquals(11.0, later, 1.5)
    }

    @Test
    fun loopPassingTheSamePointTwiceTakesTheFirstPassAhead() {
        // Stop at the turnaround area is reached at km ~50 (way out) and near km 51 (way back): first pass wins.
        val ahead = outAndBack.kmAhead(latAtKm(50.0), 2.0 + parallelLonDelta / 2, outAndBack.lengthKm)!!
        assertEquals(50.0, ahead, 1.5)
    }

    @Test
    fun afterARerouteTheNewShorterRouteIsUsed() {
        // Reroute from km 30 of the old route: the new route starts here, 70 km long, stop still at old km 80.
        val rerouted = RouteCorridor(
            (3..10).map { RoutePoint(latAtKm(it * 10.0), 2.0, (it - 3) * 10_000.0, 0.0) },
        )
        assertEquals(50.0, rerouted.kmAhead(latAtKm(80.0), 2.0, remainingKm = 70.0)!!, 1.0)
    }
}

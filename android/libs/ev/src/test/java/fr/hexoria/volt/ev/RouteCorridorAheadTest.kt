package fr.hexoria.volt.ev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    // Adversarial cases (contre-expertise 16/12): kmAhead is geometric, so when two passes are as close to the stop it
    // must say nothing rather than pick one.

    private val lonPerKm = parallelLonDelta

    /** Out north on one carriageway, U-turn at km 50, back south on the other one 50 m east. */
    private val dualCarriageway = RouteCorridor(
        (0..5).map { RoutePoint(latAtKm(it * 10.0), 2.0, it * 10_000.0, 0.0) } +
            (0..5).map {
                RoutePoint(latAtKm(50.0 - it * 10.0), 2.0 + 0.05 * lonPerKm, 50_050.0 + it * 10_000.0, 0.0)
            },
    )

    @Test
    fun theCarriagewayOfTheStopIsToldFromTheOtherOne() {
        // Service area on the southbound side at km 30: 60 m from the northbound pass, which cannot reach it.
        val ahead = dualCarriageway.kmAhead(latAtKm(30.0), 2.0 + 0.06 * lonPerKm, dualCarriageway.lengthKm)
        assertEquals(70.0, ahead!!, 0.1)
        // Between both, nothing tells.
        assertNull(dualCarriageway.kmAhead(latAtKm(30.0), 2.0 + 0.03 * lonPerKm, dualCarriageway.lengthKm))
    }

    /**
     * Shape of the route seen in the car test trip: off the motorway to the charger, on to a roundabout to turn, back
     * past the charger, and the motorway again a few hundred metres away. The stop just added had neither distance nor
     * levels, and another charge was still looked for.
     */
    @Test
    fun aChargerNextToAMotorwayJunctionHasADistance() {
        // Measured every kilometre: whether both passes were taken for the stop depended on where the route began.
        for (tenth in 0..9) {
            // East and north of the charger, in km.
            val shape = listOf(
                19.0 + tenth / 10.0 to -1.92, 3.75 to -1.82, 3.26 to -1.57, 2.18 to -0.34, 1.45 to 0.12, 0.75 to 0.35,
                0.59 to 0.48, 0.46 to 0.17, -0.02 to -0.08, -0.1 to 0.06, -0.03 to -0.04, 0.01 to 0.01, -0.1 to 0.06,
                -0.37 to 0.6, -0.03 to -0.14, 0.48 to 0.18, 0.54 to 0.45, 0.63 to 0.46, 0.59 to 0.37, -0.69 to 0.3,
                -1.39 to 0.46, -1.86 to 0.76, -3.05 to 1.97, -14.0 to 6.0,
            )
            var km = 0.0
            val points = shape.mapIndexed { i, (east, north) ->
                if (i > 0) km += kotlin.math.hypot(east - shape[i - 1].first, north - shape[i - 1].second)
                RoutePoint(latAtKm(20.0 + north), 2.0 + east * lonPerKm, km * 1000, 0.0)
            }
            val route = RouteCorridor(points)
            val stopKm = points[11].distM / 1000
            assertNotNull("route begun $tenth", route.kmAhead(latAtKm(20.0), 2.0, route.lengthKm))
            assertEquals(stopKm, route.kmAhead(latAtKm(20.0), 2.0, route.lengthKm)!!, 1.0)
            assertEquals(stopKm - 15.0, route.kmAhead(latAtKm(20.0), 2.0, route.lengthKm - 15.0)!!, 1.0)
        }
    }

    @Test
    fun onceTheFirstCarriagewayIsBehindTheTrueStopIsFound() {
        // 55 km driven: the northbound pass is behind, the stop is ~15 km ahead on the way back (route km ~70).
        val ahead = dualCarriageway.kmAhead(latAtKm(30.0), 2.0 + 0.06 * lonPerKm, dualCarriageway.lengthKm - 55.0)
        assertEquals(15.0, ahead!!, 1.5)
    }

    @Test
    fun chargerBesideTheMotorwayReachedLaterByALocalRoadIsThere() {
        // Motorway north on lon 2.0, the charger 200 m east of it at km 20 with no exit there; the route leaves
        // at km 24, goes 0.2 km east and comes back south on a local road to the charger (km ~28).
        val route = RouteCorridor(
            listOf(
                RoutePoint(latAtKm(0.0), 2.0, 0.0, 0.0),
                RoutePoint(latAtKm(24.0), 2.0, 24_000.0, 0.0),
                RoutePoint(latAtKm(24.0), 2.0 + 0.2 * lonPerKm, 24_200.0, 0.0),
                RoutePoint(latAtKm(20.0), 2.0 + 0.2 * lonPerKm, 28_200.0, 0.0),
                RoutePoint(latAtKm(20.0), 2.0 + 3.0 * lonPerKm, 31_000.0, 0.0),
            ),
        )
        // Not at 20 km, the motorway pass, unreachable.
        assertEquals(28.2, route.kmAhead(latAtKm(20.0), 2.0 + 0.2 * lonPerKm, route.lengthKm)!!, 0.1)
    }

    @Test
    fun interchangeLoopNearTheStopStaysApproximate() {
        // Small loop of an interchange (4 × 0.4 km) right at the stop, then on north: passes 1.6 km apart.
        val d = 0.4
        val route = RouteCorridor(
            listOf(
                RoutePoint(latAtKm(0.0), 2.0, 0.0, 0.0),
                RoutePoint(latAtKm(30.0), 2.0, 30_000.0, 0.0),
                RoutePoint(latAtKm(30.0), 2.0 + d * lonPerKm, 30_400.0, 0.0),
                RoutePoint(latAtKm(30.0 + d), 2.0 + d * lonPerKm, 30_800.0, 0.0),
                RoutePoint(latAtKm(30.0 + d), 2.0, 31_200.0, 0.0),
                RoutePoint(latAtKm(30.0), 2.0, 31_600.0, 0.0),
                RoutePoint(latAtKm(60.0), 2.0, 61_600.0, 0.0),
            ),
        )
        val ahead = route.kmAhead(latAtKm(30.0), 2.0, route.lengthKm)
        assertNotNull(ahead)
        assertEquals(30.0, ahead!!, 2.0)
    }

    @Test
    fun routePassingTheSamePlaceThreeTimesIsAmbiguous() {
        // Zigzag on the same north-south road: up to km 40, down to km 20, up again to km 60; stop at km 30.
        val route = RouteCorridor(
            listOf(
                RoutePoint(latAtKm(0.0), 2.0, 0.0, 0.0),
                RoutePoint(latAtKm(40.0), 2.0, 40_000.0, 0.0),
                RoutePoint(latAtKm(20.0), 2.0, 60_000.0, 0.0),
                RoutePoint(latAtKm(60.0), 2.0, 100_000.0, 0.0),
            ),
        )
        assertNull(route.kmAhead(latAtKm(30.0), 2.0, route.lengthKm))
        // Past the second pass (65 km driven), one pass is left: km 30 on the last leg is at route km 70.
        assertEquals(5.0, route.kmAhead(latAtKm(30.0), 2.0, route.lengthKm - 65.0)!!, 1.5)
    }

    /** A map without heights over half of the way must not be told apart from a flat road. */
    @Test
    fun altitudesMissingOnPartOfTheRouteAreSaid() {
        fun route(known: IntRange) = RouteCorridor(
            (0..100).map {
                RoutePoint(
                    48.0 + it / 111.0,
                    2.0,
                    it * 1000.0,
                    it * 40.0,
                    if (it in
                        known
                    ) {
                        100.0
                    } else {
                        Double.NaN
                    },
                )
            },
        )
        assertTrue(route(0..100).hasAltitudes)
        assertTrue(route(0..95).hasAltitudes)
        assertFalse(route(0..50).hasAltitudes)
        assertFalse(route(100..100).hasAltitudes)
        assertFalse(route(200..200).hasAltitudes)
    }
}

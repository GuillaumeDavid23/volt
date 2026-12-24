package fr.hexoria.volt.ev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** D1 of the planner audit: a service area of the other carriageway is suspected, not shown 0.1 km away. */
class RouteCorridorFarSideTest {
    /** Due north along lon 2.0, a point every 100 m, at [kmh]. */
    private fun north(kmh: Double) = RouteCorridor(
        (0..300).map { RoutePoint(47.0 + it / 10.0 / Geo.KM_PER_DEGREE_LAT, 2.0, it * 100.0, it * 360.0 / kmh) },
    )

    /** A station [eastM] metres east of the route (west when negative), 15 km after the start. */
    private fun station(id: String, eastM: Double) = ChargingStation(
        id,
        id,
        47.0 + 15.0 / Geo.KM_PER_DEGREE_LAT,
        2.0 + eastM / 1000.0 / Geo.KM_PER_DEGREE_LAT / Math.cos(Math.toRadians(47.135)),
        150.0,
        setOf(Connector.CCS),
        source = "t",
    )

    private val stations = listOf(station("left", -80.0), station("right", 80.0), station("leftFar", -400.0))

    private fun farSide(corridor: RouteCorridor, drivesOnRight: Boolean = true) = corridor
        .stationsAlong({ _, _, _ -> stations }, drivesOnRight = drivesOnRight)
        .associate { it.station.id to it.farSide }

    @Test
    fun onlyAStationJustLeftOfAFastRoadIsSuspected() {
        assertEquals(mapOf("left" to true, "right" to false, "leftFar" to false), farSide(north(130.0)))
        // A town road at 50 km/h has no separate carriageways to cross.
        assertTrue(farSide(north(50.0)).values.none { it })
        // Where traffic drives on the left, the far side is the right.
        assertEquals(mapOf("left" to false, "right" to true, "leftFar" to false), farSide(north(130.0), false))
    }

    @Test
    fun theFarSideKeepsTheStraightLineDetour() {
        val along = north(130.0).stationsAlong({ _, _, _ -> stations })
        val left = along.first { it.station.id == "left" }
        assertEquals(15.0, left.routeKm, 0.5)
        assertFalse(left.detourKm > 1.0)
    }
}

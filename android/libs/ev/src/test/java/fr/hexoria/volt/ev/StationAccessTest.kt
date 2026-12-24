package fr.hexoria.volt.ev

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** D1 of the planner audit, second step: the router's real access replaces the side rule where it answers. */
class StationAccessTest {
    private fun north(kmh: Double) = RouteCorridor(
        (0..300).map { RoutePoint(47.0 + it / 10.0 / Geo.KM_PER_DEGREE_LAT, 2.0, it * 100.0, it * 360.0 / kmh) },
    )

    private fun station(id: String, eastM: Double, km: Double = 15.0) = ChargingStation(
        id,
        id,
        47.0 + km / Geo.KM_PER_DEGREE_LAT,
        2.0 + eastM / 1000.0 / Geo.KM_PER_DEGREE_LAT / Math.cos(Math.toRadians(47.135)),
        150.0,
        setOf(Connector.CCS),
        source = "t",
    )

    private val stations =
        listOf(station("left", -80.0), station("right", 250.0), station("away", -400.0), station("far", 2500.0))

    @Test
    fun onlyStationsByAFastRoadAreAsked() {
        val along = north(130.0).stationsAlong({ _, _, _ -> stations })
        assertEquals(listOf("left", "right"), StationAccess.candidates(along).map { it.station.id })
        // In town there are no carriageways to cross: nothing to ask.
        assertTrue(StationAccess.candidates(north(50.0).stationsAlong({ _, _, _ -> stations })).isEmpty())
        assertEquals(1, StationAccess.candidates(along, max = 1).size)
    }

    @Test
    fun aMeasuredAccessReplacesTheEstimateAndTheSuspicion() {
        val along = north(130.0).stationsAlong({ _, _, _ -> stations })
        val asked = StationAccess.candidates(along)
        val flat = StationAccess.encode(asked)
        assertEquals(15_000.0, flat[2], 600.0)
        // left: the real way round, 1066 s and 18 km; right: out of time, keeps its estimate.
        val answers = StationAccess.decode(asked, doubleArrayOf(0.0, 1066.0, 18_000.0, 3.0, 0.0, 0.0))
        val after = StationAccess.apply(along, answers).associateBy { it.station.id }
        val left = after.getValue("left")
        assertFalse(left.farSide)
        assertEquals(18.0, left.detourKm, 1e-9)
        assertEquals(1066.0, left.detourS(90.0), 1e-9)
        val right = after.getValue("right")
        assertNull(right.measuredDetourS)
        assertEquals(right.detourKm / 90.0 * 3600, right.detourS(90.0), 1e-9)
    }

    @Test
    fun noAnswerKeepsEverything() {
        val along = north(130.0).stationsAlong({ _, _, _ -> stations })
        val asked = StationAccess.candidates(along)
        assertTrue(StationAccess.decode(asked, null).isEmpty())
        assertTrue(StationAccess.decode(asked, DoubleArray(2)).isEmpty())
        assertEquals(along, StationAccess.apply(along, emptyMap()))
        // An unknown status reads as no access: the estimate stays.
        val odd = StationAccess.decode(asked, doubleArrayOf(9.0, 1.0, 1.0, 2.0, 1.0, 1.0))
        assertTrue(odd.values.all { it.status == StationAccess.Status.UNREACHABLE })
        val unreached = StationAccess.apply(along, odd)
        assertEquals(along.map { it.detourKm to it.farSide }, unreached.map { it.detourKm to it.farSide })
        assertTrue(unreached.filter { it.nearFastRoad }.all { it.access == AccessCheck.UNREACHABLE })
    }

    @Test
    fun everyStationKeepsWhatTheRouterSaid() {
        val along = north(130.0).stationsAlong({ _, _, _ -> stations })
        val asked = StationAccess.candidates(along)
        val ids = asked.map { it.station.id }.toSet()
        // No answer at all: the asked stations are « not calculated », the others were never asked.
        val lost = StationAccess.apply(along, emptyMap(), ids).associateBy { it.station.id }
        assertEquals(AccessCheck.NOT_CALCULATED, lost.getValue("left").access)
        assertEquals(AccessCheck.NOT_ASKED, lost.getValue("away").access)
        assertTrue(lost.getValue("left").accessToConfirm)
        assertFalse(lost.getValue("away").accessToConfirm)
        val answers = StationAccess.decode(asked, doubleArrayOf(0.0, 100.0, 1_000.0, 3.0, 0.0, 0.0))
        val after = StationAccess.apply(along, answers, ids).associateBy { it.station.id }
        assertEquals(AccessCheck.VERIFIED, after.getValue("left").access)
        assertFalse(after.getValue("left").accessToConfirm)
        assertEquals(AccessCheck.TIMEOUT, after.getValue("right").access)
        assertTrue(after.getValue("right").accessToConfirm)
        // Asked again, only the unverified stop: the verified one stays verified.
        val again = StationAccess.toAskAgain(after.values.toList())
        assertEquals(listOf("right"), again.map { it.station.id })
        val second = StationAccess.apply(after.values.toList(), emptyMap(), setOf("right"))
            .associateBy { it.station.id }
        assertEquals(AccessCheck.VERIFIED, second.getValue("left").access)
        assertEquals(AccessCheck.NOT_CALCULATED, second.getValue("right").access)
    }

    @Test
    fun anUnreachableStationIsNotPickedUnlessChosen() {
        val along = north(130.0).stationsAlong({ _, _, _ -> stations })
        val asked = StationAccess.candidates(along)
        val answers = StationAccess.decode(asked, doubleArrayOf(2.0, 0.0, 0.0, 0.0, 50.0, 500.0))
        val after = StationAccess.apply(along, answers)
        val picked = StationAccess.reachable(after, emptySet()).map { it.station.id }
        assertFalse("left" in picked)
        assertEquals(along.size - 1, picked.size)
        assertTrue(StationAccess.reachable(after, setOf("left")).any { it.station.id == "left" })
    }

    @Test
    fun aShortcutIsNeverAGain() {
        val along = north(130.0).stationsAlong({ _, _, _ -> stations })
        val asked = StationAccess.candidates(along)
        val shortcut = StationAccess.decode(asked, doubleArrayOf(0.0, -20.0, -300.0, 3.0, 0.0, 0.0))
        val after = StationAccess.apply(along, shortcut)
        val left = after.first { it.station.id == "left" }
        assertEquals(0.0, left.detourKm, 1e-9)
        assertEquals(0.0, left.detourS(90.0), 1e-9)
    }

    @Test
    fun thePlannerFollowsTheMeasuredDetours() {
        val profile = VehicleProfile.PEUGEOT_E208_2020
        val planner = EVRoutePlanner(profile, EnergyConsumptionEstimator(profile))
        val route = (1..250).map { RouteSegment(1.0, 110.0) }
        fun st(id: String, farSide: Boolean) = StationOnRoute(
            ChargingStation(id, id, 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t"),
            120.0,
            0.2,
            farSide = farSide,
            nearFastRoad = true,
        )
        val guessed = listOf(st("east", false), st("west", true))
        assertEquals(listOf("east"), planner.plan(route, 60.0, guessed).stops.map { it.stationOnRoute.station.id })
        // The router finds the east one behind a 1066 s loop and the west one at 95 s: the guess was wrong.
        val measured = StationAccess.apply(
            guessed,
            mapOf(
                "east" to StationAccess.Result(StationAccess.Status.OK, 1066.0, 18.0),
                "west" to StationAccess.Result(StationAccess.Status.OK, 95.0, 1.2),
            ),
        )
        assertEquals(listOf("west"), planner.plan(route, 60.0, measured).stops.map { it.stationOnRoute.station.id })
    }

    @Test
    fun encodeKeepsTheOrder() {
        val along = north(130.0).stationsAlong({ _, _, _ -> stations })
        val asked = StationAccess.candidates(along)
        val flat = StationAccess.encode(asked)
        assertArrayEquals(doubleArrayOf(asked[0].station.lat, asked[0].station.lon), flat.copyOfRange(0, 2), 1e-12)
    }
}

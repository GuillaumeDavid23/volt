package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Repair of a route through chargers the router refuses, with the real planner and a router that says no. */
class RefusedRoutesTest {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val planner = EVRoutePlanner(profile, EnergyConsumptionEstimator(profile))
    private val prep = TripPreparation()
    private val choices = DriverChoices().apply { forDestination(FINISH, null, 0) }

    /** Chargers the router was asked to go through, plan after plan. */
    private val asked = mutableListOf<List<String>>()

    private fun station(id: String, km: Double, detour: Double = 0.5) = StationOnRoute(
        ChargingStation(id, id, 47.0 + km / 100, 5.0, 150.0, setOf(Connector.CCS), source = "test"),
        km,
        detour,
    )

    private fun key(soc: Int, finish: String = FINISH) = TripKey(
        "47.32,5.040",
        finish,
        emptyList(),
        "e208",
        profile.usableCapacityKwh,
        soc,
        DataOrigin.MANUAL,
        "",
        0,
        PlannerPreferences(),
        "1",
    )

    private fun ChargePlan.ids() = stops.map { it.stationOnRoute.station.id }

    private fun plan(km: Int, soc: Int, stations: List<StationOnRoute>): ChargePlan {
        val route = List(km) { RouteSegment(1.0, 110.0) }
        fun without(ids: Set<String>) =
            planner.plan(route, soc.toDouble(), stations.filterNot { it.station.id in ids }, PlannerPreferences())
        val left = choices.excluded.toSet()
        val (plan, released) = ExclusionRescue.choose(without(left), left, prep.refused, ::without)
        choices.release(released)
        return plan
    }

    /** The preparation as the app runs it, each refused route asked twice, until its final answer. */
    private fun prepare(km: Int, soc: Int, stations: List<StationOnRoute>, reaches: (String) -> Boolean): PrepState {
        val gen = prep.request(key(soc))
        prep.routeBuilt(gen, BatteryInput.Use(soc.toDouble(), DataOrigin.MANUAL), reachesAlone = false)
        while (prep.planned(gen, plan(km, soc, stations))) {
            val plan = (prep.state as PrepState.Finalizing).plan
            asked += plan.ids()
            if (plan.ids().all(reaches)) return prep.state
            asked += plan.ids()
            if (!prep.leaveOutUnreachable(gen)) return prep.buildFailed(gen)
            choices.exclude(plan.ids()[UnreachableStop.suspect(plan.stops, prep.refused) { false }!!])
        }
        return prep.state
    }

    @Test
    fun aChargerRefusedTwiceLeavesItsPlaceToAnother() {
        val stations = listOf(station("sea", 20.0), station("land", 22.0, detour = 1.5))
        val end = prepare(100, 25, stations) { it != "sea" }
        assertEquals(listOf(listOf("sea"), listOf("sea"), listOf("land")), asked)
        assertEquals(listOf("land"), (end as PrepState.Finalizing).plan.ids())
        assertEquals(setOf("sea"), choices.excluded)
    }

    @Test
    fun theOnlyChargerRefusedTwiceIsNeverAskedAgain() {
        val stations = listOf(station("sea", 20.0))
        val end = prepare(100, 25, stations) { false }
        assertEquals(PrepState.Reason.NO_FEASIBLE_PLAN, (end as PrepState.Unreachable).reason)
        assertEquals(listOf(listOf("sea"), listOf("sea")), asked)
        // The same trip planned again, from another level too: the answer comes at once, without the router.
        assertTrue(prepare(100, 25, stations) { false } is PrepState.Unreachable)
        assertTrue(prepare(100, 24, stations) { false } is PrepState.Unreachable)
        assertEquals(2, asked.size)
        assertEquals(setOf("sea"), choices.excluded)
    }

    @Test
    fun noChargerCanBeReached() {
        val stations = (0..7).map { station("s$it", 16.0 + it, detour = 0.2 * (it + 1)) }
        val end = prepare(100, 25, stations) { false }
        assertEquals(PrepState.Reason.ROUTE_FAILED, (end as PrepState.Unreachable).reason)
        assertEquals(TripPreparation.MAX_UNREACHABLE_PASSES + 1, asked.distinct().size)
        assertEquals(asked.distinct().size * 2, asked.size)
    }

    @Test
    fun aChargerLeftOutForAnotherReasonStillComesBack() {
        choices.exclude("detour")
        val end = prepare(100, 25, listOf(station("detour", 20.0))) { true }
        assertEquals(listOf("detour"), (end as PrepState.Finalizing).plan.ids())
        assertTrue(choices.excluded.isEmpty())
    }

    @Test
    fun aRefusedRouteIsKnownByAllItsChargers() {
        val two = plan(330, 90, listOf(station("a", 130.0), station("b", 250.0)))
        assertEquals(listOf("a", "b"), two.ids())
        val refused = RefusedRoutes().plus(two)
        assertEquals(setOf("a", "b"), refused.of(two))
        // Which of the two could not be reached is not known.
        assertTrue(refused.alone.isEmpty())
        assertNull(refused.of(two.copy(stops = two.stops.take(1))))
        assertEquals(RefusedRoutes(), RefusedRoutes().plus(two.copy(stops = emptyList())))
    }

    @Test
    fun theChargerWronglySuspectedComesBackWithoutTheOther() {
        // « a » is the farther one, so it goes first; the router could not reach « b ».
        val stations = listOf(station("a", 130.0, detour = 1.0), station("b", 250.0), station("c", 255.0, detour = 0.9))
        val end = prepare(330, 90, stations) { it != "b" }
        assertEquals(listOf("a", "b"), asked.first())
        assertEquals(listOf("a", "c"), (end as PrepState.Finalizing).plan.ids())
        assertFalse("a" in choices.excluded)
    }

    @Test
    fun theChargerOfEveryRefusedRouteIsLeftOutBeforeTheFarthestOne() {
        // Amiens to Annecy without motorways: « a » was in every refused plan, and a farther one was blamed each time.
        val others = (0..5).map { station("c$it", 250.0 + it, detour = 1.0 + it / 10.0) }
        val stations = listOf(station("a", 130.0), station("b", 132.0, detour = 0.9)) + others
        val end = prepare(330, 90, stations) { it != "a" }
        assertTrue(end is PrepState.Finalizing)
        assertEquals("b", (end as PrepState.Finalizing).plan.ids().first())
        assertEquals(3, asked.distinct().size)
    }

    @Test
    fun anotherTripStartsAfresh() {
        prepare(100, 25, listOf(station("sea", 20.0))) { false }
        assertEquals(setOf("sea"), prep.refused.alone)
        prep.request(key(25, finish = "47.0222,4.8400"))
        assertTrue(prep.refused.alone.isEmpty())
    }

    private companion object {
        const val FINISH = "47.0200,4.8400"
    }
}

package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.GridStationIndex
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.nearest.ChargerChoice
import fr.hexoria.volt.ev.refuel.LocalTime
import fr.hexoria.volt.ev.trip.StopReplacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A charger declared closed when the car would be there is left for another, unless the trip needs it. */
class ClosedChargersTest {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val estimator = EnergyConsumptionEstimator(profile)
    private val planner = EVRoutePlanner(profile, estimator)
    private val route = (1..300).map { RouteSegment(1.0, 110.0) }

    private fun station(id: String, km: Double, kw: Double, hours: String? = null) = StationOnRoute(
        ChargingStation(id, id, km / 111, 0.0, kw, setOf(Connector.CCS), source = "test", hours = hours),
        km,
        0.2,
    )

    private fun leaving(hour: Int) = PlannerPreferences().leavingAt(LocalTime(1, hour * 60))

    private fun ids(p: ChargePlan) = p.stops.map { it.stationOnRoute.station.id }

    @Test
    fun `at night the open charger wins and by day the faster one`() {
        val stations = listOf(station("shop", 150.0, 150.0, SHOP), station("always", 152.0, 60.0, "24/7"))
        val day = planner.plan(route, 90.0, stations, leaving(10))
        assertEquals(listOf("shop"), ids(day))
        assertFalse(day.stops.single().closedThen)
        // 150 km at 110 km/h: there at about 11:22.
        assertEquals(LocalTime(1, 11 * 60 + 21), day.stops.single().arrivalAt)

        val night = planner.plan(route, 90.0, stations, leaving(21))
        assertEquals(listOf("always"), ids(night))
        assertFalse(night.stops.single().closedThen)
    }

    @Test
    fun `the only charger stays and is said closed`() {
        val plan = planner.plan(route, 90.0, listOf(station("shop", 150.0, 150.0, SHOP)), leaving(21))
        assertTrue(plan.feasible)
        assertTrue(plan.stops.single().closedThen)
    }

    @Test
    fun `the charger the driver chose stays`() {
        val stations = listOf(station("shop", 150.0, 150.0, SHOP), station("always", 152.0, 60.0, "24/7"))
        val plan = planner.plan(route, 90.0, stations, leaving(21).copy(pinnedStationIds = setOf("shop")))
        assertEquals(listOf("shop"), ids(plan))
        assertTrue(plan.stops.single().closedThen)
    }

    @Test
    fun `unknown hours change nothing`() {
        val stations = listOf(station("unread", 150.0, 150.0, "selon magasin"), station("always", 152.0, 60.0, "24/7"))
        val plan = planner.plan(route, 90.0, stations, leaving(21))
        assertEquals(listOf("unread"), ids(plan))
        assertFalse(plan.stops.single().closedThen)
        // Without a time of departure nothing is said of the hours.
        val timeless = planner.plan(route, 90.0, listOf(station("shop", 150.0, 150.0, SHOP)))
        assertNull(timeless.stops.single().arrivalAt)
        assertFalse(timeless.stops.single().closedThen)
    }

    @Test
    fun `many closed ones do not use up the attempts`() {
        val closed = (100..200 step 5).map { station("shop$it", it.toDouble(), 150.0, SHOP) }
        val plan = planner.plan(route, 90.0, closed + station("always", 160.0, 50.0, "24/7"), leaving(21))
        assertEquals(listOf("always"), ids(plan))
    }

    @Test
    fun `the second charge is read at its own time`() {
        // 300 km at 110 km/h take 2 h 44: at 18:44 without the first charge, after 19:00 with it.
        val long = (1..430).map { RouteSegment(1.0, 110.0) }
        val stations = listOf(
            station("a", 160.0, 150.0, "24/7"),
            station("shop", 300.0, 150.0, SHOP),
            station("b", 302.0, 50.0, "24/7"),
        )
        val plan = planner.plan(long, 95.0, stations, leaving(16))
        assertTrue(plan.feasible)
        assertFalse("$plan", "shop" in ids(plan))
        val earlier = planner.plan(long, 95.0, stations, leaving(9))
        assertTrue("$earlier", "shop" in ids(earlier))
    }

    @Test
    fun `a closed replacement comes last and is said`() {
        val stations = listOf(
            station("chosen", 150.0, 150.0, "24/7"),
            station("shop", 151.0, 150.0, SHOP),
            station("slower", 155.0, 60.0, "24/7"),
        )
        val prefs = leaving(21)
        val plan = planner.plan(route, 90.0, stations.take(1), prefs)
        val choices = StopReplacement.choices(route, plan, "chosen", stations, 90.0, profile, estimator, prefs)
        assertEquals(listOf("slower", "shop"), choices.map { it.station.station.id })
        assertEquals(listOf(false, true), choices.map { it.closedThen })
    }

    @Test
    fun `the nearest charger is one that is open on arriving`() {
        val index =
            GridStationIndex(
                listOf(station("shop", 1.0, 100.0, SHOP), station("open", 3.0, 100.0, "24/7")).map {
                    it.station
                },
            )
        fun near(at: LocalTime?) = ChargerChoice.around(index, 0.0, 0.0, null, now = at).stations.map { it.id }.toSet()
        assertEquals(setOf("open"), near(LocalTime(1, 22 * 60)))
        assertEquals(setOf("shop", "open"), near(LocalTime(1, 12 * 60)))
        assertEquals(setOf("shop", "open"), near(null))
    }

    private companion object {
        const val SHOP = "Mo-Sa 08:00-19:00"
    }
}

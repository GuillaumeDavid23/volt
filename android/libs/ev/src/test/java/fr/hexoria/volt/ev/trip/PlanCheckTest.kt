package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanCheckTest {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val estimator = EnergyConsumptionEstimator(profile)
    private fun motorway(km: Int) = (1..km).map { RouteSegment(1.0, 110.0) }
    private fun station(id: String, km: Double) =
        StationOnRoute(ChargingStation(id, id, 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t"), km, 1.0)

    @Test
    fun aPlanHoldsOnTheRouteItWasMadeFor() {
        val stations = (1..20).map { station("s$it", it * 20.0) }
        val plan = EVRoutePlanner(profile, estimator).plan(motorway(450), 90.0, stations)
        val km = plan.stops.map { it.stationOnRoute.routeKm }
        val check = PlanCheck.run(motorway(450), km, plan.stops, 90.0, profile, estimator)
        assertTrue(check.feasible)
        assertEquals(plan.stops.size + 1, check.legs.size)
        assertTrue(check.arrivalSocPercent >= 14.0)
        check.legs.dropLast(1).forEach { assertTrue(it.chargeTo!! > it.socArrival) }
    }

    @Test
    fun longerRealDetoursAreCaught() {
        val stations = (1..20).map { station("s$it", it * 20.0) }
        val plan = EVRoutePlanner(profile, estimator).plan(motorway(450), 90.0, stations)
        // The rebuilt route reaches every stop 25 km later than the planner assumed (a missed exit, the far side).
        val km = plan.stops.mapIndexed { i, s -> s.stationOnRoute.routeKm + 25.0 * (i + 1) }
        val check = PlanCheck.run(motorway(450 + 25 * plan.stops.size), km, plan.stops, 90.0, profile, estimator)
        assertFalse(check.comfortable)
        assertTrue(check.shortfallPercent > 0)
    }

    @Test
    fun noStopMeansOneLeg() {
        val check = PlanCheck.run(motorway(80), emptyList(), emptyList(), 80.0, profile, estimator)
        assertEquals(1, check.legs.size)
        assertTrue(check.feasible && check.comfortable)
        assertNull(check.legs.single().stop)
    }

    @Test
    fun stopsAreFoundAlongTheRouteInOrder() {
        // A road going north then back south on itself: the stop must be found on the first pass.
        val points = listOf(
            RoutePoint(45.0, 0.0, 0.0, 0.0),
            RoutePoint(45.5, 0.0, 55_600.0, 1800.0),
            RoutePoint(45.0, 0.001, 111_200.0, 3600.0),
        )
        val corridor = RouteCorridor(points)
        val km = corridor.kmOfStops(listOf(45.25 to 0.0, 45.1 to 0.001))!!
        assertEquals(27.8, km[0], 1.5)
        assertTrue(km[1] > 90.0)
        assertNull(corridor.kmOfStops(listOf(46.5 to 3.0)))
    }
}

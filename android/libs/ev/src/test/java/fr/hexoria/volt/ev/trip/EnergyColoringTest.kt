package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.energy.EnergyFixtures
import fr.hexoria.volt.ev.trip.EnergyBandClass.BELOW_RESERVE
import fr.hexoria.volt.ev.trip.EnergyBandClass.COMFORTABLE
import fr.hexoria.volt.ev.trip.EnergyBandClass.NEAR_RESERVE
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** SYNTHETIC motorway routes: the figures only check the coloring rules, none was measured on a road. */
class EnergyColoringTest {
    private val profile = EnergyFixtures.E208
    private val physics = EnergyFixtures.at(15.0)
    private val prefs = PlannerPreferences()
    private fun motorway(km: Int) = (1..km).map { RouteSegment(1.0, 110.0) }
    private fun station(id: String, km: Double) =
        StationOnRoute(ChargingStation(id, id, 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t"), km, 1.0)

    private fun direct(km: Int, soc: Double, estimator: EnergyConsumptionEstimator = physics) =
        PlanCheck.run(motorway(km), emptyList(), emptyList(), soc, profile, estimator, prefs)

    @Test
    fun classesComeOnlyFromTheReserveAndTheSpread() {
        assertEquals(COMFORTABLE, EnergyColoring.classify(level = 30.0, spread = 5.0, reserve = 25.0))
        assertEquals(NEAR_RESERVE, EnergyColoring.classify(level = 29.9, spread = 5.0, reserve = 25.0))
        assertEquals(NEAR_RESERVE, EnergyColoring.classify(level = 20.0, spread = 5.0, reserve = 25.0))
        assertEquals(BELOW_RESERVE, EnergyColoring.classify(level = 19.9, spread = 5.0, reserve = 25.0))
        // No spread: no band in between.
        assertEquals(COMFORTABLE, EnergyColoring.classify(level = 25.0, spread = 0.0, reserve = 25.0))
        assertEquals(BELOW_RESERVE, EnergyColoring.classify(level = 24.9, spread = 0.0, reserve = 25.0))
    }

    @Test
    fun aShortTripWithAFullBatteryIsComfortableAllTheWay() {
        val bands = EnergyColoring.bands(motorway(40), direct(40, 90.0), profile, physics, prefs)!!
        assertEquals(listOf(EnergyBand(0.0, 40.0, COMFORTABLE)), bands)
    }

    @Test
    fun aDirectTripTooLongGoesFromComfortableToNearToBelow() {
        val check = direct(300, 80.0)
        val bands = EnergyColoring.bands(motorway(300), check, profile, physics, prefs)!!
        assertEquals(listOf(COMFORTABLE, NEAR_RESERVE, BELOW_RESERVE), bands.map { it.kind })
        assertEquals(0.0, bands.first().startKm, 1e-9)
        assertEquals(300.0, bands.last().endKm, 1e-9)
        bands.zipWithNext { a, b -> assertEquals(a.endKm, b.startKm, 1e-9) }
    }

    @Test
    fun theEndLevelIsTheRouteChecksOwnArrival() {
        // Same model, same segments as the check: the coloring never computes another arrival.
        val check = direct(120, 60.0)
        val leg = check.legs.single()
        val reserve = prefs.arrivalMinSocPercent
        val expected = EnergyColoring.classify(leg.socArrival, leg.spreadPercent, reserve)
        val bands = EnergyColoring.bands(motorway(120), check, profile, physics, prefs)!!
        assertEquals(expected, bands.last().kind)
    }

    @Test
    fun aPlannedChargeResetsTheLevel() {
        val stations = (1..20).map { station("s$it", it * 20.0) }
        val route = motorway(450)
        val plan = EVRoutePlanner(profile, physics).plan(route, 90.0, stations, prefs)
        assertTrue(plan.stops.isNotEmpty())
        val km = plan.stops.map { it.stationOnRoute.routeKm }
        val check = PlanCheck.run(route, km, plan.stops, 90.0, profile, physics, prefs)
        val bands = EnergyColoring.bands(route, check, profile, physics, prefs)!!
        // Right after each stop the car leaves with the level the plan charges to: comfortable again.
        for (stopKm in km) {
            val after = bands.first { it.startKm <= stopKm + 0.5 && it.endKm > stopKm + 0.5 }
            assertEquals(COMFORTABLE, after.kind)
        }
        assertEquals(450.0, bands.last().endKm, 1e-9)
    }

    @Test
    fun noPhysicsPredictionMeansNoColoring() {
        val legacy = EnergyConsumptionEstimator(profile)
        assertNull(EnergyColoring.bands(motorway(80), direct(80, 50.0, legacy), profile, legacy, prefs))
    }

    @Test
    fun noCheckOrAnotherRouteMeansNoColoring() {
        assertNull(EnergyColoring.bands(motorway(80), null, profile, physics, prefs))
        assertNull(EnergyColoring.bands(emptyList(), direct(80, 50.0), profile, physics, prefs))
        // Check made on a 80 km route, route shown is 95 km: not this route.
        assertNull(EnergyColoring.bands(motorway(95), direct(80, 50.0), profile, physics, prefs))
    }

    @Test
    fun theDriversReserveMovesTheBands() {
        val check = direct(200, 70.0)
        val low = EnergyColoring.bands(motorway(200), check, profile, physics, prefs.copy(arrivalMinSocPercent = 5.0))
        val high = EnergyColoring.bands(motorway(200), check, profile, physics, prefs.copy(arrivalMinSocPercent = 40.0))
        assertNotNull(low)
        assertNotNull(high)
        val comfortableKm = { b: List<EnergyBand> ->
            b.filter { it.kind == COMFORTABLE }.sumOf { it.endKm - it.startKm }
        }
        assertTrue(comfortableKm(high!!) < comfortableKm(low!!))
    }

    @Test
    fun flatFormIsMetresAndClassOrdinals() {
        val flat = EnergyColoring.toFlatMeters(
            listOf(EnergyBand(0.0, 1.5, COMFORTABLE), EnergyBand(1.5, 2.0, BELOW_RESERVE)),
        )
        assertArrayEquals(doubleArrayOf(0.0, 1500.0, 0.0, 1500.0, 2000.0, 2.0), flat, 1e-9)
    }
}

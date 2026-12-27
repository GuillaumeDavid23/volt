package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnknownAreaTest {
    private val route = List(100) { RouteSegment(1.0, 90.0, lat = 0.0, lon = it / 100.0) }
    private val samples = UnknownArea.samples(route)

    private fun area(region: (km: Int) -> String) = UnknownArea.of(route, samples, samples.map(region), setOf("France"))

    @Test
    fun aRouteAtHomeIsKnown() {
        assertEquals(50, samples.size)
        assertNull(area { "France_Picardie_Somme" })
    }

    @Test
    fun theStretchBeyondTheBorderIsMeasured() {
        val found = area { if (it < 60) "France_Nord" else "Belgium_West Flanders" }!!
        assertEquals(40.0, found.km, 1e-9)
        assertEquals(60.0, found.fromKm, 1e-9)
    }

    @Test
    fun aRouteThatComesBackCountsOnlyWhatIsAbroad() {
        assertEquals(20.0, area { if (it in 40..59) "Luxembourg" else "France_Moselle" }!!.km, 1e-9)
    }

    @Test
    fun aFewKilometresAbroadOrAPlaceWithoutRegionSayNothing() {
        assertNull(area { if (it in 40..43) "Germany_Saarland" else "France_Moselle" })
        assertNull(area { if (it in 40..80) "" else "France_Nord" })
    }

    @Test
    fun aRouteWithoutCoordinatesSaysNothing() {
        val blind = List(30) { RouteSegment(1.0, 90.0) }
        assertEquals(emptyList<Int>(), UnknownArea.samples(blind))
        assertNull(UnknownArea.of(blind, emptyList(), emptyList(), setOf("France")))
    }

    @Test
    fun aTripThatEndsAbroadIsToldEvenWithoutACharge() {
        val belgium = area { if (it < 60) "France_Nord" else "Belgium_Hainaut" }!!
        assertTrue(belgium.atArrival)
        assertTrue(belgium.matters(charges = 0))
        val throughLuxembourg = area { if (it in 40..59) "Luxembourg" else "France_Moselle" }!!
        assertFalse(throughLuxembourg.atArrival)
        assertFalse(throughLuxembourg.matters(charges = 0))
        assertTrue(throughLuxembourg.matters(charges = 1))
    }

    /** Chargers up to the border only: the trip is possible as far as a full charge goes beyond it, never further. */
    @Test
    fun aTripBeyondTheLastKnownChargerIsNeverSaidPossible() {
        val profile = VehicleProfile.PEUGEOT_E208_2020
        val planner = EVRoutePlanner(profile, EnergyConsumptionEstimator(profile))
        val french = (20..180 step 20).map { km ->
            val s = ChargingStation("F$km", "F$km", 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "test")
            StationOnRoute(s, km.toDouble(), 1.0)
        }
        for (country in listOf("Belgium_Liege", "Luxembourg")) {
            fun trip(km: Int) = List(km) { RouteSegment(1.0, 110.0, lat = 0.0, lon = it / 100.0) }
            fun abroad(route: List<RouteSegment>): UnknownArea? {
                val at = UnknownArea.samples(route)
                return UnknownArea.of(route, at, at.map { if (it < 190) "France_Nord" else country }, setOf("France"))
            }
            val far = trip(520)
            assertFalse(planner.plan(far, 80.0, french).feasible)
            assertTrue(abroad(far)!!.matters(charges = 0))

            val near = trip(240)
            val plan = planner.plan(near, 80.0, french)
            assertTrue(plan.feasible)
            assertTrue(plan.arrivalSocPercent >= 10.0)
            assertTrue(abroad(near)!!.matters(plan.stops.size))
        }
    }
}

package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The next planned charger is reported out of service while driving: another one takes its place, or none. */
class ChargeSwapTest {
    private val car = VehicleProfile.PEUGEOT_E208_2020
    private val estimator = EnergyConsumptionEstimator(car)
    private val prefs = PlannerPreferences()
    private val finder = ChargeSwapFinder(car, estimator, prefs)
    private val route = List(40) { RouteSegment(5.0, 90.0) }

    private fun at(
        id: String,
        km: Double,
        plug: Connector = Connector.CCS,
        state: Availability = Availability.UNKNOWN,
        detourKm: Double = 0.0,
    ) = StationOnRoute(
        ChargingStation(id, id, 49.0, 2.0, 150.0, setOf(plug), source = "test", availability = state),
        km,
        detourKm,
    )

    private fun charge(on: StationOnRoute) = ChargeStop(on, 15.0, 80.0, 1500.0)

    private fun arrival(soc: Double, doubt: Double = 5.0): ArrivalNow {
        val percent = soc - estimator.routeKwh(route) / car.usableCapacityKwh * 100
        return ArrivalNow(0, 200.0, percent, percent - doubt)
    }

    private val planned = listOf(charge(at("broken", 60.0, state = Availability.OUT_OF_SERVICE)))

    @Test
    fun theBestCompatibleChargerTakesItsPlace() {
        val stations = listOf(
            planned.first().stationOnRoute,
            at("far", 60.0, detourKm = 12.0),
            at("best", 64.0),
            at("otherPlug", 60.0, plug = Connector.CHADEMO),
            at("alsoBroken", 61.0, state = Availability.OUT_OF_SERVICE),
        )
        val swap = finder.find(route, arrival(60.0), planned, stations)!!
        assertEquals("broken", swap.brokenId)
        assertEquals("best", swap.stop.stationOnRoute.station.id)
        assertTrue(swap.kept.isEmpty())
        assertTrue(swap.arrivalPercent >= prefs.arrivalMinSocPercent)
        assertTrue(swap.stop.arrivalSocPercent in prefs.stationMinSocPercent..60.0)
        assertTrue(swap.stop.chargeTimeS > 0)
    }

    @Test
    fun theOtherStopsStay() {
        val both = planned + charge(at("next", 150.0))
        val swap = finder.find(route, arrival(60.0), both, listOf(at("best", 64.0), at("next", 150.0)))!!
        assertEquals("best", swap.stop.stationOnRoute.station.id)
        assertEquals(listOf("next"), swap.kept.map { it.stationOnRoute.station.id })
    }

    @Test
    fun noneRatherThanADoubtfulOne() {
        assertNull(finder.find(route, arrival(60.0), planned, emptyList()))
        assertNull(finder.find(route, arrival(60.0), emptyList(), listOf(at("best", 64.0))))
        assertNull(
            "too close",
            finder.find(route, arrival(60.0), listOf(charge(at("broken", 5.0))), listOf(at("a", 2.0))),
        )
        val further = listOf(at("further", 95.0))
        assertTrue(finder.find(route, arrival(60.0), planned, further) != null)
        assertNull("not reached for sure", finder.find(route, arrival(60.0, doubt = 40.0), planned, further))
        assertNull("beyond the driver's own stop", finder.find(route, arrival(60.0), planned, further, 0.0..80.0))
    }

    @Test
    fun theDistanceGoesDownWithTheRoad() {
        val swap = finder.find(route, arrival(60.0), planned, listOf(at("best", 64.0)))!!
        assertEquals(24.0, swap.after(40.0)!!.stop.stationOnRoute.routeKm, 0.0)
        assertNull(swap.after(62.0))
    }
}

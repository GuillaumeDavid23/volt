package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The charge planned with a level typed too low is no longer needed once the level is put right. */
class SpareChargeTest {
    private val car = VehicleProfile.PEUGEOT_E208_2020
    private val estimator = EnergyConsumptionEstimator(car)
    private val finder = SpareChargeFinder(car, estimator, PlannerPreferences())

    private fun route(km: Double) = List((km / 5).toInt()) { RouteSegment(5.0, 90.0) }

    private fun at(id: String, km: Double) =
        StationOnRoute(ChargingStation(id, id, 49.0, 2.0, 150.0, setOf(Connector.CCS), source = "test"), km, 0.0)

    /** The arrival without charging from [soc], 5 points less if the road costs more. */
    private fun arrival(route: List<RouteSegment>, soc: Double, doubt: Double = 5.0): ArrivalNow {
        val percent = soc - estimator.routeKwh(route) / car.usableCapacityKwh * 100
        return ArrivalNow(0, route.sumOf { it.lengthKm }, percent, percent - doubt)
    }

    @Test
    fun theChargeGoesOnlyWithTheHigherLevel() {
        val route = route(110.0)
        val stop = listOf(at("a", 60.0))
        assertNull(finder.find(route, arrival(route, 45.0), stop))
        val spare = finder.find(route, arrival(route, 80.0), stop)!!
        assertEquals("a", spare.stop.station.id)
        assertEquals(arrival(route, 80.0).percent, spare.arrivalPercent, 0.0)
        assertTrue(spare.kept.isEmpty())
    }

    @Test
    fun aDoubtfulArrivalOrTheWayBackKeepsIt() {
        val route = route(110.0)
        val stop = listOf(at("a", 60.0))
        val now = arrival(route, 80.0)
        assertNull(finder.find(route, now.copy(prudentPercent = 14.0), stop))
        assertNull(finder.find(route, now, stop, wayBackPercent = now.percent + 5))
        assertNull("too close to change", finder.find(route, now, listOf(at("a", 2.0))))
    }

    /** Two charges ahead: the first goes when the second is within reach, and the arrival stays under cover. */
    @Test
    fun theFirstOfTwoGoesWhenTheSecondIsReached() {
        val route = route(300.0)
        val stops = listOf(at("a", 60.0), at("b", 130.0))
        val spare = finder.find(route, arrival(route, 90.0), stops)!!
        assertEquals("a", spare.stop.station.id)
        assertEquals(listOf("b"), spare.kept.map { it.stationOnRoute.station.id })
        assertTrue(spare.arrivalPercent >= PlannerPreferences().arrivalMinSocPercent - 1)
        assertNull(finder.find(route, arrival(route, 45.0), stops))
    }

    @Test
    fun askedOnceItLastsAndNeverAgainOnceKept() {
        val spare = SpareCharge(at("a", 60.0), emptyList(), 30.0)
        val watch = SpareChargeWatch()
        assertNull(watch.update(spare, 0))
        assertNull(watch.update(null, 20_000))
        assertNull(watch.update(spare, 25_000))
        assertNotNull(watch.update(spare, 25_000 + SpareChargeWatch.LASTS_MS))
        watch.keep("a")
        assertNull(watch.update(spare, 500_000))
        watch.reset()
        assertNull(watch.update(spare, 600_000))
        assertNotNull(watch.update(spare, 700_000))
    }
}

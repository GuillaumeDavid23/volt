package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlowerDriveTest {
    private val kona = VehicleProfile.HYUNDAI_KONA_SX2_48
    private val planner = EVRoutePlanner(kona, EnergyConsumptionEstimator(kona))
    private val stations = (20..380 step 20).map {
        StationOnRoute(
            ChargingStation("S$it", "S$it", 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "test"),
            it.toDouble(),
            0.5,
        )
    }

    private fun motorway(km: Int, kmh: Double = 130.0) =
        (0 until km).map { RouteSegment(1.0, kmh, startS = it * 3600 / kmh) }

    private fun plan(route: List<RouteSegment>, soc: Double): ChargePlan = planner.plan(route, soc, stations)

    private fun advise(km: Int, soc: Double, kmh: Double = 130.0): SlowerDrive? {
        val route = motorway(km, kmh)
        return SlowerDrive.advise(route, plan(route, soc)) { plan(it, soc) }
    }

    @Test
    fun aChargeJustAvoidedIsAdvisedOnlyWithoutArrivingLater() {
        val all = (100..380 step 5).mapNotNull { km -> advise(km, 100.0) }
        assertTrue("some trip is just too long at full speed", all.isNotEmpty())
        all.forEach {
            assertTrue(it.stopsAvoided > 0)
            assertTrue(it.savedS >= 0)
            assertTrue(it.slower.feasible)
        }
    }

    @Test
    fun nothingIsSaidOfATripThatNeedsNoChargeOrIsNoFaster() {
        assertNull(advise(60, 100.0))
        assertNull("already slower", advise(250, 60.0, kmh = 90.0))
        val route = motorway(100)
        assertNull(SlowerDrive.advise(route, ChargePlan(false, emptyList(), 0.0, 0.0, 0.0)) { error("not asked") })
    }

    @Test
    fun theRestOfTheRoadIsDrivenLater() {
        val route = listOf(RouteSegment(13.0, 130.0, startS = 0.0), RouteSegment(5.0, 50.0, startS = 360.0))
        val slow = SlowerDrive.capped(route, 110.0)
        assertEquals(110.0, slow[0].speedKmh, 1e-9)
        assertEquals(50.0, slow[1].speedKmh, 1e-9)
        assertEquals(13.0 / 110 * 3600, slow[1].startS, 1e-6)
        assertTrue(SlowerDrive.capped(listOf(RouteSegment(1.0, 130.0)), 110.0).single().startS.isNaN())
    }
}

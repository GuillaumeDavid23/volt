package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.cost.ChargerKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The charge still needed for the level wanted on arriving. */
class ArrivalGoalTest {
    private val kona = VehicleProfile.HYUNDAI_KONA_SX2_48
    private val car = ChargingCar(kona.usableCapacityKwh, kona.dcCurve, kona.maxAcKw)

    private fun session(target: Double, kw: Double = 50.0) =
        ChargeSession(car, ChargerKind.DC, kw, ChargeStart(20.0, 2.0, 0L), target)

    private fun road(points: Double, next: Boolean = false) = RoadAhead(points, 4.0, next)

    @Test
    fun `the level wanted on arriving gives the level to leave with and the time`() {
        val road = road(41.3)
        assertEquals(72, road.leaveAt(30))
        val s = session(72.0)
        val goal = ArrivalGoal.of(s, 52.0, road, 30) as ArrivalGoal.ChargeMore
        assertEquals(72, goal.leaveAt)
        assertEquals("the level asked for is the one said", 30, goal.arrivalPercent)
        assertEquals(s.minutesBetween(52.0, 72.0), goal.minutes.toDouble(), 0.5)
    }

    @Test
    fun `every wanted level is said back as asked`() {
        for (tenths in 0..600) {
            val road = road(tenths / 10.0)
            (5..40).forEach { assertEquals(it, road.arrivalPercent(road.leaveAt(it).toDouble())) }
        }
    }

    @Test
    fun `enough already tells what leaving now gives`() {
        assertEquals(ArrivalGoal.Ready(34), ArrivalGoal.of(session(70.0), 74.6, road(40.0), 30))
    }

    @Test
    fun `one charge that cannot give the level is said with what a full one gives`() {
        assertEquals(ArrivalGoal.OutOfReach(22), ArrivalGoal.of(session(100.0), 50.0, road(77.5), 30))
        assertTrue(ArrivalGoal.of(session(100.0), 50.0, road(130.0), 10).arrivalPercent <= 0)
        // The driver chose the target: the arrival is what follows from it.
        assertEquals(2, ArrivalGoal.of(session(80.0), 50.0, road(77.5)).arrivalPercent)
    }

    @Test
    fun `the road stops at the next planned charge`() {
        val estimator = EnergyConsumptionEstimator(kona)
        val route = List(20) { RouteSegment(10.0, 110.0) }
        val whole = RoadAhead.of(route, null, kona, estimator)!!
        val leg = RoadAhead.of(route, 80.0, kona, estimator)!!
        assertFalse(whole.toNextCharge)
        assertTrue(leg.toNextCharge)
        assertEquals(whole.points * 80 / 200, leg.points, 0.2)
        assertEquals(estimator.routeKwh(route) / kona.usableCapacityKwh * 100, whole.points, 1e-9)
        assertNull(RoadAhead.of(emptyList(), null, kona, estimator))
    }
}

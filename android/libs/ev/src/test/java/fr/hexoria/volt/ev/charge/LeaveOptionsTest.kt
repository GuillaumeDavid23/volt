package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.cost.ChargerKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** « When do you want to leave? »: what each departure gives on the rest of the trip. */
class LeaveOptionsTest {
    private val kona = VehicleProfile.HYUNDAI_KONA_SX2_48
    private val car = ChargingCar(kona.usableCapacityKwh, kona.dcCurve, kona.maxAcKw)
    private val estimator = EnergyConsumptionEstimator(kona)

    private fun session(kind: ChargerKind = ChargerKind.DC, kw: Double = 100.0) =
        ChargeSession(car, kind, kw, ChargeStart(30.0, 2.0, 0L), 80.0)

    private fun trip(km: Int, vararg stops: Double) =
        RestOfTrip(List(km / 10) { RouteSegment(10.0, 110.0) }, stops.map(::station), kona, estimator)

    private fun station(km: Double) = StationOnRoute(
        ChargingStation("s$km", "", 0.0, 0.0, 100.0, setOf(Connector.CCS), source = "test"),
        km,
        0.0,
    )

    @Test
    fun `each departure says its level and its arrival`() {
        val options = LeaveOption.of(session(), 50.0, trip(150))
        assertEquals(0, options.first().minutes)
        assertEquals(50, options.first().leaveAt)
        assertEquals(options.sortedBy { it.minutes }, options)
        assertTrue(options.zipWithNext().all { (a, b) -> b.leaveAt > a.leaveAt })
        assertTrue(options.zipWithNext().all { (a, b) -> b.outcome.arrivalPercent > a.outcome.arrivalPercent })
        assertEquals(100, options.last().leaveAt)
    }

    @Test
    fun `without a charge ahead the first departure that arrives is the earliest`() {
        val options = LeaveOption.of(session(), 40.0, trip(150))
        assertFalse(options.first().outcome.reached)
        val best = LeaveOption.earliest(options)!!
        assertEquals(options.first { it.outcome.keepsReserve }, best)
        val reserve = PlannerPreferences().arrivalMinSocPercent
        assertTrue("never a departure under the reserve", best.outcome.arrival >= reserve)
        assertTrue(best.minutes > 0)
        assertNull(LeaveOption.earliest(LeaveOption.of(session(), 40.0, trip(600))))
    }

    @Test
    fun `charging a little more can drop the next charge`() {
        val options = LeaveOption.of(session(), 60.0, trip(200, 100.0))
        val now = options.first().outcome
        assertEquals(1, now.laterCharges)
        assertTrue(now.laterS > 0)
        val full = options.last().outcome
        assertEquals(0, full.laterCharges)
        assertEquals(0.0, full.laterS, 0.0)
        assertEquals("the road is the same", now.driveS, full.driveS, 1e-6)
        val best = LeaveOption.earliest(options)!!
        assertTrue(options.all { !it.outcome.reached || it.totalS >= best.totalS })
    }

    @Test
    fun `a full battery only offers to leave`() {
        assertEquals(listOf(0), LeaveOption.of(session(), 100.0, trip(100)).map { it.minutes })
    }

    @Test
    fun `on a slow post the usual levels come after the waits`() {
        val options = LeaveOption.of(session(ChargerKind.AC, 7.4), 50.0, trip(100))
        assertEquals(listOf(80, 90, 100), options.takeLast(3).map { it.leaveAt })
        assertTrue(options.last().minutes > 200)
    }

    @Test
    fun `more minutes start from the target or from the level already past it`() {
        val session = session()
        val more = session.targetAfter(5, session.startMs)
        assertTrue(more > session.targetSoc && more <= 100.0)
        val late = session.startMs + 300 * 60_000L
        assertTrue(session.targetAfter(5, late) >= session.progressAt(late).socPercent)
        session.changeTarget(100.0)
        assertEquals(100.0, session.targetAfter(10, session.startMs), 0.0)
    }

    @Test
    fun `a charge that arrives low is advised to go on and a comfortable one is not`() {
        val session = session()
        session.changeTarget(45.0)
        val road = trip(100)
        val advice = LeaveOption.advise(session, 35.0, road)!!
        assertTrue(advice.option.leaveAt > 45)
        assertTrue(advice.longer.minutes in 5..10)
        assertEquals(road.leavingAt(45.0).arrival, advice.longer.planned.arrivalPercent, 1e-9)
        session.changeTarget(55.0)
        assertTrue(LeaveOption.advise(session, 35.0, road) != null)
        val same = List(10) { RouteSegment(10.0, 110.0) }
        val charger = RestOfTrip(same, emptyList(), kona, estimator, chargeThere = true)
        assertNull("the car charges there", LeaveOption.advise(session, 35.0, charger))
        session.changeTarget(80.0)
        assertNull(LeaveOption.advise(session, 35.0, road))
    }

    @Test
    fun `a target that does not arrive is not a plan to compare with`() {
        val session = session()
        session.changeTarget(40.0)
        assertNull(LeaveOption.advise(session, 35.0, trip(200)))
    }

    @Test
    fun `a slow post is not worth the wait`() {
        val session = session(ChargerKind.AC, 7.4)
        session.changeTarget(60.0)
        assertNull(LeaveOption.advise(session, 55.0, trip(100)))
    }
}

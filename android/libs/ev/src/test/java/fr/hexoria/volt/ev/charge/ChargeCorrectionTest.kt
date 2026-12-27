package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.ChargeCorrection.Pace
import fr.hexoria.volt.ev.cost.ChargerKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Levels given during a charge followed without OBD2, or with an adapter that comes and goes. */
class ChargeCorrectionTest {
    private val e208 = VehicleProfile.PEUGEOT_E208_2020
    private val car = ChargingCar(e208.usableCapacityKwh, e208.dcCurve, e208.maxAcKw)
    private val min = 60_000L

    private fun fast(from: Double = 18.0, points: Double = 2.0, kw: Double = 150.0) =
        ChargeSession(car, ChargerKind.DC, kw, ChargeStart(from, points, 0L), 80.0)

    private fun ChargeSession.typed(soc: Double, atMin: Long) = observe(ChargeReading(soc, atMin * min, false))

    private fun ChargeSession.read(soc: Double, atMs: Long) = observe(ChargeReading(soc, atMs, true))

    private fun ChargeSession.at(minutes: Long) = progressAt(minutes * min).socPercent

    @Test
    fun `the level read on the dashboard is the new start at once`() {
        val s = fast()
        val before = s.minutesBetween(s.at(10), 80.0)
        val expected = s.at(10)
        val c = s.typed(expected - 8, 10)!!
        assertEquals(expected, c.expectedPercent, 1e-9)
        assertEquals(expected - 8, s.at(10), 1e-9)
        assertEquals("the charge keeps its start", 0L, s.startMs)
        assertEquals(10.0, s.progressAt(10 * min).elapsedMin, 1e-9)
        assertTrue("more time is needed", s.progressAt(10 * min).remainingMin > before)
        assertTrue("and it goes on", s.at(15) > s.at(10) + 3)
        assertEquals((expected - 8 - 18) / 100 * car.usableKwh, s.progressAt(10 * min).storedKwh, 1e-9)
    }

    /** The true charge gives 40 kW on a station said to give 150: the next level is foreseen. */
    @Test
    fun `a station that gives less is found again from one correction`() {
        val truth = fast(kw = 40.0)
        val s = fast()
        assertEquals(Pace.SLOWER, s.typed(truth.at(15), 15)!!.pace)
        assertEquals(40.0, s.limitKw!!, 0.5)
        assertEquals(truth.at(35), s.at(35), 0.5)
        assertEquals(truth.progressAt(35 * min).remainingMin, s.progressAt(35 * min).remainingMin, 1.0)
    }

    @Test
    fun `the end of the curve is not slowed down twice`() {
        val truth = fast(kw = 40.0)
        val s = fast()
        s.typed(truth.at(15), 15)
        val untouched = fast().minutesBetween(92.0, 97.0)
        assertEquals("above 90 % the car limits itself", untouched, s.minutesBetween(92.0, 97.0), 0.1)
    }

    @Test
    fun `a gap the two levels explain teaches nothing`() {
        // Plugged in with an estimate of ± 6 points: 7 points less may be the start.
        val s = fast(points = 6.0)
        assertEquals(Pace.KEPT, s.typed(s.at(10) - 7, 10)!!.pace)
        assertNull(s.limitKw)
    }

    /** 65 kWh on a 7 kW post that gives 4.6: an hour is not enough to tell, two are. */
    @Test
    fun `a doubt at the first level is settled by the next one`() {
        val big = ChargingCar(65.4, e208.dcCurve, 11.0)
        fun slow(kw: Double) = ChargeSession(big, ChargerKind.AC, kw, ChargeStart(20.0, 2.0, 0L), 80.0)
        val truth = slow(4.6)
        val s = slow(7.4)
        assertEquals(Pace.KEPT, s.typed(truth.at(60), 60)!!.pace)
        assertEquals(Pace.SLOWER, s.typed(truth.at(120), 120)!!.pace)
        assertEquals(4.6, s.limitKw!!, 0.1)
    }

    @Test
    fun `a level corrected in the first minutes was the start and not the pace`() {
        val s = fast(from = 30.0)
        assertEquals(Pace.KEPT, s.typed(18.0, 1)!!.pace)
        val truth = ChargeSession(car, ChargerKind.DC, 150.0, ChargeStart(18.0, 2.0, 1 * min), 80.0)
        assertEquals(Pace.KEPT, s.typed(truth.at(12), 12)!!.pace)
        assertNull(s.limitKw)
        assertEquals(truth.at(20), s.at(20), 0.1)
    }

    @Test
    fun `a level that did not rise is said and not learned`() {
        val s = fast()
        assertEquals(Pace.NONE, s.typed(18.0, 10)!!.pace)
        assertTrue(s.stalled)
        assertNull(s.limitKw)
        // It starts at last: counted from the level that had not moved, not from the plug.
        val late = ChargeSession(car, ChargerKind.DC, 150.0, ChargeStart(18.0, 2.0, 10 * min), 80.0)
        assertEquals(Pace.KEPT, s.typed(late.at(20), 20)!!.pace)
        assertFalse(s.stalled)
        assertNull(s.limitKw)
    }

    @Test
    fun `a charge that starts again is no longer said to be stopped`() {
        val risen = fast().also { it.typed(18.0, 10) }
        assertTrue(risen.stalled)
        risen.typed(20.0, 11)
        assertFalse("too early to judge its pace, not to see it rise", risen.stalled)
        val other = fast().also { it.typed(18.0, 10) }
        other.changeStationPower(50.0, 11 * min)
        assertFalse(other.stalled)
    }

    @Test
    fun `a faster charge lifts the cap and never exceeds the car`() {
        val s = fast()
        s.typed(fast(kw = 40.0).at(15), 15)
        assertNotNull(s.limitKw)
        val from = s.at(15)
        s.typed((from + 25).coerceAtMost(75.0), 25)
        assertNull(s.limitKw)
        assertTrue(s.progressAt(25 * min).powerKw <= car.dcCurve.peakKw)
    }

    @Test
    fun `another power chosen by the driver starts over`() {
        val s = fast()
        s.typed(fast(kw = 40.0).at(15), 15)
        s.changeStationPower(100.0, 16 * min)
        assertNull(s.limitKw)
        assertEquals(100.0, s.stationKw, 0.0)
    }

    @Test
    fun `an old - future or repeated level is ignored`() {
        val s = fast()
        assertNull(s.typed(20.0, 0))
        assertNotNull(s.typed(35.0, 10))
        assertNull(s.typed(35.0, 10))
        assertNull(s.typed(20.0, 9))
        assertNull(s.observe(ChargeReading(140.0, 11 * min, false)))
    }

    /** One reading a minute: each alone says nothing of the pace, together they do. */
    @Test
    fun `an adapter that reads every minute shows a slow station too`() {
        val truth = fast(kw = 40.0)
        val s = fast()
        (1L..20L).forEach { s.read(truth.at(it), it * min) }
        assertEquals(40.0, s.limitKw!!, 5.0)
        // The adapter is lost: the estimate goes on from the last reading.
        assertEquals(truth.at(35), s.at(35), 1.5)
        s.read(truth.at(36), 36 * min)
        assertEquals(truth.at(36), s.at(36), 1e-9)
        assertEquals(0L, s.startMs)
    }

    @Test
    fun `everything learned lasts through a restart`() {
        val s = fast()
        s.typed(fast(kw = 40.0).at(15), 15)
        val again = fast().also { it.restoreProgress(s.encodeProgress()) }
        assertEquals(s.progressAt(40 * min), again.progressAt(40 * min))
        assertEquals(s.lastReading, again.lastReading)
        assertEquals(s.limitKw, again.limitKw)
        val other = ChargeSession(car, ChargerKind.DC, 150.0, ChargeStart(18.0, 2.0, 5L), 80.0)
        val untouched = other.progressAt(40 * min)
        listOf(null, "", "x;y", s.encodeProgress()).forEach(other::restoreProgress)
        assertEquals(untouched, other.progressAt(40 * min))
    }

    @Test
    fun `leaving with a corrected session keeps the correction`() {
        val s = fast()
        val truth = fast(kw = 40.0)
        s.typed(truth.at(15), 15)
        assertEquals(truth.at(25), s.left(25 * min, null).level.socPercent, 0.5)
    }
}

package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.trip.ChargeScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A charge that stops and goes on: nothing is added meanwhile, and the session stays the same. */
class ChargePauseTest {
    private val kona = VehicleProfile.HYUNDAI_KONA_SX2_48
    private val car = ChargingCar(kona.usableCapacityKwh, kona.dcCurve, kona.maxAcKw)

    private fun session() = ChargeSession(car, ChargerKind.DC, 50.0, ChargeStart(20.0, 2.0, 0L), 80.0)

    private fun ChargeSession.soc(minute: Int) = progressAt(minute * MIN).socPercent

    @Test
    fun `the level stays during a pause and goes on after it`() {
        val whole = session()
        val paused = session().apply { pause(10 * MIN) }
        assertEquals(whole.soc(10), paused.soc(40), 1e-9)
        assertEquals(0.0, paused.progressAt(40 * MIN).powerKw, 0.0)
        assertNull(ChargeScreen.of(paused, null, 40 * MIN).departureMs)
        paused.resume(40 * MIN)
        assertEquals(whole.soc(20), paused.soc(50), 0.05)
        assertNotNull(ChargeScreen.of(paused, null, 50 * MIN).departureMs)
    }

    @Test
    fun `a level given during a pause is taken and blames no station`() {
        val session = session().apply { pause(10 * MIN) }
        val found = session.observe(ChargeReading(30.0, 60 * MIN, measured = false))!!
        assertEquals(ChargeCorrection.Pace.KEPT, found.pace)
        assertFalse(session.stalled)
        assertNull(session.limitKw)
        assertEquals(30.0, session.soc(90), 1e-9)
        session.resume(90 * MIN)
        assertTrue(session.soc(100) > 30.0)
        val asExpected = ChargeReading(session.soc(110), 110 * MIN, measured = false)
        assertEquals(ChargeCorrection.Pace.KEPT, session.observe(asExpected)!!.pace)
        assertNull(session.limitKw)
    }

    @Test
    fun `a pause survives a restart and a session saved before it existed is read`() {
        val session = session().apply { pause(10 * MIN) }
        val text = session.encodeProgress()
        val back = session().apply { restoreProgress(text) }
        assertEquals(10 * MIN, back.pausedMs)
        assertEquals(session.soc(40), back.soc(40), 0.0)
        val old = session().apply { restoreProgress(text.substringBeforeLast(';')) }
        assertNull(old.pausedMs)
        assertEquals(session.soc(10), old.soc(10), 0.0)
    }

    @Test
    fun `pausing twice or resuming without a pause changes nothing`() {
        val session = session().apply { resume(5 * MIN) }
        assertEquals(session().soc(10), session.soc(10), 1e-9)
        session.pause(10 * MIN)
        session.pause(30 * MIN)
        assertEquals(10 * MIN, session.pausedMs)
        session.changeStationPower(100.0, 30 * MIN)
        assertEquals(session().soc(10), session.soc(60), 1e-9)
    }

    private companion object {
        const val MIN = 60_000L
    }
}

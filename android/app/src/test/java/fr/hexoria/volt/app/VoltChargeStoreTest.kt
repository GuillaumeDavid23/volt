package fr.hexoria.volt.app

import androidx.core.content.edit
import androidx.preference.PreferenceManager
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeCorrection
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.cost.ChargerKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Alpha 3, milestone J4: a charging session survives an app restart, power changes included. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltChargeStoreTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun clean() {
        PreferenceManager.getDefaultSharedPreferences(app).edit { clear() }
        VoltChargeStore.forgetCacheForTests()
    }

    @Test
    fun sessionIsReplayedAfterRestartWithItsPowerChanges() {
        val t0 = 1_000_000L
        val session = ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 150.0, ChargeStart(20.0, 0.0, t0), 80.0)
        VoltChargeStore.start(app, session)
        VoltChargeStore.changePower(app, session, 50.0, t0 + 10 * MIN)
        VoltChargeStore.changeTarget(app, session, 70.0)
        val expected = session.progressAt(t0 + 30 * MIN)

        VoltChargeStore.forgetCacheForTests()
        val reloaded = VoltChargeStore.active(app)

        assertNotNull(reloaded)
        reloaded!!
        assertEquals(70.0, reloaded.targetSoc, 0.0)
        assertEquals(50.0, reloaded.stationKw, 0.0)
        assertEquals(expected.socPercent, reloaded.progressAt(t0 + 30 * MIN).socPercent, 1e-6)
    }

    /** 48 % on the dashboard while VoltNav expected more: kept after a restart and past the level's own validity. */
    @Test
    fun aTypedLevelStaysTheStartOfTheEstimate() {
        val t0 = System.currentTimeMillis() - 60 * MIN
        val session = ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 100.0, ChargeStart(18.0, 2.0, t0), 80.0)
        VoltChargeStore.start(app, session)
        VoltSetup.manual.restore(35.0, t0 + 15 * MIN)
        VoltVehicle.use(VoltSetup.manual)
        try {
            assertEquals(ChargeCorrection.Pace.SLOWER, VoltChargeStore.sync(app, t0 + 15 * MIN)!!.pace)
            assertNull("once", VoltChargeStore.sync(app, t0 + 16 * MIN))
            val expected = session.progressAt(t0 + 25 * MIN)
            VoltSetup.manual.clear()
            VoltChargeStore.forgetCacheForTests()
            val reloaded = VoltChargeStore.active(app)!!
            assertEquals(35.0, reloaded.progressAt(t0 + 15 * MIN).socPercent, 1e-9)
            assertEquals(expected, reloaded.progressAt(t0 + 25 * MIN))
            assertEquals(t0, reloaded.startMs)
        } finally {
            VoltVehicle.use(null)
            VoltSetup.manual.clear()
        }
    }

    @Test
    fun endingRecordsTheStopForTheTripCostAndClearsTheSession() {
        val session = ChargeSession(VoltChargeStore.car(), ChargerKind.AC, 7.4, ChargeStart(30.0, 5.0, 0L), 80.0)
        VoltChargeStore.start(app, session)

        VoltChargeStore.end(app, ChargeStopEnergy(12.5, 95.0, ChargerKind.AC))
        VoltChargeStore.forgetCacheForTests()

        assertNull(VoltChargeStore.active(app))
        val stops = VoltChargeStore.stops(app)
        assertEquals(1, stops.size)
        assertEquals(12.5, stops[0].storedKwh, 0.0)
        assertEquals(ChargerKind.AC, stops[0].kind)
    }

    @Test
    fun cancellingRecordsNothingAndAGarbledEntryIsIgnored() {
        PreferenceManager.getDefaultSharedPreferences(app).edit { putString("volt_charge_session", "DC;x") }
        assertNull(VoltChargeStore.active(app))

        VoltChargeStore.end(app, null)
        assertTrue(VoltChargeStore.stops(app).isEmpty())
    }

    /** The feedback counted the charges of every trip since it was last asked. */
    @Test
    fun theChargesOfAnotherTripAreNotCounted() {
        charge(1L, "trip-1")
        charge(2L, "trip-1")
        assertEquals("a trip goes on after a charge", 2, VoltChargeStore.stopsOn(app, "trip-1"))
        assertEquals("the next trip has none yet", 0, VoltChargeStore.stopsOn(app, "trip-2"))

        charge(3L, "trip-2")
        assertEquals(1, VoltChargeStore.stopsOn(app, "trip-2"))
        assertEquals("one line per charge of the last trip", 1, VoltChargeStore.stops(app).size)

        charge(4L, null)
        assertEquals("a charge outside a trip is nobody's", 0, VoltChargeStore.stopsOn(app, null))
    }

    private fun charge(startMs: Long, tripId: String?) {
        val start = ChargeStart(30.0, 5.0, startMs)
        VoltChargeStore.start(app, ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 100.0, start, 80.0))
        tripId?.let { VoltChargeStore.adopt(app, it) }
        VoltChargeStore.end(app, ChargeStopEnergy(12.5, 25.0, ChargerKind.DC))
    }

    private companion object {
        const val MIN = 60_000L
    }
}

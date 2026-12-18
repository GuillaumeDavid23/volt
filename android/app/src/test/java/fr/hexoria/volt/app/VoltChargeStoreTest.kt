package fr.hexoria.volt.app

import androidx.core.content.edit
import androidx.preference.PreferenceManager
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

    private companion object {
        const val MIN = 60_000L
    }
}

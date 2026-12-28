package fr.hexoria.volt.app

import androidx.core.content.edit
import androidx.preference.PreferenceManager
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.range.EnergySegment
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The level typed on leaving a charger never teaches the consumption of the way to it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltChargeLearningTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val segments = mutableListOf<EnergySegment>()

    @Before
    fun setUp() {
        VoltGarage.resetForTests()
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        VoltVehicle.use(VoltSetup.manual, VehicleProfile.PEUGEOT_E208_2020)
        VoltSetup.estimate.clear()
        VoltSetup.enterManual(app, 100.0)
        VoltSetup.estimate.onSegment = { segments += it }
    }

    @After
    fun tearDown() {
        VoltSetup.estimate.onSegment = null
        PreferenceManager.getDefaultSharedPreferences(app).edit(commit = true) { clear() }
        VoltChargeStore.forgetCacheForTests()
        VoltGarage.resetForTests()
        VoltSetup.manual.clear()
        VoltSetup.estimate.clear()
        VoltVehicle.use(null)
    }

    @Test
    fun aLevelTypedWithoutAChargeIsLearnedFrom() {
        VoltSetup.enterManual(app, 80.0)
        assertEquals(1, segments.size)
    }

    @Test
    fun aLevelTypedDuringAChargeIsNot() {
        val start = ChargeStart(60.0, 2.0, System.currentTimeMillis() - 600_000)
        VoltChargeStore.start(app, ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 50.0, start, 90.0))
        VoltSetup.enterManual(app, 80.0)
        assertTrue("$segments", segments.isEmpty())
    }
}

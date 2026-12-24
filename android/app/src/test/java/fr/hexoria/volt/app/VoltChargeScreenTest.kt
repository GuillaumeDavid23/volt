package fr.hexoria.volt.app

import android.view.View
import android.widget.FrameLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.R
import fr.hexoria.volt.ev.BaseVehicleDataProvider
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.cost.ChargerKind
import kotlin.math.roundToInt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Alpha 4.5.1 charging stop: the level at, above or below the target before charging, and while charging the measured
 * level against the estimate. No time left is shown once the target is reached, never a negative or absurd one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr-rFR")
class VoltChargeScreenTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private class Fixed(private val battery: BatteryState) : BaseVehicleDataProvider() {
        override fun start() = publish(ConnectionState.CONNECTED, battery)

        override fun stop() = Unit
    }

    @Before
    fun clean() {
        PreferenceManager.getDefaultSharedPreferences(app).edit { clear() }
        VoltChargeStore.forgetCacheForTests()
    }

    @After
    fun tearDown() {
        VoltChargeStore.end(app, null)
        VoltVehicle.use(null)
    }

    @Test
    fun aboveTargetOffersToLeaveOrRaiseWithoutTimeLeft() {
        val v = screen(typed(82.0))
        assertEquals("Objectif déjà atteint", text(v, R.id.volt_charge_reached_title))
        assertFalse(v.findViewById<View>(R.id.volt_prep_charge_time).isShown)
        assertFalse(v.findViewById<View>(R.id.volt_prep_charge_departure_cell).isShown)
        assertEquals("Relever l'objectif à 90 %", text(v, R.id.volt_charge_raise))
        assertEquals("Repartir sans recharger", text(v, R.id.volt_charge_main))
        // Leaving sits in the card, right under the message; the bottom bar steps aside.
        assertTrue(v.findViewById<View>(R.id.volt_charge_leave_inline).isShown)
        assertFalse(v.findViewById<View>(R.id.volt_charge_bar).isShown)
    }

    @Test
    fun levelEqualToTargetCountsAsReached() {
        val v = screen(typed(80.0))
        assertTrue(v.findViewById<View>(R.id.volt_charge_reached_title).isShown)
        assertEquals("Relever l'objectif à 90 %", text(v, R.id.volt_charge_raise))
    }

    @Test
    fun raisingTheTargetShowsTheChargingTimeAgain() {
        val v = screen(typed(82.0))
        v.findViewById<View>(R.id.volt_charge_raise).performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse(v.findViewById<View>(R.id.volt_charge_reached_title).isShown)
        assertTrue(text(v, R.id.volt_prep_charge_time).startsWith("≈ "))
        assertEquals("90 %", text(v, R.id.volt_prep_charge_target))
        assertEquals("Démarrer la recharge", text(v, R.id.volt_charge_main))
        assertTrue(v.findViewById<View>(R.id.volt_charge_bar).isShown)
        assertFalse(v.findViewById<View>(R.id.volt_charge_leave_inline).isShown)
    }

    @Test
    fun targetAboveLevelShowsTimeAndDeparture() {
        val v = screen(typed(82.0), target = 90.0)
        assertTrue(text(v, R.id.volt_prep_charge_time).startsWith("≈ "))
        assertTrue(v.findViewById<View>(R.id.volt_prep_charge_departure_cell).isShown)
        assertFalse(v.findViewById<View>(R.id.volt_charge_raise).isShown)
    }

    @Test
    fun fullBatteryOffersOnlyToLeave() {
        val v = screen(typed(100.0), target = 100.0)
        assertFalse(v.findViewById<View>(R.id.volt_charge_raise).isShown)
        assertEquals("Repartir sans recharger", text(v, R.id.volt_charge_main))
    }

    @Test
    fun noLevelAsksForOne() {
        val v = screen(null)
        assertEquals("Indiquer le niveau", text(v, R.id.volt_prep_charge_update))
        assertFalse(v.findViewById<View>(R.id.volt_prep_charge_cells).isShown)
    }

    @Test
    fun chargingWithoutReadingIsSaidEstimated() {
        val v = screen(null, session = true)
        assertEquals("Temps restant · estimation", text(v, R.id.volt_prep_charge_time_label))
        assertTrue(text(v, R.id.volt_prep_charge_level).startsWith("≈ "))
        assertTrue(text(v, R.id.volt_prep_charge_basis).startsWith("Estimé"))
        assertTrue(v.findViewById<View>(R.id.volt_prep_charge_update).isShown)
    }

    @Test
    fun aCarThatLeftShowsTheChargeUntilThenAndNoTimeLeft() {
        val start = System.currentTimeMillis() - 14 * 60_000L
        val left = start + 4 * 60_000L
        PreferenceManager.getDefaultSharedPreferences(app).edit { putString("volt_charge_left", "$start;;;$left;;") }
        val v = screen(null, session = true, startMs = start)
        val level = VoltChargeStore.active(app)!!.progressAt(left).socPercent.roundToInt()
        assertEquals("≈ $level %", text(v, R.id.volt_prep_charge_level))
        assertFalse(v.findViewById<View>(R.id.volt_prep_charge_time).isShown)
        assertFalse(v.findViewById<View>(R.id.volt_prep_charge_departure_cell).isShown)
    }

    @Test
    fun chargingWithObdReadingIsSaidMeasured() {
        val reading = BatteryState(
            61.0,
            System.currentTimeMillis() - 60_000L,
            DataOrigin.MEASURED,
            source = TelemetrySource.OBD2,
        )
        val v = screen(reading, session = true)
        assertEquals("Temps restant", text(v, R.id.volt_prep_charge_time_label))
        assertEquals("61 %", text(v, R.id.volt_prep_charge_level))
        assertEquals("Niveau mesuré par l'adaptateur OBD2", text(v, R.id.volt_prep_charge_basis))
        assertFalse(v.findViewById<View>(R.id.volt_prep_charge_update).isShown)
    }

    @Test
    fun aPlannedStopKeepsItsPowerAndNeverLessThanItsTarget() {
        val v = screen(typed(9.0), target = 37.0, kw = 120.0)
        assertTrue(v.findViewById<Spinner>(R.id.volt_charge_power).selectedItem.toString().contains("120"))
        assertEquals("40 %", text(v, R.id.volt_prep_charge_target))
    }

    @Test
    fun withoutAPlanTheUsualPowerAndTargetAreOffered() {
        val v = screen(typed(9.0))
        val power = v.findViewById<Spinner>(R.id.volt_charge_power)
        assertEquals(8, power.count)
        assertTrue(power.selectedItem.toString().contains("50"))
        assertEquals("80 %", text(v, R.id.volt_prep_charge_target))
    }

    private fun screen(
        battery: BatteryState?,
        target: Double? = null,
        session: Boolean = false,
        kw: Double? = null,
        startMs: Long = System.currentTimeMillis() - 14 * 60_000L,
    ): View {
        VoltVehicle.use(battery?.let(::Fixed), VehicleProfile.PEUGEOT_E208_2020)
        if (session) {
            val start = ChargeStart(38.0, 2.0, startMs)
            VoltChargeStore.start(app, ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 50.0, start, 80.0))
        }
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        val activity = controller.setup().get()
        activity.intent = VoltChargeActivity.intent(activity, kw, target)
        val container = FrameLayout(activity).apply { id = View.generateViewId() }
        activity.setContentView(container)
        activity.supportFragmentManager.beginTransaction().add(container.id, VoltChargeFragment()).commitNow()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        return container
    }

    private fun text(v: View, id: Int): String = v.findViewById<TextView>(id).text.toString()

    private fun typed(soc: Double): BatteryState =
        ManualVehicleDataProvider().apply { restore(soc, System.currentTimeMillis() - 15 * 60_000L) }.lastBattery!!
}

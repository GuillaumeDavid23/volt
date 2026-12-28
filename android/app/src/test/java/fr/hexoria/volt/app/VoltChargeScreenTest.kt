package fr.hexoria.volt.app

import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.R
import com.google.android.material.slider.Slider
import fr.hexoria.volt.ev.BaseVehicleDataProvider
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.charge.RestOfTrip
import fr.hexoria.volt.ev.charge.RoadAhead
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.garage.GarageVehicle
import kotlin.math.roundToInt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * Alpha 4.5.1 charging stop: the level at, above or below the target before charging, and while charging the measured
 * level against the estimate. No time left is shown once the target is reached, never a negative or absurd one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr-rFR")
class VoltChargeScreenTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val onRoute = VoltRoadAhead.now

    private class Fixed(private val battery: BatteryState) : BaseVehicleDataProvider() {
        override fun start() = publish(ConnectionState.CONNECTED, battery)

        override fun stop() = Unit
    }

    @Before
    fun clean() {
        PreferenceManager.getDefaultSharedPreferences(app).edit { clear() }
        VoltChargeStore.forgetCacheForTests()
        VoltGarage.resetForTests()
    }

    @After
    fun tearDown() {
        VoltRoadAhead.now = onRoute
        VoltChargeStore.end(app, null)
        VoltGarage.resetForTests()
        VoltSetup.manual.clear()
        VoltSetup.estimate.clear()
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
        assertTrue(text(v, R.id.volt_prep_charge_time).first().isDigit())
        assertEquals("90 %", text(v, R.id.volt_prep_charge_target))
        assertEquals("Démarrer la recharge", text(v, R.id.volt_charge_main))
        assertTrue(v.findViewById<View>(R.id.volt_charge_bar).isShown)
        assertFalse(v.findViewById<View>(R.id.volt_charge_leave_inline).isShown)
    }

    @Test
    fun targetAboveLevelShowsTimeAndDeparture() {
        val v = screen(typed(82.0), target = 90.0)
        assertTrue(text(v, R.id.volt_prep_charge_time).first().isDigit())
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
        assertTrue(text(v, R.id.volt_prep_charge_basis).startsWith("Estimé"))
        assertTrue(v.findViewById<View>(R.id.volt_prep_charge_update).isShown)
    }

    private fun View.slide(id: Int, value: Float) {
        val slider = findViewById<Slider>(id)
        // As a finger does: the listeners are told that the driver moved it.
        slider.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), 0)
        slider.layout(0, 0, 1000, 100)
        val x = slider.trackSidePadding + slider.trackWidth * (value - slider.valueFrom) /
            (slider.valueTo - slider.valueFrom)
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP)) {
            slider.dispatchTouchEvent(MotionEvent.obtain(0L, 10L, action, x, 50f, 0))
        }
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    @Test
    fun theLevelWantedOnArrivingSetsTheTargetOfTheCharge() {
        VoltRoadAhead.now = { VoltRoadAhead.Seen(RoadAhead(41.3, 3.2, toNextCharge = false), null) }
        val v = screen(null, session = true)
        assertEquals("Batterie à l'arrivée", text(v, R.id.volt_charge_arrival_title))
        assertEquals("80 % gives 38", "38 %", text(v, R.id.volt_charge_arrival_label))
        v.slide(R.id.volt_charge_arrival, 30f)
        assertEquals(72.0, VoltChargeStore.active(app)!!.targetSoc, 0.0)
        assertEquals("72 %", text(v, R.id.volt_prep_charge_target))
        val said = text(v, R.id.volt_charge_arrival_text)
        assertTrue(said, said.startsWith("Pour y arriver avec 30 %, rechargez encore "))
        assertTrue(said, said.endsWith("jusqu'à 72 %."))
        assertTrue(text(v, R.id.volt_charge_arrival_spread), "± 4" in text(v, R.id.volt_charge_arrival_spread))
        // The other way round: another target says what it gives.
        v.slide(R.id.volt_charge_target, 90f)
        assertEquals("48 %", text(v, R.id.volt_charge_arrival_label))
    }

    @Test
    fun aLevelOneChargeCannotGiveIsSaid() {
        VoltRoadAhead.now = { VoltRoadAhead.Seen(RoadAhead(77.5, 6.0, toNextCharge = true), null) }
        val v = screen(null, session = true)
        assertEquals("Batterie à la prochaine recharge", text(v, R.id.volt_charge_arrival_title))
        v.slide(R.id.volt_charge_arrival, 50f)
        assertEquals(100.0, VoltChargeStore.active(app)!!.targetSoc, 0.0)
        val said = text(v, R.id.volt_charge_arrival_text)
        assertTrue(said, said.startsWith("Impossible en une seule recharge") && "22 %" in said)
    }

    @Test
    fun aDepartureTouchedBecomesTheTarget() {
        val car = VehicleProfile.PEUGEOT_E208_2020
        val route = List(12) { RouteSegment(10.0, 110.0) }
        val trip = RestOfTrip(route, emptyList(), car, EnergyConsumptionEstimator(car))
        VoltRoadAhead.now = { VoltRoadAhead.Seen(RoadAhead(40.0, 4.0, toNextCharge = false), trip) }
        val v = screen(null, session = true)
        val rows = v.findViewById<LinearLayout>(R.id.volt_charge_leave_rows)
        assertEquals("Maintenant", text(rows.getChildAt(0), R.id.volt_leave_when))
        assertTrue(text(rows.getChildAt(1), R.id.volt_leave_when).startsWith("Dans 5 min, à "))
        val then = text(rows.getChildAt(rows.childCount - 1), R.id.volt_leave_then)
        assertTrue(then, then.startsWith("Arrivée vers ") && then.endsWith("sans autre recharge"))
        // One way to set the target at a time: the sliders come when asked for.
        assertFalse(v.findViewById<View>(R.id.volt_charge_target).isShown)
        assertFalse(v.findViewById<View>(R.id.volt_charge_arrival_card).isShown)
        v.findViewById<View>(R.id.volt_charge_tune).performClick()
        assertTrue(v.findViewById<View>(R.id.volt_charge_target).isShown)
        assertTrue(v.findViewById<View>(R.id.volt_charge_arrival_card).isShown)
        assertFalse(v.findViewById<View>(R.id.volt_charge_tune).isShown)
        rows.getChildAt(2).performClick()
        val level = text(rows.getChildAt(2), R.id.volt_leave_level)
        assertEquals(level, text(v, R.id.volt_prep_charge_target))
        assertTrue(rows.getChildAt(2).isSelected)
    }

    @Test
    fun aPauseIsSaidAndUndoneOnTheScreen() {
        val v = screen(null, session = true)
        val button = v.findViewById<View>(R.id.volt_charge_pause)
        assertEquals("Mettre la recharge en pause", text(v, R.id.volt_charge_pause))
        button.performClick()
        assertEquals("Recharge en pause", text(v, R.id.volt_charge_state))
        assertFalse(v.findViewById<View>(R.id.volt_prep_charge_time).isShown)
        assertFalse(v.findViewById<View>(R.id.volt_prep_charge_departure_cell).isShown)
        button.performClick()
        assertTrue(v.findViewById<View>(R.id.volt_prep_charge_time).isShown)
    }

    @Test
    fun aLongerChargeIsAdvisedOnceAndOnlyFollowedWhenTouched() {
        val car = VehicleProfile.PEUGEOT_E208_2020
        val trip = RestOfTrip(List(11) { RouteSegment(10.0, 110.0) }, emptyList(), car, EnergyConsumptionEstimator(car))
        VoltRoadAhead.now = { VoltRoadAhead.Seen(RoadAhead(40.0, 4.0, toNextCharge = false), trip) }
        val enough = screen(null, session = true).findViewById<View>(R.id.volt_charge_advice)
        assertFalse("80 % is enough", enough.isShown)
        upTo = 60.0
        val v = screen(null, session = true)
        val card = v.findViewById<View>(R.id.volt_charge_advice)
        assertTrue(card.isShown)
        assertTrue(text(v, R.id.volt_charge_advice_text).startsWith("Conseil : "))
        val yes = text(v, R.id.volt_charge_advice_yes)
        assertEquals("60 %", text(v, R.id.volt_prep_charge_target))
        v.findViewById<View>(R.id.volt_charge_advice_yes).performClick()
        assertEquals(yes.removePrefix("Prolonger jusqu'à "), text(v, R.id.volt_prep_charge_target))
        assertFalse(card.isShown)
    }

    @Test
    fun withoutARouteNothingIsSaidOfTheArrival() {
        val v = screen(null, session = true)
        assertFalse(v.findViewById<View>(R.id.volt_charge_arrival_card).isShown)
        assertTrue("no departure to choose", v.findViewById<View>(R.id.volt_charge_target).isShown)
    }

    @Test
    fun aCarThatLeftShowsTheChargeUntilThenAndNoTimeLeft() {
        val start = System.currentTimeMillis() - 14 * 60_000L
        val left = start + 4 * 60_000L
        PreferenceManager.getDefaultSharedPreferences(app).edit { putString("volt_charge_left", "$start;;;$left;;") }
        val v = screen(null, session = true, startMs = start)
        val level = VoltChargeStore.active(app)!!.progressAt(left).socPercent.roundToInt()
        assertEquals("$level %", text(v, R.id.volt_prep_charge_level))
        assertFalse(v.findViewById<View>(R.id.volt_prep_charge_time).isShown)
        assertFalse(v.findViewById<View>(R.id.volt_prep_charge_departure_cell).isShown)
    }

    /** « Repartir » on an open charge, then [meanwhile] while the driver reads the dashboard, then « Valider ». */
    private fun leaveThen(meanwhile: (ChargeSession) -> Unit) {
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        val v = screen(null, session = true)
        val session = VoltChargeStore.active(app)!!
        v.findViewById<View>(R.id.volt_charge_main).performClick()
        val picker = ShadowDialog.getLatestDialog()
        meanwhile(session)
        picker.findViewById<Slider>(R.id.volt_battery_picker_slider).value = 61f
        VoltSetup.manual.clear()
        picker.findViewById<View>(R.id.volt_battery_picker_ok).performClick()
    }

    @Test
    fun theLevelTypedAfterTheCarLeftIsKeptWithoutASecondCost() {
        leaveThen { VoltChargeStore.end(app, it.finish(System.currentTimeMillis(), null).stop) }
        assertEquals(61.0, VoltSetup.manual.lastBattery!!.socPercent, 0.0)
        assertEquals(1, VoltChargeStore.stops(app).size)
        assertTrue(ShadowToast.getTextOfLatestToast(), "déjà terminée" in ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun anOldLevelScreenNeverTouchesTheNextCharge() {
        leaveThen {
            VoltChargeStore.end(app, null)
            val start = ChargeStart(30.0, 2.0, it.startMs + 60_000L)
            VoltChargeStore.start(app, ChargeSession(it.car, ChargerKind.AC, 7.4, start, 80.0))
        }
        assertNull("not recorded", VoltSetup.manual.lastBattery)
        assertEquals("still open", 7.4, VoltChargeStore.active(app)!!.stationKw, 0.0)
        assertTrue(VoltChargeStore.stops(app).isEmpty())
    }

    @Test
    fun aLevelReadOnOneCarIsNeverGivenToAnother() {
        leaveThen {
            val other = VehicleProfile.PEUGEOT_E208_2020.copy(id = "other")
            VoltGarage.update(app) { g -> g.put(GarageVehicle.fromProfile(other)).select("other") }
        }
        assertNull(VoltSetup.manual.lastBattery)
        assertEquals("the first car's charge, once", 1, VoltChargeStore.stops(app).size)
    }

    @Test
    fun aDoubtfulDepartureIsLeftToTheDriver() {
        val start = System.currentTimeMillis() - 14 * 60_000L
        PreferenceManager.getDefaultSharedPreferences(app).edit {
            putString("volt_charge_left", "$start;48.0;2.0;;;$start;;;${start + 60_000L}")
        }
        val v = screen(null, session = true, startMs = start)
        assertTrue(text(v, R.id.volt_charge_eta), "ne sait pas" in text(v, R.id.volt_charge_eta))
        assertTrue("the charge goes on", v.findViewById<View>(R.id.volt_prep_charge_time).isShown)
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

    /** Target of the sessions [screen] starts. */
    private var upTo = 80.0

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
            VoltChargeStore.start(app, ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 50.0, start, upTo))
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

    private fun text(v: View, id: Int): String = v.findViewById<TextView>(id).text.toString().replace('\u00a0', ' ')

    private fun typed(soc: Double): BatteryState =
        ManualVehicleDataProvider().apply { restore(soc, System.currentTimeMillis() - 15 * 60_000L) }.lastBattery!!
}

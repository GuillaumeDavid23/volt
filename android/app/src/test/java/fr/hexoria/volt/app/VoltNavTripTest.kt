package fr.hexoria.volt.app

import android.app.Application
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import app.organicmaps.R
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.nav.NavDisplay
import fr.hexoria.volt.ev.nav.NavTripSummary
import fr.hexoria.volt.ev.nav.StopAhead
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "fr-rFR")
class VoltNavTripTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val h = 3600L
    private val m = 60L

    private fun at(hour: Int, minute: Int) = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private val royanStops = listOf(
        StopAhead("Ionity Poitiers Sud", 180.0, 14.0, 45 * m),
        StopAhead("Fastned Niort", 350.0, 12.0, 52 * m),
        StopAhead("Tesla Saintes", 520.0, 15.0, 40 * m),
    )

    /** P0 Royan regression: 02:25 and 9 h 42 including 2 h 17 of charging, not 00:08 and 7 h 24. */
    @Test
    fun royanPanelShowsDestinationArrivalWithCharging() {
        val summary = NavTripSummary.compute(at(16, 43), 7 * h + 25 * m, 612.0, royanStops)
        val obd = BatteryState(62.0, System.currentTimeMillis(), DataOrigin.MEASURED, source = TelemetrySource.OBD2)
        val panel = VoltNavTrip.panel(
            context,
            summary,
            obd,
            VoltNavTrip.Destination(15.0, planned = true, level = VoltNavBattery.Level.NORMAL),
        )
        assertEquals("02:25", panel.arrivalClock)
        assertEquals(9 * h + 42 * m, panel.totalSeconds)
        assertEquals("dont 2\u00A0h\u00A017 de recharge", panel.chargeNote)
        assertEquals("62\u00A0%", panel.socNow)
        assertEquals("OBD2", panel.socNowSource)
        assertEquals("15\u00A0%", panel.socDest)
        assertEquals("à l'arrivée · prévu", panel.socDestLabel)
        assertEquals("Ionity Poitiers Sud", panel.nextName)
        assertEquals("180\u00A0km · 14 % prévus · arr. 18:53 · 45\u00A0min de recharge", panel.nextDetail)
        assertEquals(NavDisplay.EnergyLayout.TRIO, panel.energy)
        // Alpha 4.5.1 trio: the source once beside « now », the stop's short name and distance, « planned » once.
        assertEquals("maintenant · OBD2", panel.trioNowLabel)
        assertEquals("Ionity Poitiers Sud", panel.nextCellLabel)
        assertEquals("dans 180\u00A0km", panel.nextCellDetail)
        assertEquals("à l'arrivée", panel.trioDestLabel)
        assertEquals("Recharge et arrivée\u00A0: niveaux prévus", panel.trioNote)
        // Notification: same order as the trio, now / next charge (the step line) / arrival.
        val lines = VoltNavTrip.notificationLines(context, panel)
        assertEquals("Batterie 62\u00A0% (OBD2)", lines[0])
        assertEquals("Prochaine recharge\u00A0: Ionity Poitiers Sud · 180\u00A0km · 14 % prévus", lines[1])
        assertEquals("15\u00A0% à l'arrivée · prévu", lines[2])
    }

    @Test
    fun estimatesAndTypedLevelsAreNeverShownAsMeasured() {
        val summary = NavTripSummary.compute(at(10, 0), 3600, 80.0, emptyList())
        val manual = BatteryState(38.0, System.currentTimeMillis(), DataOrigin.MANUAL, source = TelemetrySource.MANUAL)
        val panel = VoltNavTrip.panel(
            context,
            summary,
            manual,
            VoltNavTrip.Destination(19.0, planned = false, level = VoltNavBattery.Level.NORMAL),
        )
        assertEquals("manuel", panel.socNowSource)
        assertEquals("à l'arrivée · estimé", panel.socDestLabel)
        assertNull(panel.chargeNote)
        assertNull(panel.nextName)
        val estimated = BatteryState(40.0, System.currentTimeMillis(), DataOrigin.ESTIMATED)
        assertEquals("estimé", VoltNavTrip.panel(context, summary, estimated, null).socNowSource)
    }

    @Test
    fun noReadingNoBatteryAndInsufficientIsSaid() {
        val summary = NavTripSummary.compute(at(10, 0), 3600, 80.0, emptyList())
        val panel = VoltNavTrip.panel(
            context,
            summary,
            null,
            VoltNavTrip.Destination(null, planned = false, level = VoltNavBattery.Level.ALERT),
        )
        assertNull(panel.socNow)
        assertNull(panel.socDest)
        assertEquals("Recharge nécessaire avant l'arrivée", panel.socDestLabel)
        assertEquals(emptyList<String>(), VoltNavTrip.notificationLines(context, panel))
    }

    @Test
    fun restoredTripSaysChargingIsNotCounted() {
        val summary = NavTripSummary.compute(at(10, 0), 3600, 80.0, listOf(StopAhead("A", 20.0, null, null)))
        val panel = VoltNavTrip.panel(context, summary, null, null)
        assertEquals("hors temps de recharge", panel.chargeNote)
        assertEquals("20\u00A0km · arr. 10:15", panel.nextDetail)
        // Plan detail lost: the cell shows the distance, never an invented level.
        assertEquals("20\u00A0km", panel.nextCellValue)
    }

    @Test
    fun panelViewHidesWhatIsUnknown() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.MwmTheme)
        val root = LayoutInflater.from(activity).inflate(R.layout.layout_nav_bottom, null)
        val summary = NavTripSummary.compute(at(16, 43), 7 * h + 25 * m, 612.0, royanStops)
        VoltNavPanelView.bind(root, VoltNavTrip.panel(activity, summary, null, null))
        assertEquals(View.GONE, root.findViewById<View>(R.id.volt_nav_battery).visibility)
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.volt_nav_next_stop).visibility)
        assertEquals(
            "dont 2\u00A0h\u00A017 de recharge",
            root.findViewById<TextView>(R.id.volt_nav_duration_label).text,
        )
        VoltNavPanelView.bind(root, null)
        assertEquals(View.GONE, root.findViewById<View>(R.id.volt_nav_next_stop).visibility)
        // Nothing to add under the time left: no « Duration » label repeating it.
        assertEquals(View.GONE, root.findViewById<TextView>(R.id.volt_nav_duration_label).visibility)
    }

    @Test
    fun backOffersTheThreeChoicesAndBackMeansContinue() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.MwmTheme)
        val chosen = mutableListOf<VoltNavBack.Choice>()
        val dialog = VoltNavBack.ask(activity) { chosen += it }
        shadowOf(Looper.getMainLooper()).idle()
        val buttons = listOf(R.id.volt_nav_stop_continue, R.id.volt_nav_stop_keep, R.id.volt_nav_stop_end)
            .map { dialog.findViewById<Button>(it)!! }
        assertEquals(
            listOf("Continuer", "Arrêter et garder la destination", "Terminer le trajet"),
            buttons.map { it.text.toString() },
        )
        // Asking again while shown does not stack a second dialog.
        assertTrue(VoltNavBack.ask(activity) {} === dialog)
        buttons[1].performClick()
        assertFalse(dialog.isShowing)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(VoltNavBack.Choice.STOP_KEEP_ROUTE), chosen)
        // Dismissed by back: nothing is chosen, guidance goes on.
        val again = VoltNavBack.ask(activity) { chosen += it }
        again.cancel()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, chosen.size)
    }

    private fun fuel(level: Double, provenance: Provenance, km: Int?) =
        VoltNavTrip.fuel(context, Sourced(level, provenance), km)

    /** A plug-in hybrid has two tanks: the fuel one was nowhere in the guidance (emulator, 26/12). */
    @Test
    fun theFuelLeftIsShownWithWhereItComesFrom() {
        val shown = fuel(9.6, Provenance.ESTIMATED, 120)!!
        assertEquals("10\u00A0l", shown.liters)
        assertEquals("estimé · ≈ 120 km de carburant", shown.detail)
        assertFalse(shown.low)
        assertTrue(fuel(3.0, Provenance.MANUAL, 40)!!.low)
        assertEquals("manuel", fuel(10.0, Provenance.MANUAL, null)!!.detail)
        assertNull(fuel(10.0, Provenance.UNKNOWN, 120))
    }
}

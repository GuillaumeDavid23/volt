package fr.hexoria.volt.app.ui

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.children
import androidx.core.view.isVisible
import app.organicmaps.R
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.trip.BackupCharger
import fr.hexoria.volt.ev.trip.SlowerDrive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The speed that saves a charge and the backup of each charger, in the preparation (asked by the driver, 27/12). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "fr-rFR-w412dp-h915dp-xxhdpi")
class VoltAdviceTextTest {
    private val activity = Robolectric.buildActivity(AppCompatActivity::class.java)
        .apply { get().setTheme(R.style.MwmTheme) }.setup().get()
    private val oneCharge = VoltTripSamples.oneChargeInput()
    private val stop = oneCharge.sheet!!.shown!!.stops.first().charge

    @Before
    fun collapsed() = VoltTripSheetView.collapseAll()

    private fun slower(savedS: Double, avoided: Int = 1) = SlowerDrive(
        110,
        ChargePlan(true, List(avoided) { stop }, 15.0, 3600.0 + savedS, 0.0),
        ChargePlan(true, emptyList(), 12.0, 3600.0, 0.0),
    )

    private fun String.plain() = replace('\u00A0', ' ').replace('\u202F', ' ')

    @Test
    fun theSpeedSaysWhatItSavesAndThatItIsEstimated() {
        assertEquals(
            "À 110 km/h au plus, une recharge de moins et 7 min de gagnées (estimation)",
            VoltAdviceText.slower(activity, slower(7.9 * 60)).plain(),
        )
        assertEquals(
            "À 110 km/h au plus, 2 recharges de moins sans arriver plus tard (estimation)",
            VoltAdviceText.slower(activity, slower(100.0, avoided = 2)).plain(),
        )
    }

    @Test
    fun theBackupSaysWhereAndWithWhatLevelOrThatThereIsNone() {
        val further = stop.stationOnRoute.copy(routeKm = 108.0)
        assertEquals(
            "Secours : Aire de Beaune, 12 km après · arrivée 9 %",
            VoltAdviceText.backup(activity, BackupCharger(further, 12.2, 9.4)).plain(),
        )
        assertEquals(
            "Secours : aucune autre borne connue à portée plus loin",
            VoltAdviceText.backup(activity, null).plain(),
        )
    }

    @Test
    fun theSheetShowsBothOnlyOnceTheyAreKnown() {
        val panel = VoltPlanningPanel.inflate(activity)
        VoltTripSheetView.bind(panel, panel, oneCharge, object : VoltTripSheetView.Actions {})
        assertFalse(panel.findViewById<View>(R.id.volt_trip_slower).isVisible)
        assertFalse(texts(panel).any { "Secours" in it })

        val further = stop.stationOnRoute.copy(routeKm = 108.0)
        val told = oneCharge.copy(
            slower = VoltAdviceText.slower(activity, slower(420.0)),
            backup = { VoltAdviceText.backup(activity, BackupCharger(further, 12.2, 9.4)) },
        )
        VoltTripSheetView.bind(panel, panel, told, object : VoltTripSheetView.Actions {})
        assertTrue(panel.findViewById<View>(R.id.volt_trip_slower).isVisible)
        assertEquals(1, texts(panel).count { "Secours" in it })
    }

    private fun texts(v: View): List<String> = when {
        !v.isVisible -> emptyList()
        v is TextView -> listOf(v.text.toString())
        v is ViewGroup -> v.children.flatMap { texts(it) }.toList()
        else -> emptyList()
    }
}

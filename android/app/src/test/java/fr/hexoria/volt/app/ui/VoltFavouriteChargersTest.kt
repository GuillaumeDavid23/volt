package fr.hexoria.volt.app.ui

import android.content.DialogInterface
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.view.isVisible
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltFavouriteChargers
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.trip.TripSheet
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
import org.robolectric.shadows.ShadowDialog

/** « Préférer cette borne », from the place page and the charger sheet, and its list in the charging choices. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr-rFR-w412dp-h915dp-xxhdpi")
class VoltFavouriteChargersTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val car = GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)
    private val station = VoltChargerSample.summary().station

    private fun mine() = VoltGarage.selected(app)!!.chargeChoice.favouriteStations

    @Before
    fun setUp() {
        VoltGarage.resetForTests()
        VoltGarage.update(app) { it.put(car).select(car.id) }
    }

    @After
    fun tearDown() {
        ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.dismiss()
        idle()
        VoltGarage.resetForTests()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun screen() = Robolectric.buildActivity(AppCompatActivity::class.java).apply {
        get().setTheme(R.style.MwmTheme)
    }.setup().get()

    private fun dialog() = ShadowDialog.getLatestDialog() as AlertDialog

    private fun views(root: View): Sequence<View> = sequence {
        yield(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) yieldAll(views(root.getChildAt(i)))
    }

    @Test
    fun thePlacePagePrefersAndForgetsTheCharger() {
        val ctx = ContextThemeWrapper(app, R.style.MwmTheme)
        val card = LayoutInflater.from(ctx).inflate(R.layout.volt_place_charger, null)
        VoltChargerSample.render(card)
        val button = card.findViewById<TextView>(R.id.volt_charger_favourite)
        assertTrue(button.isVisible)
        assertEquals("Préférer cette borne", button.text.toString())
        button.performClick()
        assertEquals(setOf(station.id), mine().keys)
        assertEquals("Ne plus préférer cette borne", button.text.toString())
        button.performClick()
        assertTrue(mine().isEmpty())
    }

    @Test
    fun aChargerNoTripUsesIsNotOffered() {
        assertTrue(VoltFavouriteChargers.canPrefer(app, station))
        val slow = station.copy(id = "slow", maxPowerKw = 22.0)
        assertFalse(VoltFavouriteChargers.canPrefer(app, slow))
        // Preferred before, when it was faster: it can still be taken off.
        VoltFavouriteChargers.toggle(app, slow)
        assertTrue(VoltFavouriteChargers.canPrefer(app, slow))
    }

    @Test
    fun theChargerSheetPrefersItAndSaysSo() {
        val step = VoltTripSamples.royanInput().sheet!!.steps.filterIsInstance<TripSheet.Step.Charge>().first()
        val id = step.stop.charge.stationOnRoute.station.id
        fun text() = dialog().findViewById<TextView>(android.R.id.message)!!.text.toString()
        VoltStopSheet.show(screen(), step, full = true)
        idle()
        assertFalse(text(), text().contains("Une de vos bornes préférées"))
        dialog().getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        idle()
        assertEquals(setOf(id), mine().keys)
        VoltStopSheet.show(screen(), step)
        idle()
        assertTrue(text(), text().contains("Une de vos bornes préférées"))
    }

    @Test
    fun savingTheOtherChoicesKeepsThem() {
        val kept = car.copy(chargeChoice = ChargeChoicePrefs(favouriteStations = mapOf("FR1" to "Aire du Test")))
        VoltGarage.update(app) { it.put(kept) }
        VoltChargeChoiceDialog.show(screen(), kept)
        val shown = views(dialog().window!!.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()
        assertTrue("$shown", "Aire du Test" in shown)
        dialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        idle()
        assertEquals(mapOf("FR1" to "Aire du Test"), mine())
    }
}

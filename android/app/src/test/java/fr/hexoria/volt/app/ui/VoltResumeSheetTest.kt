package fr.hexoria.volt.app.ui

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.trip.ResumeCard
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** « Resume the trip? »: short, one main action, and a trip never given up by accident. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "fr-rFR-w412dp-h915dp-xxhdpi")
class VoltResumeSheetTest {
    private class FakeTrip(
        var battery: ResumeCard.Battery?,
        val charge: ResumeCard.Charge? = null,
        val interruptedAtMs: Long? = null,
    ) : VoltResumeSheet.Trip {
        val answers = mutableListOf<String>()

        override fun card() = ResumeCard("Hôpital", "Arrêt de bus", 27.0, 1_740L, 0, battery, charge, interruptedAtMs)

        override fun resume() {
            answers += "resume"
        }

        override fun abandon() {
            answers += "abandon"
        }
    }

    private val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        .apply { get().setTheme(R.style.MwmTheme) }.setup()

    @Before
    @After
    fun forgetTheCar() = VoltGarage.resetForTests()

    private fun show(trip: FakeTrip): Sheet {
        VoltResumeSheet.show(controller.get(), trip)
        shadowOf(Looper.getMainLooper()).idle()
        return Sheet(ShadowDialog.getLatestDialog())
    }

    private class Sheet(val dialog: android.app.Dialog) {
        fun view(id: Int): View = dialog.findViewById(id)

        fun text(id: Int) = view(id).let { if (it.isVisible) (it as TextView).text.toString() else null }

        fun texts(v: View = dialog.window!!.decorView): List<String> = when {
            !v.isVisible -> emptyList()
            v is TextView -> listOf(v.text.toString())
            v is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
            else -> emptyList()
        }
    }

    @Test
    fun itSaysOnlyWhatIsNeeded() {
        val d = show(FakeTrip(ResumeCard.Battery(72, estimated = false)))
        assertEquals(
            listOf(
                "Trajet interrompu",
                "Hôpital",
                "Arrêt de bus",
                "Reste 27 km · 29\u00A0min",
                "72 %",
                "Reprendre",
                "Nouveau trajet",
            ),
            d.texts(),
        )
    }

    @Test
    fun itSaysWhenTheTripAndItsChargeStopped() {
        val now = System.currentTimeMillis()
        val charge = ResumeCard.Charge(now - 40 * MIN, 80)
        val d = show(FakeTrip(null, charge, now - 25 * MIN))
        assertEquals("Trajet interrompu il y a 25 min", d.text(R.id.volt_resume_label))
        assertTrue(d.view(R.id.volt_resume_charge).isVisible)
        assertEquals("Recharge commencée il y a 40 min", d.text(R.id.volt_resume_charge_title))
        assertEquals(
            "Objectif 80\u00A0%. Vous confirmerez le niveau avant de repartir.",
            d.text(R.id.volt_resume_charge_text),
        )
    }

    @Test
    @Config(application = VoltAppStartTest.NoCoreApplication::class)
    fun itNamesTheCarOfTheTrip() {
        VoltGarage.update(controller.get()) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        val d = show(FakeTrip(null))
        assertEquals(VoltGarage.selected(controller.get())!!.name, d.text(R.id.volt_resume_vehicle))
    }

    @Test
    fun anEstimateIsMarkedAndAnUnknownLevelIsAbsent() {
        val trip = FakeTrip(ResumeCard.Battery(72, estimated = true))
        val d = show(trip)
        assertEquals("72 % estimés", d.text(R.id.volt_resume_battery))
        trip.battery = null
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertEquals(null, d.text(R.id.volt_resume_battery))
        // The OBD2 adapter answers while the sheet waits.
        trip.battery = ResumeCard.Battery(71, estimated = false)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertEquals("71 %", d.text(R.id.volt_resume_battery))
    }

    @Test
    fun resumingClosesTheSheet() {
        val trip = FakeTrip(null)
        val d = show(trip)
        d.view(R.id.volt_resume_yes).performClick()
        assertEquals(listOf("resume"), trip.answers)
        assertFalse(d.dialog.isShowing)
    }

    @Test
    fun aNewTripIsConfirmedFirst() {
        val trip = FakeTrip(null)
        val d = show(trip)
        d.view(R.id.volt_resume_new).performClick()
        assertTrue(d.view(R.id.volt_resume_confirm).isVisible)
        assertFalse(d.view(R.id.volt_resume_offer).isVisible)
        assertEquals("Abandonner le trajet vers Hôpital ?", d.text(R.id.volt_resume_confirm_title))
        d.view(R.id.volt_resume_keep).performClick()
        assertTrue(d.view(R.id.volt_resume_offer).isVisible)
        assertTrue(d.dialog.isShowing)
        assertTrue(trip.answers.isEmpty())

        d.view(R.id.volt_resume_new).performClick()
        d.view(R.id.volt_resume_abandon).performClick()
        assertEquals(listOf("abandon"), trip.answers)
        assertFalse(d.dialog.isShowing)
    }

    @Test
    fun neitherBackNorARotationAnswers() {
        val trip = FakeTrip(null)
        val d = show(trip)
        @Suppress("DEPRECATION")
        d.dialog.onBackPressed()
        assertTrue(d.dialog.isShowing)
        controller.pause().stop().destroy()
        assertFalse(d.dialog.isShowing)
        assertTrue(trip.answers.isEmpty())
    }

    @Test
    fun aSecondOfferReplacesTheFirst() {
        val first = show(FakeTrip(null))
        val second = show(FakeTrip(null))
        assertFalse(first.dialog.isShowing)
        assertTrue(second.dialog.isShowing)
    }

    private companion object {
        const val MIN = 60_000L
    }
}

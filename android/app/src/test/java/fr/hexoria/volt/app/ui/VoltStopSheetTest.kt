package fr.hexoria.volt.app.ui

import android.app.Application
import android.content.DialogInterface
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.ev.trip.TripSheet
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** The charger sheet opens on what decides, keeps the rest one touch away, and survives day turning to night. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "fr-rFR-w412dp-h915dp-xxhdpi")
class VoltStopSheetTest {
    private val sheet = VoltTripSamples.royanInput().sheet!!
    private val step = sheet.steps.filterIsInstance<TripSheet.Step.Charge>().first()

    private fun screen() =
        Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }.setup()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun latest() = ShadowDialog.getLatestDialog() as AlertDialog

    private fun text() = latest().findViewById<TextView>(android.R.id.message)!!.text.toString()

    @After
    fun close() {
        ShadowDialog.getLatestDialog()?.takeIf { it.window!!.decorView.isAttachedToWindow }?.dismiss()
        idle()
    }

    @Test
    fun opensOnWhatDecides() {
        VoltStopSheet.show(screen().get(), step)
        idle()
        assertTrue(text(), text().contains("Disponibilité inconnue : à vérifier sur place."))
        assertFalse(text(), text().contains("Source :"))
        assertFalse(text(), text().contains("Accès vérifié"))
        val short = text().length
        latest().getButton(DialogInterface.BUTTON_NEUTRAL).performClick()
        idle()
        assertTrue(text(), text().contains("Source : données ouvertes IRVE"))
        assertTrue(text(), text().length > short)
        assertEquals(View.GONE, latest().getButton(DialogInterface.BUTTON_NEUTRAL).visibility)
    }

    @Test
    fun comesBackOnTheRebuiltScreen() {
        val screen = screen()
        VoltStopSheet.show(screen.get(), step, full = true)
        idle()
        val before = latest()
        val old = screen.get()
        screen.recreate()
        idle()
        assertTrue(old.isChangingConfigurations)
        // Android takes the windows of a destroyed screen away; Robolectric leaves them.
        val decor = before.window!!.decorView
        if (decor.isAttachedToWindow) old.windowManager.removeViewImmediate(decor)
        val panel = View(screen.get())
        VoltStopSheet.restore(panel, null)
        assertSame(before, latest())
        VoltStopSheet.restore(panel, sheet)
        idle()
        assertNotSame(before, latest())
        assertTrue(latest().isShowing)
        assertTrue(text(), text().contains("Source :"))
    }

    @Test
    fun staysClosedOnceClosed() {
        val screen = screen()
        VoltStopSheet.show(screen.get(), step)
        idle()
        val closed = latest()
        closed.dismiss()
        idle()
        VoltStopSheet.restore(View(screen.get()), sheet)
        assertSame(closed, latest())
        assertFalse(closed.isShowing)
    }
}

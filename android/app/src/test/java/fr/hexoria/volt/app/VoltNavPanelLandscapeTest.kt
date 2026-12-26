package fr.hexoria.volt.app

import android.app.Application
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.app.ui.VoltNavScenes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** In landscape the opened guidance panel leaves at least half of its room to the commands, battery kept. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "fr-rFR-w915dp-h412dp-land-xhdpi")
class VoltNavPanelLandscapeTest {
    private fun panel(expanded: Boolean, fill: (View) -> Unit = { VoltNavScenes.fillRoyan(it) }): AppCompatActivity {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java)
            .apply { get().setTheme(R.style.MwmTheme) }.setup().get()
        VoltNavScenes.nav(a, expanded, fill)
        return a
    }

    private fun AppCompatActivity.shown(id: Int) = findViewById<View>(id)?.isShown == true

    @Test
    fun openTheCommandsHaveHalfOfTheRoom() {
        val a = panel(expanded = true)
        val header = a.findViewById<View>(R.id.line_frame)
        val sheet = a.findViewById<View>(R.id.nav_bottom_frame).parent as View
        assertTrue("${header.height} of ${sheet.height}", header.height * 2 <= sheet.height)
        assertTrue(a.shown(R.id.volt_nav_battery) || a.shown(R.id.volt_nav_energy_trio))
        assertEquals(180f, a.findViewById<View>(R.id.volt_nav_more).rotation, 0f)
    }

    /** At 200 % too there is room to scroll down to « Arrêter »; the battery is back in the folded panel. */
    @Test
    fun openInLargeTextTheCommandsCanBeScrolled() {
        RuntimeEnvironment.setFontScale(2f)
        val a = panel(expanded = true)
        val header = a.findViewById<View>(R.id.line_frame)
        val sheet = a.findViewById<View>(R.id.nav_bottom_frame).parent as View
        val button = (48 * a.resources.displayMetrics.density).toInt()
        assertTrue("${header.height} of ${sheet.height}", sheet.height - header.height >= 2 * button)
        assertTrue(a.shown(R.id.time_estimate))
        assertTrue(panel(expanded = false).shown(R.id.volt_nav_battery))
    }

    @Test
    fun foldedTheHeaderKeepsItsThreeLevels() {
        assertTrue(panel(expanded = false).shown(R.id.volt_nav_energy_trio))
    }

    /** The tank is in the folded panel or with the commands: always one of them, never both, battery or not. */
    @Test
    fun theFuelLeftAlwaysHasItsPlace() {
        for (scale in listOf(1f, 2f)) {
            RuntimeEnvironment.setFontScale(scale)
            for (battery in listOf(true, false)) {
                for (open in listOf(true, false)) {
                    val a = panel(open) { VoltNavScenes.fillPlugIn(it, battery) }
                    val header = a.findViewById<View>(R.id.volt_nav_fuel).visibility == View.VISIBLE
                    val commands = a.findViewById<View>(R.id.volt_nav_fuel_open).visibility == View.VISIBLE
                    assertTrue("$scale $battery $open", header != commands)
                }
            }
        }
    }
}

package fr.hexoria.volt.app

import android.app.Application
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import app.organicmaps.R
import fr.hexoria.volt.app.ui.VoltScreenshots
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** « Voir tout le trajet » : there with a built route, in every layout, and never over the recording button. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class VoltWholeTripButtonTest {
    private fun root(): View {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }
            .setup().get()
        a.setContentView(R.layout.map_buttons_layout_regular)
        a.findViewById<View>(R.id.track_recording_status).isVisible = false
        return a.window.decorView.also { VoltScreenshots.capture(it) }
    }

    private fun shows(root: View, ready: Boolean): Int {
        VoltNavButtons.wholeTrip(root, ready)
        VoltScreenshots.capture(root)
        VoltNavButtons.wholeTrip(root, ready)
        return root.findViewById<View>(R.id.volt_whole_trip).visibility
    }

    @Test
    fun onlyWithABuiltRoute() {
        val root = root()
        assertEquals(View.GONE, shows(root, ready = false))
        assertEquals(View.VISIBLE, shows(root, ready = true))
        assertEquals(View.GONE, shows(root, ready = false))
    }

    @Test
    @Config(qualifiers = "w915dp-h412dp-land-xhdpi")
    fun alsoInLandscape() = assertEquals(View.VISIBLE, shows(root(), ready = true))

    @Test
    @Config(qualifiers = "w640dp-h320dp-land-xhdpi")
    fun alsoOnAShortLandscapeScreen() = assertEquals(View.VISIBLE, shows(root(), ready = true))

    @Test
    fun hidesWithoutRoomThenComesBack() {
        val root = root()
        shows(root, ready = true)
        val button = root.findViewById<View>(R.id.volt_whole_trip)
        val column = root.findViewById<View>(R.id.map_buttons_inner_right)
        column.translationY = -VoltMapArea.box(button).top.toFloat() - 1
        assertEquals(View.INVISIBLE, shows(root, ready = true))
        column.translationY = 0f
        assertEquals(View.VISIBLE, shows(root, ready = true))
    }

    @Test
    fun staysBelowTheRecordingButton() {
        val root = root()
        shows(root, ready = true)
        val recording = root.findViewById<View>(R.id.track_recording_status).apply { isVisible = true }
        VoltScreenshots.capture(root)
        val button = root.findViewById<View>(R.id.volt_whole_trip)
        val column = root.findViewById<View>(R.id.map_buttons_inner_right)
        column.translationY = (VoltMapArea.box(recording).bottom - VoltMapArea.box(button).top - 1).toFloat()
        assertEquals(View.INVISIBLE, shows(root, ready = true))
    }
}

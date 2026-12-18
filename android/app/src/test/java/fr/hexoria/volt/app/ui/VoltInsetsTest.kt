package fr.hexoria.volt.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import app.organicmaps.R
import app.organicmaps.util.WindowInsetUtils
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * V3 (Alpha 4 campaigns): in landscape the Volt screens ran under the side cutout and the navigation bar. A cutout on
 * the left, the 3-button bar on the right and a status bar on top, as on a landscape phone.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w892dp-h412dp-land-xxhdpi")
class VoltInsetsTest {
    private val landscape = WindowInsetsCompat.Builder()
        .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS, 0, 0))
        .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, NAV, 0))
        .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(CUTOUT, 0, 0, 0))
        .build()

    private fun activity(): AppCompatActivity = Robolectric.buildActivity(AppCompatActivity::class.java).get().apply {
        setTheme(R.style.MwmTheme)
    }

    @Test
    fun contentUnderAToolbarClearsTheSidesAndKeepsItsOwnPadding() {
        val view = ScrollView(activity()).apply { setPadding(BASE, BASE, BASE, BASE) }
        VoltInsets.belowToolbar(view)
        repeat(2) { ViewCompat.dispatchApplyWindowInsets(view, landscape) } // a rotation must not add twice
        assertEquals(BASE + CUTOUT, view.paddingLeft)
        assertEquals(BASE, view.paddingTop) // the toolbar already took the status bar
        assertEquals(BASE + NAV, view.paddingRight)
        assertEquals(BASE, view.paddingBottom)
        assertFalse(view.clipToPadding)
    }

    @Test
    fun aScreenWithoutToolbarClearsTheStatusBarToo() {
        val view = ScrollView(activity())
        VoltInsets.wholeScreen(view)
        ViewCompat.dispatchApplyWindowInsets(view, landscape)
        assertEquals(
            listOf(CUTOUT, STATUS, NAV, 0),
            listOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom),
        )
    }

    @Test
    fun aVoltFragmentShownUnderTheToolbarGetsTheInsets() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        val activity = controller.get().apply { setTheme(R.style.MwmTheme) }
        controller.create()
        val container = FrameLayout(activity).apply { id = View.generateViewId() }
        activity.setContentView(container)
        VoltInsets.belowToolbar(activity.supportFragmentManager)
        val volt = PlainFragment()
        activity.supportFragmentManager.beginTransaction().add(container.id, volt).commitNow()
        controller.start().resume()
        ViewCompat.dispatchApplyWindowInsets(volt.requireView(), landscape)
        assertEquals(CUTOUT, volt.requireView().paddingLeft)
        assertEquals(NAV, volt.requireView().paddingRight)
    }

    /**
     * Before/after PNGs of the vehicle screen in landscape with a left cutout and a right 3-button bar, drawn as dark
     * bands. Skipped unless VOLT_SCREENSHOTS_DIR is set (see [VoltScreenshots]).
     */
    @Test
    fun landscapeVehicleScreenBeforeAndAfter() {
        val dir = System.getenv("VOLT_SCREENSHOTS_DIR")?.let(::File)
        assumeTrue("VOLT_SCREENSHOTS_DIR not set", dir != null)
        dir!!.mkdirs()
        for (fixed in listOf(false, true)) {
            val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
            val host = controller.get().apply { setTheme(R.style.MwmTheme) }
            controller.setup()
            // Edge to edge, as BaseMwmFragmentActivity enables it.
            WindowCompat.setDecorFitsSystemWindows(host.window, false)
            if (fixed) VoltInsets.belowToolbar(host.supportFragmentManager)
            val fragment = fr.hexoria.volt.app.VoltVehicleFragment()
            VoltScreenshots.fragmentScreen(host, R.string.volt_vehicle_title, fragment)
            // As in BaseToolbarActivity: the toolbar clears the bars in both shots.
            toolbarOf(host.window.decorView)?.let {
                ViewCompat.setOnApplyWindowInsetsListener(it, WindowInsetUtils.PaddingInsetsListener.excludeBottom())
            }
            ViewCompat.dispatchApplyWindowInsets(host.window.decorView, landscape)
            val bitmap = VoltScreenshots.capture(host.window.decorView)
            val canvas = Canvas(bitmap)
            val bar = Paint().apply { color = SYSTEM_BAR }
            canvas.drawRect(0f, 0f, CUTOUT.toFloat(), bitmap.height.toFloat(), bar)
            canvas.drawRect((bitmap.width - NAV).toFloat(), 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), bar)
            val name = if (fixed) "v3-vehicle-land-after.png" else "v3-vehicle-land-before.png"
            File(dir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
        }
    }

    private fun toolbarOf(view: View): Toolbar? = when (view) {
        is Toolbar -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { toolbarOf(view.getChildAt(it)) }
        else -> null
    }

    class PlainFragment : Fragment() {
        override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
            FrameLayout(inflater.context)
    }

    private companion object {
        const val STATUS = 72
        const val NAV = 144
        const val CUTOUT = 90
        const val BASE = 16
        const val PNG_QUALITY = 100
        const val SYSTEM_BAR = 0xCC000000.toInt()
    }
}

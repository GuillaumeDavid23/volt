package fr.hexoria.volt.app.ui

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import app.organicmaps.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The planning sheet folded on its essentials, with the real layouts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "fr-rFR-w412dp-h915dp-xxhdpi")
class VoltCompactPanelTest {
    private class Screen(a: AppCompatActivity) {
        val root = FrameLayout(a)
        val planning: View = a.layoutInflater.inflate(R.layout.routing_bottom_sheet, root, false)
        val panel = a.layoutInflater.inflate(R.layout.altitude_chart_panel, root, false) as ViewGroup
        val sheet: View = planning.findViewById(R.id.routing_sheet_frame)
        val bar: View = planning.findViewById(R.id.routing_bottom_buttons)
        val compact: View = planning.findViewById(R.id.volt_trip_compact)
        val modes: View = planning.findViewById(R.id.routing_types_frame)
        val modesHome = modes.parent
        val behavior: BottomSheetBehavior<View> = BottomSheetBehavior.from(sheet)
        val controls = VoltCompactPanel(sheet, panel, bar, behavior)

        init {
            root.addView(planning)
            a.setContentView(root)
            sheet.isVisible = true
            bar.isVisible = true
            compact.isVisible = true
        }

        fun settle() {
            repeat(2) {
                controls.update()
                shadowOf(Looper.getMainLooper()).idle()
                val m = root.resources.displayMetrics
                root.measure(
                    View.MeasureSpec.makeMeasureSpec(m.widthPixels, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(m.heightPixels, View.MeasureSpec.EXACTLY),
                )
                root.layout(0, 0, m.widthPixels, m.heightPixels)
                controls.peekHeight(root.height)?.let { behavior.peekHeight = it }
            }
        }

        fun tools() = bar.findViewById<View>(R.id.volt_prep_tools).isVisible

        fun open(): View = bar.findViewById(R.id.volt_prep_open)
    }

    private fun screen(input: VoltTripSheetView.Input = VoltTripSamples.royanInput()): Screen {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }
            .setup().get()
        return Screen(a).apply {
            VoltTripSheetView.bind(sheet, panel, input, object : VoltTripSheetView.Actions {})
            settle()
        }
    }

    @Test
    fun foldedItLeavesThreeQuartersOfTheMap() {
        val s = screen()
        val peek = s.controls.peekHeight(s.root.height)!!
        assertTrue("$peek of ${s.root.height}", peek < s.root.height / 4)
        assertTrue(s.compact.findViewById<View>(R.id.volt_trip_arrival).isVisible)
        assertFalse(s.tools())
        assertTrue(s.open().isVisible)
        assertSame(s.panel, s.modes.parent)
        assertFalse(s.modes.findViewById<View>(R.id.back).isVisible)
    }

    @Test
    fun detailsOpenTheWholePanel() {
        val s = screen()
        s.open().performClick()
        s.settle()
        assertEquals(BottomSheetBehavior.STATE_EXPANDED, s.behavior.state)
        s.settle()
        assertTrue(s.tools())
        assertFalse(s.open().isVisible)
        s.behavior.state = BottomSheetBehavior.STATE_COLLAPSED
        s.settle()
        s.settle()
        assertFalse(s.tools())
    }

    @Test
    fun anotherKindOfRouteKeepsTheUsualSheet() {
        val s = screen()
        s.compact.isVisible = false
        s.settle()
        assertNull(s.controls.peekHeight(s.root.height))
        assertSame(s.modesHome, s.modes.parent)
        assertTrue(s.modes.findViewById<View>(R.id.back).isVisible)
        assertTrue(s.tools())
        s.compact.isVisible = true
        s.settle()
        assertSame(s.panel, s.modes.parent)
    }

    @Test
    fun inLandscapeAQuestionScrollsAboveTheButtons() {
        RuntimeEnvironment.setQualifiers("fr-rFR-w800dp-h360dp-land-xxhdpi")
        val s = screen()
        s.compact.findViewById<View>(R.id.volt_trip_ask).isVisible = true
        s.compact.findViewById<View>(R.id.volt_trip_status).isVisible = true
        s.compact.findViewById<TextView>(R.id.volt_trip_status_text).setText(R.string.volt_trip_searching)
        s.settle()
        s.settle()
        val attention = s.compact.findViewById<View>(R.id.volt_trip_attention)
        assertTrue(attention.height in 1 until (attention as ViewGroup).getChildAt(0).height)
        assertTrue(s.controls.peekHeight(s.root.height)!! <= s.root.height)
        // Back to its full height once there is room.
        s.compact.findViewById<View>(R.id.volt_trip_ask).isVisible = false
        s.settle()
        s.settle()
        assertEquals(attention.height, attention.getChildAt(0).height)
    }
}

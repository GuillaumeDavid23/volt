package fr.hexoria.volt.app.ui

import android.app.Application
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.util.Distance
import com.google.android.material.bottomsheet.BottomSheetBehavior
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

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
        var destination: String? = null
        val controls = VoltCompactPanel(sheet, panel, bar, behavior) { destination }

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
    fun foldedItLeavesMostOfTheMap() {
        val s = screen()
        val peek = s.controls.peekHeight(s.root.height)!!
        assertTrue("$peek of ${s.root.height}", peek < s.root.height * 9 / 20)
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
        // « Start » alone in the bar: what else the panel does is named in its list.
        assertFalse(s.tools())
        assertFalse(s.open().isVisible)
        s.behavior.state = BottomSheetBehavior.STATE_COLLAPSED
        s.settle()
        s.settle()
        assertTrue(s.open().isVisible)
    }

    @Test
    fun theFirstChargeIsInTheFoldedSheetOrInTheTimeline() {
        val s = screen()
        val tile = s.compact.findViewById<View>(R.id.volt_prep_first)
        assertTrue(tile.isShown)
        val folded = s.controls.peekHeight(s.root.height)
        s.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        repeat(2) { s.settle() }
        assertFalse(tile.isShown)
        assertEquals("folding goes back to the same height", folded, s.controls.peekHeight(s.root.height))
        s.behavior.state = BottomSheetBehavior.STATE_COLLAPSED
        repeat(2) { s.settle() }
        assertTrue(tile.isShown)
    }

    @Test
    fun theNamedActionsDoWhatTheUsualButtonsDo() {
        val s = screen()
        val clicked = mutableListOf<Int>()
        val rows = listOf(
            R.id.volt_prep_add_stop to R.id.routing_btn_search,
            R.id.volt_prep_places to R.id.routing_btn_bookmarks,
            R.id.volt_prep_save to R.id.btn__save,
        )
        rows.forEach { (_, button) ->
            s.bar.findViewById<View>(button).setOnClickListener { clicked += it.id }
        }
        rows.forEach { (row, _) -> (s.panel.findViewById(row) ?: s.compact.findViewById<View>(row)).performClick() }
        assertEquals(rows.map { it.second }, clicked)
        // The route is still being computed: nothing to save yet.
        s.bar.findViewById<View>(R.id.btn__save).isEnabled = false
        s.compact.findViewById<View>(R.id.volt_prep_save).performClick()
        assertEquals(3, clicked.size)
        // Following a track: no stop to add.
        s.bar.findViewById<View>(R.id.routing_btn_search).isVisible = false
        s.settle()
        assertFalse(s.panel.findViewById<View>(R.id.volt_prep_add_stop).isVisible)
    }

    @Test
    fun anotherKindOfRouteKeepsTheUsualSheet() {
        val s = screen()
        s.compact.isVisible = false
        s.settle()
        assertNull(s.controls.peekHeight(s.root.height))
        val list = s.sheet.findViewById<View>(R.id.manage_route_list)
        assertEquals(0, (list.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin)
        assertTrue(list.paddingBottom > 0)
        assertSame(s.modesHome, s.modes.parent)
        assertTrue(s.modes.findViewById<View>(R.id.back).isVisible)
        assertTrue(s.tools())
        // Named once: the buttons of the bar do it.
        assertFalse(s.panel.findViewById<View>(R.id.volt_prep_add_stop).isVisible)
        s.compact.isVisible = true
        s.settle()
        assertSame(s.panel, s.modes.parent)
    }

    @Test
    fun aCarTripShowsNoTravelMode() {
        val s = screen()
        val track = s.modes.findViewById<View>(R.id.volt_mode_track)
        assertFalse(s.modes.isVisible)
        s.controls.showModes(true)
        assertTrue(s.modes.isVisible && track.isVisible)
        s.controls.showModes(false)
        // Without the compact part, the row keeps the close button.
        s.compact.isVisible = false
        s.settle()
        assertTrue(s.modes.isVisible && s.modes.findViewById<View>(R.id.back).isVisible)
        assertFalse(track.isVisible)
    }

    /** Emulator run of 25/12: without a vehicle, an empty band and no destination above the time. */
    @Test
    fun aTripWithoutTheCompactPartSaysWhereTo() {
        val s = screen()
        s.destination = "Vers Abbeville · Ville"
        val to = s.modes.findViewById<TextView>(R.id.volt_plan_destination)
        s.settle()
        assertFalse(to.isShown) // the headline of the electric trip says it
        s.compact.isVisible = false
        s.settle()
        assertTrue(to.isShown)
        assertEquals("Vers Abbeville · Ville", to.text.toString())
        val close = s.modes.findViewById<View>(R.id.back)
        assertTrue(to.width > 0 && to.right <= close.left)
        assertTrue("the close button stays at the end", close.right >= s.modes.width - s.modes.paddingRight)
        s.controls.showModes(true)
        assertFalse(to.isShown)
        assertTrue(s.modes.findViewById<View>(R.id.volt_mode_track).isVisible)
    }

    /** As on an electric trip, and once: the line under the costs goes. */
    @Test
    fun aCarWithoutTheCompactPartHasItsTimeInTheHeadline() {
        val s = screen()
        val line = s.panel.findViewById<View>(R.id.time)
        val total = s.modes.findViewById<TextView>(R.id.volt_plan_total)
        s.destination = "Vers Abbeville"
        s.compact.isVisible = false
        s.settle()
        val info = mock(RoutingInfo::class.java)
        ReflectionHelpers.setField(info, "totalTimeInSeconds", 5760)
        val km = Distance(118.0, "118", Distance.Units.Kilometers.ordinal.toByte())
        ReflectionHelpers.setField(info, "distToTarget", km)
        VoltRouteSummary.bindTotal(s.root, line, info)
        assertTrue(total.isShown && "36" in total.text)
        assertTrue("118" in total.text)
        assertFalse(line.isVisible)
        VoltRouteSummary.bindTotal(s.root, line, null)
        assertFalse(total.isShown)
    }

    @Test
    fun inLandscapeAQuestionScrollsAboveTheButtons() {
        RuntimeEnvironment.setQualifiers("fr-rFR-w800dp-h360dp-land-xxhdpi")
        val s = screen(VoltTripSamples.amiensInput())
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

    private fun Screen.top(v: View): Int = Rect().let {
        v.getDrawingRect(it)
        root.offsetDescendantRectToMyCoords(v, it)
        it.top
    }

    /** The opened sheet, its list holding the panel as in the app. */
    private fun opened(input: VoltTripSheetView.Input): Pair<Screen, RecyclerView> {
        val s = screen(input)
        val list = s.sheet.findViewById<RecyclerView>(R.id.manage_route_list)
        list.layoutManager = LinearLayoutManager(list.context)
        list.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = 1

            override fun onCreateViewHolder(parent: ViewGroup, type: Int) = object : RecyclerView.ViewHolder(s.panel) {}

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
        }
        repeat(2) { s.settle() }
        s.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        repeat(2) { s.settle() }
        return s to list
    }

    /** Campaign of 25/12: « On site: no charging » opened exactly behind « Start », out of sight and of reach. */
    @Test
    fun openedNothingStaysBehindTheStartBar() {
        val (s, list) = opened(VoltTripSamples.royanInput().copy(stay = "Sur place : pas de recharge"))
        val stay = s.panel.findViewById<View>(R.id.volt_trip_stay)
        assertTrue(stay.isVisible)
        assertTrue("seen without scrolling", s.top(stay) + stay.height <= s.top(s.bar))
        assertEquals("the list ends where the bar starts", s.top(s.bar), s.top(list) + list.height)
        assertTrue(list.canScrollVertically(1))
        list.scrollBy(0, s.panel.height)
        val more = s.panel.findViewById<View>(R.id.driving_options_btn_container)
        assertTrue("the last row clears the bar", s.top(more) + more.height <= s.top(s.bar))
    }

    @Test
    fun inLandscapeTheLastRowsStillClearTheBar() {
        RuntimeEnvironment.setQualifiers("fr-rFR-w800dp-h360dp-land-xxhdpi")
        val (s, list) = opened(VoltTripSamples.royanInput().copy(stay = "Sur place : pas de recharge"))
        assertEquals(s.top(s.bar), s.top(list) + list.height)
        list.scrollBy(0, s.panel.height)
        val more = s.panel.findViewById<View>(R.id.driving_options_btn_container)
        assertTrue(s.top(more) + more.height <= s.top(s.bar))
    }

    private fun Screen.drag(x: Float, from: Float, to: Float) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, y: Float, at: Long) = MotionEvent.obtain(start, start + at, action, x, y, 0).let {
            root.dispatchTouchEvent(it)
            it.recycle()
        }
        send(MotionEvent.ACTION_DOWN, from, 0)
        for (i in 1..STEPS) send(MotionEvent.ACTION_MOVE, from + (to - from) * i / STEPS, i * STEP_MS)
        send(MotionEvent.ACTION_UP, to, (STEPS + 1) * STEP_MS)
    }

    /** Emulator, 25/12: the trip was cut at « Charge 53 min », a finger could not bring the arrival up. */
    @Test
    fun aFingerScrollsTheOpenedTrip() {
        val (s, list) = opened(VoltTripSamples.royanInput())
        val x = s.root.width / 2f
        s.drag(x, s.top(list) + list.height * 0.8f, s.top(list) + list.height * 0.2f)
        assertTrue("the list follows the finger", list.canScrollVertically(-1))
        s.settle()
        assertEquals(BottomSheetBehavior.STATE_EXPANDED, s.behavior.state)
    }

    private companion object {
        const val STEPS = 10
        const val STEP_MS = 16L
    }
}

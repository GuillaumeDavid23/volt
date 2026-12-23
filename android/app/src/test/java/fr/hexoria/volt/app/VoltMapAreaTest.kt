package fr.hexoria.volt.app

import android.app.Application
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.ev.nav.RouteOverview
import fr.hexoria.volt.ev.nav.RouteOverview.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The free part of the map, measured on laid out views: the whole trip falls in it, upright and in landscape. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "fr-rFR-w412dp-h915dp-xxhdpi")
class VoltMapAreaTest {
    private val trip = Bounds(47.30, 5.00, 47.45, 5.35)

    private class Screen(val activity: AppCompatActivity, val map: View, val buttons: View)

    private fun screen(): Screen {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }
            .setup().get()
        val density = a.resources.displayMetrics.density
        val root = FrameLayout(a)
        val map = View(a).apply { id = R.id.map }
        val buttons = View(a).apply { id = R.id.zoom_buttons_container }
        root.addView(map, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, -1))
        val size = (BUTTON_DP * density).toInt()
        root.addView(buttons, FrameLayout.LayoutParams(size, size * 2, Gravity.END or Gravity.TOP))
        a.setContentView(root)
        val metrics = a.resources.displayMetrics
        a.window.decorView.apply {
            measure(
                View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.EXACTLY),
            )
            layout(0, 0, metrics.widthPixels, metrics.heightPixels)
        }
        return Screen(a, map, buttons)
    }

    /** Where [trip] is drawn in the window once the engine shows [box] on the whole map view (linear: a small area). */
    private fun drawn(box: Bounds, map: Rect): Rect {
        fun x(lon: Double) = map.left + ((lon - box.minLon) / (box.maxLon - box.minLon) * map.width()).toInt()
        fun y(lat: Double) = map.top + ((box.maxLat - lat) / (box.maxLat - box.minLat) * map.height()).toInt()
        return Rect(x(trip.minLon), y(trip.maxLat), x(trip.maxLon), y(trip.minLat))
    }

    private fun assertFramedBeside(panel: Rect, s: Screen) {
        val area = VoltMapArea.of(s.activity, listOf(panel))
        assertNotNull(area)
        val map = VoltMapArea.box(s.map)
        val line = drawn(RouteOverview.fitted(trip, area!!)!!, map)
        assertTrue("$line outside $map", map.contains(line))
        assertTrue("$line under the panel $panel", !Rect.intersects(line, panel))
        assertTrue("$line under the buttons", !Rect.intersects(line, VoltMapArea.box(s.buttons)))
    }

    @Test
    fun uprightTheTripIsAboveThePanel() {
        val s = screen()
        val map = VoltMapArea.box(s.map)
        for (share in listOf(0.35, 0.59)) {
            assertFramedBeside(Rect(0, (map.bottom - map.height() * share).toInt(), map.right, map.bottom), s)
        }
    }

    @Test
    fun inLandscapeTheTripIsBesideThePanel() {
        RuntimeEnvironment.setQualifiers("fr-rFR-w915dp-h412dp-land-xxhdpi")
        val s = screen()
        val map = VoltMapArea.box(s.map)
        assertFramedBeside(Rect(0, map.top + map.height() / 5, map.width() / 2, map.bottom), s)
    }

    @Test
    fun hiddenButtonsAreNotAvoided() {
        val s = screen()
        assertEquals(1, VoltMapArea.of(s.activity, emptyList())!!.buttons.size)
        s.buttons.visibility = View.GONE
        assertEquals(0, VoltMapArea.of(s.activity, emptyList())!!.buttons.size)
    }

    @Test
    fun nothingIsMeasuredWithoutAMap() {
        val s = screen()
        s.activity.setContentView(View(s.activity))
        assertNull(VoltMapArea.of(s.activity, emptyList()))
    }

    private companion object {
        const val BUTTON_DP = 52
    }
}

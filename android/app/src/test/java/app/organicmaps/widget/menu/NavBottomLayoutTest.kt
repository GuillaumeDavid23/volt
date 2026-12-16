package app.organicmaps.widget.menu

import android.app.Application
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import app.organicmaps.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Non-regression of the navigation panel (FB-029 replay): NavMenu finds its views by id in the whole panel, which
 * includes layout_nav_bottom_numbers. An id used twice made the arrival offer drive the arrival-time cell instead.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NavBottomLayoutTest {
    private val ctx = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.MwmTheme)
    private val panel: View = LayoutInflater.from(ctx).inflate(R.layout.layout_nav_bottom, null)

    private fun all(view: View): List<View> {
        val children = if (view is ViewGroup) (0 until view.childCount).map(view::getChildAt) else emptyList()
        return listOf(view) + children.flatMap(::all)
    }

    @Test
    fun everyIdIsUniqueInThePanel() {
        val duplicated = all(panel).map { it.id }.filter { it != View.NO_ID }.groupingBy { it }.eachCount()
            .filterValues { it > 1 }.keys.map { ctx.resources.getResourceEntryName(it) }
        assertEquals(emptyList<String>(), duplicated)
    }

    @Test
    fun arrivalOfferIsItsOwnRowAndTheArrivalTimeStaysVisible() {
        val offer = panel.findViewById<View>(R.id.volt_nav_arrival_prompt)
        assertNotNull(offer)
        assertEquals(View.GONE, offer.visibility)
        assertTrue(offer.findViewById<View>(R.id.volt_nav_arrival_end) is Button)
        val arrivalTime = panel.findViewById<View>(R.id.volt_nav_arrival)
        assertNotNull(arrivalTime)
        assertEquals(View.VISIBLE, arrivalTime.visibility)
        assertTrue(offer.findViewById<View>(R.id.volt_nav_arrival) == null)
    }
}

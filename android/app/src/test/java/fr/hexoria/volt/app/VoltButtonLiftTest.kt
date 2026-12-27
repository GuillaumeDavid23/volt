package fr.hexoria.volt.app

import android.app.Application
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import app.organicmaps.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The search opened during guidance: the map buttons stay under the turn banner, or hide. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class VoltButtonLiftTest {
    private lateinit var buttons: ViewGroup
    private val banner = dp(150)

    private fun dp(value: Int) = (value * RuntimeEnvironment.getApplication().resources.displayMetrics.density).toInt()

    @Before
    fun setUp() {
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.MwmTheme)
        buttons = LayoutInflater.from(context).inflate(R.layout.map_buttons_layout_navigation, null) as ViewGroup
        buttons.setPadding(0, dp(24), 0, dp(24))
        buttons.findViewById<View>(R.id.btn_bookmarks).visibility = View.GONE
        layout()
    }

    private fun layout() {
        buttons.measure(
            View.MeasureSpec.makeMeasureSpec(dp(411), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dp(891), View.MeasureSpec.EXACTLY),
        )
        buttons.layout(0, 0, dp(411), dp(891))
    }

    private val left get() = buttons.findViewById<View>(R.id.map_buttons_inner_left)
    private val right get() = buttons.findViewById<View>(R.id.map_buttons_inner_right)
    private val search get() = buttons.findViewById<View>(R.id.btn_search)
    private val position get() = buttons.findViewById<View>(R.id.my_position)

    private fun top(view: View): Int =
        if (view === buttons) 0 else view.top + view.translationY.toInt() + top(view.parent as View)

    @Test
    fun noButtonGoesOverTheBannerWithTheSheetFullyOpen() {
        listOf(left to search, right to position).forEach { (column, button) ->
            VoltButtonLift.above(column, banner.toFloat())
            assertTrue(VoltButtonLift.leaves(column, button, banner))
        }
    }

    @Test
    fun halfOpenKeepsTheButtonsAboveTheSheet() {
        val sheet = dp(445)
        listOf(left to search, right to position).forEach { (column, button) ->
            VoltButtonLift.above(column, sheet.toFloat())
            assertFalse(VoltButtonLift.leaves(column, button, banner))
            assertTrue(top(button) >= banner)
            assertTrue(top(button) + button.height <= sheet)
        }
    }

    /** The panel grew after the sheet had stopped: with the old shift the buttons climbed by as much. */
    @Test
    fun aColumnResizedByThePanelIsPlacedAgain() {
        val sheet = dp(300).toFloat()
        VoltButtonLift.above(right, sheet)
        val before = top(position)
        right.layoutParams = (right.layoutParams as ViewGroup.MarginLayoutParams).apply { bottomMargin += dp(200) }
        layout()
        assertEquals(before - dp(200), top(position))
        assertTrue("over the banner", VoltButtonLift.leaves(right, position, banner))

        VoltButtonLift.above(right, sheet)
        assertEquals(before, top(position))
        assertFalse(VoltButtonLift.leaves(right, position, banner))
    }

    @Test
    fun aClosedSheetPutsThemBack() {
        VoltButtonLift.above(right, banner.toFloat())
        assertEquals(0f, VoltButtonLift.above(right, dp(900).toFloat()))
        assertFalse(VoltButtonLift.leaves(right, position, banner))
    }

    @Test
    fun aGroupInTheColumnCountsToo() {
        val zoom = buttons.findViewById<View>(R.id.zoom_buttons_container)
        VoltButtonLift.above(right, dp(260).toFloat())
        assertTrue(VoltButtonLift.leaves(right, zoom, banner))
        assertFalse("not in this column", VoltButtonLift.leaves(left, zoom, banner))
    }
}

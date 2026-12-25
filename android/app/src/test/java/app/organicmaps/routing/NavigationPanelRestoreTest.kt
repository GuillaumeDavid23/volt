package app.organicmaps.routing

import android.app.Application
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.widget.menu.NavMenu
import com.google.android.material.bottomsheet.BottomSheetBehavior
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doCallRealMethod
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** VoltNav: the guidance panel open before a change of theme or a rotation is open after it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NavigationPanelRestoreTest {
    private val menu = mock(NavMenu::class.java)
    private val controller = mock(NavigationController::class.java)

    private fun set(name: String, value: Any) =
        NavigationController::class.java.getDeclaredField(name).apply { isAccessible = true }.set(controller, value)

    private fun frame(shown: Boolean): View {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java)
            .apply { get().setTheme(app.organicmaps.R.style.MwmTheme) }.setup().get()
        val frame = FrameLayout(a).apply { visibility = if (shown) View.VISIBLE else View.INVISIBLE }
        a.setContentView(frame)
        set("mFrame", frame)
        set("mNavMenu", menu)
        doCallRealMethod().`when`(controller).restoreExpanded()
        return frame
    }

    @Test
    fun opensAgainOnceLaidOut() {
        val frame = frame(shown = true)
        controller.restoreExpanded()
        verify(menu, never()).expandNavBottomSheet()
        frame.viewTreeObserver.dispatchOnPreDraw()
        verify(menu).expandNavBottomSheet()
    }

    @Test
    fun waitsForTheGuidanceToShow() {
        val frame = frame(shown = false)
        controller.restoreExpanded()
        frame.viewTreeObserver.dispatchOnPreDraw()
        verify(menu, never()).expandNavBottomSheet()
    }

    /** The sheet comes back open by itself and tells nothing: the arrow and the dimmed map must follow. */
    @Test
    fun aSheetRestoredOpenTurnsItsArrow() {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java)
            .apply { get().setTheme(app.organicmaps.R.style.MwmTheme) }.setup().get()
        val panel = a.layoutInflater.inflate(app.organicmaps.R.layout.layout_nav_bottom, FrameLayout(a), false)
        val dim = View(a).apply {
            visibility = View.GONE
            alpha = 0f
        }
        val sheet = mock(BottomSheetBehavior::class.java)
        doReturn(BottomSheetBehavior.STATE_EXPANDED).`when`(sheet).state
        val open = mock(NavMenu::class.java)
        mapOf("mNavBottomSheetBehavior" to sheet, "mBottomFrame" to panel, "mBottomSheetBackground" to dim)
            .forEach { (name, value) ->
                NavMenu::class.java.getDeclaredField(name).apply { isAccessible = true }.set(open, value)
            }
        doCallRealMethod().`when`(open).expandNavBottomSheet()
        doCallRealMethod().`when`(open).bottomSheetState
        open.expandNavBottomSheet()
        assertEquals(180f, panel.findViewById<View>(app.organicmaps.R.id.volt_nav_more).rotation, 0f)
        assertEquals(View.VISIBLE, dim.visibility)
        assertEquals(1f, dim.alpha, 0f)
    }
}

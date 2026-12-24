package app.organicmaps.routing

import android.app.Application
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.widget.menu.NavMenu
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doCallRealMethod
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
}

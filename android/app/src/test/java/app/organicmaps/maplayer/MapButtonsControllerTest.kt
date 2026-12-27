package app.organicmaps.maplayer

import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** VoltNav: the zoom buttons, pushed up by the preparation panel, hide before leaving the screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class MapButtonsControllerTest {
    private fun view(top: Int, bottom: Int) =
        View(ApplicationProvider.getApplicationContext()).apply { layout(0, top, 100, bottom) }

    @Test
    fun theZoomKeepsItsRoom() = assertEquals(-140, MapButtonsController.zoomTopLimit(view(150, 900)))

    @Test
    fun theZoomNeverLeavesTheScreen() {
        val column = view(150, 900).apply { layoutParams = ViewGroup.MarginLayoutParams(1, 1).apply { topMargin = 60 } }
        assertEquals(-60, MapButtonsController.zoomTopLimit(column))
    }
}

package app.organicmaps.maplayer

import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** VoltNav: the zoom buttons, pushed up by the preparation panel, never cover the recording button. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class MapButtonsControllerTest {
    private fun view(top: Int, bottom: Int) =
        View(ApplicationProvider.getApplicationContext()).apply { layout(0, top, 100, bottom) }

    @Test
    fun zoomStopsBelowTheRecordingButton() {
        assertEquals(200 - 150, MapButtonsController.zoomTopLimit(view(20, 200), view(150, 900)))
    }

    @Test
    fun withoutRecordingTheZoomKeepsItsRoom() {
        val hidden = view(20, 200).apply { isVisible = false }
        assertEquals(-140, MapButtonsController.zoomTopLimit(hidden, view(150, 900)))
        assertEquals(-140, MapButtonsController.zoomTopLimit(null, view(150, 900)))
    }

    @Test
    fun theZoomNeverLeavesTheScreen() {
        val column = view(150, 900).apply { layoutParams = ViewGroup.MarginLayoutParams(1, 1).apply { topMargin = 60 } }
        assertEquals(-60, MapButtonsController.zoomTopLimit(null, column))
    }
}

package fr.hexoria.volt.app

import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.coordinatorlayout.widget.CoordinatorLayout
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController
import com.google.android.material.bottomsheet.BottomSheetBehavior
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Back on the opened planning panel folds it; folded, it leaves the trip as before. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = "w412dp-h915dp-mdpi",
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltNavBackTest {
    private lateinit var controller: MockedStatic<RoutingController>
    private val routing = mock(RoutingController::class.java)

    @Before
    fun setUp() {
        `when`(routing.isPlanning).thenReturn(true)
        controller = mockStatic(RoutingController::class.java)
        controller.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
    }

    @After
    fun tearDown() = controller.close()

    private fun panel(height: Int): Pair<AppCompatActivity, BottomSheetBehavior<View>> {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).also {
            it.get().setTheme(R.style.MwmTheme)
        }.setup().get()
        val behavior = BottomSheetBehavior<View>().apply { peekHeight = PEEK }
        val sheet = FrameLayout(activity).apply { id = R.id.routing_sheet_frame }
        val params = CoordinatorLayout.LayoutParams(CoordinatorLayout.LayoutParams.MATCH_PARENT, height)
        params.behavior = behavior
        activity.setContentView(CoordinatorLayout(activity).apply { addView(sheet, params) })
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        Robolectric.flushForegroundThreadScheduler()
        assertEquals(BottomSheetBehavior.STATE_EXPANDED, behavior.state)
        return activity to behavior
    }

    @Test
    fun `the opened panel folds, then back leaves it`() {
        val (activity, behavior) = panel(600)
        assertTrue(VoltNavBack.foldPlanning(activity))
        Robolectric.flushForegroundThreadScheduler()
        assertEquals(BottomSheetBehavior.STATE_COLLAPSED, behavior.state)
        assertFalse(VoltNavBack.foldPlanning(activity))
    }

    @Test
    fun `nothing to fold, or no planning`() {
        assertFalse(VoltNavBack.foldPlanning(panel(PEEK).first))
        val (activity, _) = panel(600)
        `when`(routing.isPlanning).thenReturn(false)
        assertFalse(VoltNavBack.foldPlanning(activity))
    }

    private companion object {
        const val PEEK = 200
    }
}

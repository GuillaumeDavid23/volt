package fr.hexoria.volt.app

import android.app.Application
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.nav.RouteOverview.Bounds
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The overview of the guidance follows the screen until the driver moves the map or the guidance view is back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class VoltNavOverviewTest {
    private val routing = mock(RoutingController::class.java)
    private lateinit var singleton: MockedStatic<RoutingController>
    private val natives = Triple(VoltNavOverview.routeAhead, VoltNavOverview.showBox, VoltNavOverview.following)
    private val shown = mutableListOf<Bounds>()
    private var following = false

    @Before
    fun guiding() {
        singleton = mockStatic(RoutingController::class.java)
        singleton.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        `when`(routing.isNavigating).thenReturn(true)
        VoltNavOverview.routeAhead = { Bounds(47.30, 5.00, 47.45, 5.35) }
        VoltNavOverview.showBox = { shown += it }
        VoltNavOverview.following = { following }
    }

    @After
    fun release() {
        VoltNavOverview.end()
        VoltNavOverview.routeAhead = natives.first
        VoltNavOverview.showBox = natives.second
        VoltNavOverview.following = natives.third
        singleton.close()
    }

    private fun screen(): AppCompatActivity {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }
            .setup().get()
        val root = FrameLayout(a)
        root.addView(View(a).apply { id = R.id.map }, FrameLayout.LayoutParams(-1, -1))
        val banner = View(a).apply { id = R.id.volt_nav_banner_card }
        root.addView(banner, FrameLayout.LayoutParams(-1, BANNER_PX, Gravity.TOP))
        a.setContentView(root)
        layout(a)
        return a
    }

    /** Lets the window lay itself out, then the overview settle. */
    private fun layout(a: AppCompatActivity) {
        a.window.decorView.requestLayout()
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
    }

    private fun drag(a: AppCompatActivity) {
        val map = a.findViewById<View>(R.id.map)
        listOf(MotionEvent.ACTION_DOWN to 100f, MotionEvent.ACTION_MOVE to 400f).forEach { (action, x) ->
            map.dispatchTouchEvent(MotionEvent.obtain(0, 0, action, x, 900f, 0))
        }
    }

    @Test
    fun theTurnedScreenGetsItsOwnOverview() {
        assertTrue(VoltNavOverview.show(screen()))
        RuntimeEnvironment.setQualifiers("w915dp-h412dp-land-xxhdpi")
        val turned = screen()
        shown.clear()
        VoltNavOverview.onMapResized(turned)
        layout(turned)
        assertEquals(1, shown.size)
    }

    @Test
    fun aTallerBannerIsAvoided() {
        val a = screen()
        VoltNavOverview.show(a)
        layout(a)
        assertEquals("the same screen is left alone", 1, shown.size)
        a.findViewById<View>(R.id.volt_nav_banner_card).run {
            layoutParams = layoutParams.apply { height = BANNER_PX * 2 }
        }
        layout(a)
        assertEquals(2, shown.size)
        assertNotEquals(shown[0], shown[1])
    }

    @Test
    fun aMapMovedByTheDriverIsLeftAlone() {
        val a = screen()
        VoltNavOverview.show(a)
        drag(a)
        VoltNavOverview.onMapResized(screen())
        layout(a)
        assertEquals(1, shown.size)
    }

    @Test
    fun theGuidanceViewIsNeverTakenAway() {
        val a = screen()
        VoltNavOverview.show(a)
        following = true
        VoltNavOverview.onMapResized(a)
        layout(a)
        following = false
        layout(a)
        assertEquals(1, shown.size)
    }

    private companion object {
        const val BANNER_PX = 400
    }
}

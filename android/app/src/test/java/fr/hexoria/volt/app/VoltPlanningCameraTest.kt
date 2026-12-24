package fr.hexoria.volt.app

import android.app.Application
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.nav.RouteOverview.Bounds
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A route built between two screens (rotation) is the one the new screen frames. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class VoltPlanningCameraTest {
    private val routing = mock(RoutingController::class.java)
    private lateinit var singleton: MockedStatic<RoutingController>
    private val nativeShow = VoltPlanningCamera.showBox
    private val nativeFramed = VoltPlanningCamera.setFramedByApp
    private val nativeRect = VoltPlanningCamera.routeRect
    private val nativePoints = VoltPlanningCamera.routePoints
    private val shown = mutableListOf<Bounds>()
    private var folds = 0
    private var hosts = mutableListOf<AppCompatActivity>()

    @Before
    fun planning() {
        singleton = mockStatic(RoutingController::class.java)
        singleton.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        `when`(routing.isPlanning).thenReturn(true)
        `when`(routing.isBuilt).thenReturn(true)
        VoltPlanningCamera.showBox = { shown += it }
        VoltPlanningCamera.setFramedByApp = {}
    }

    @After
    fun release() {
        hosts.forEach(VoltPlanningCamera::detach)
        VoltPlanningCamera.onPlanningClosed()
        VoltPlanningCamera.showBox = nativeShow
        VoltPlanningCamera.setFramedByApp = nativeFramed
        VoltPlanningCamera.routeRect = nativeRect
        VoltPlanningCamera.routePoints = nativePoints
        singleton.close()
    }

    /** The planned route: a box one tenth of a degree wide south-west of its end. */
    private fun route(lat: Double, lon: Double) {
        VoltPlanningCamera.routeRect = { doubleArrayOf(lat - SPAN, lon - SPAN, lat, lon, 1.0) }
        VoltPlanningCamera.routePoints = {
            arrayOf(
                point(RouteMarkType.Start, lat - SPAN, lon - SPAN),
                point(RouteMarkType.Finish, lat, lon),
            )
        }
    }

    private fun point(type: RouteMarkType, lat: Double, lon: Double) =
        RouteMarkData("", "", type, 0, true, type == RouteMarkType.Start, false, lat, lon)

    private fun screen(): AppCompatActivity {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }
            .setup().get()
        val root = FrameLayout(a)
        root.addView(View(a).apply { id = R.id.map }, FrameLayout.LayoutParams(-1, -1))
        a.setContentView(root)
        settle()
        hosts += a
        return a
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)

    private fun attach(a: AppCompatActivity) {
        VoltPlanningCamera.attach(a, { Rect(0, 1_900, 1_236, 2_745) }, { folds++ })
        VoltPlanningCamera.onPanelChanged()
        settle()
    }

    private fun Bounds.holds(lat: Double, lon: Double) = lat in minLat..maxLat && lon in minLon..maxLon

    @Test
    fun aRouteBuiltBetweenTwoScreensIsFramed() {
        route(47.3, 5.1)
        val first = screen()
        attach(first)
        assertTrue(shown.last().holds(47.3, 5.1))
        VoltPlanningCamera.detach(first)
        route(45.7, 4.8)
        attach(screen())
        assertEquals(2, shown.size)
        assertTrue(shown.last().holds(45.7, 4.8))
        assertEquals("another trip folds the panel", 1, folds)
    }

    @Test
    fun theWholeTripComesBackAfterAGesture() {
        route(47.3, 5.1)
        attach(screen())
        VoltPlanningCamera.onMapButton()
        VoltPlanningCamera.onPanelChanged()
        settle()
        assertEquals("the gesture is respected", 1, shown.size)
        VoltPlanningCamera.showWholeTrip()
        settle()
        assertEquals(2, shown.size)
        assertEquals(shown[0], shown[1])
    }

    @Test
    fun aGestureWhileTheFirstRouteIsBuiltIsRespected() {
        route(47.3, 5.1)
        val built = VoltPlanningCamera.routeRect
        VoltPlanningCamera.routeRect = { null }
        `when`(routing.isBuilt).thenReturn(false)
        attach(screen())
        VoltPlanningCamera.onRouteAsked()
        VoltPlanningCamera.onMapButton()
        `when`(routing.isBuilt).thenReturn(true)
        VoltPlanningCamera.routeRect = built
        VoltPlanningCamera.onPanelChanged()
        settle()
        assertTrue(shown.isEmpty())
        VoltPlanningCamera.showWholeTrip()
        settle()
        assertEquals(1, shown.size)
    }

    @Test
    fun aRouteStillBeingBuiltIsNotReplacedByTheFormerOne() {
        route(47.3, 5.1)
        val first = screen()
        attach(first)
        VoltPlanningCamera.detach(first)
        `when`(routing.isBuilt).thenReturn(false)
        attach(screen())
        assertEquals(1, shown.size)
        `when`(routing.isBuilt).thenReturn(true)
        route(45.7, 4.8)
        VoltPlanningCamera.onPanelChanged()
        settle()
        assertTrue(shown.last().holds(45.7, 4.8))
    }

    @Test
    fun aRouteWithoutItsShapeYetIsReadAgain() {
        route(47.3, 5.1)
        val first = screen()
        attach(first)
        VoltPlanningCamera.detach(first)
        route(45.7, 4.8)
        val shape = VoltPlanningCamera.routeRect
        VoltPlanningCamera.routeRect = { null }
        attach(screen())
        assertEquals("the former route is not framed", 1, shown.size)
        VoltPlanningCamera.routeRect = shape
        VoltPlanningCamera.onPanelChanged()
        settle()
        assertTrue(shown.last().holds(45.7, 4.8))
    }

    @Test
    fun aMapMovedByTheDriverStaysSoForTheSameTrip() {
        route(47.3, 5.1)
        val first = screen()
        attach(first)
        VoltPlanningCamera.onMapButton()
        VoltPlanningCamera.detach(first)
        attach(screen())
        assertEquals(1, shown.size)
    }

    private companion object {
        const val SPAN = 0.1
    }
}

package fr.hexoria.volt.app

import android.Manifest
import android.location.Location
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import app.organicmaps.routing.NavigationController
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.CarDirection
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.util.StringUtils
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyDouble
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The guidance banner of the phone when there is nothing current to follow. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = "fr-rFR-w412dp-h915dp-xhdpi",
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltGuidanceBannerTest {
    private val routing = mock(RoutingController::class.java)
    private val mocks = mutableListOf<MockedStatic<*>>()
    private lateinit var core: MockedStatic<Framework>
    private lateinit var activity: AppCompatActivity
    private lateinit var banner: NavigationController

    @Before
    fun setUp() {
        mockStatic(RoutingController::class.java).also { mocks += it }
            .`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        core = mockStatic(Framework::class.java).also { mocks += it }
        core.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }.thenReturn(emptyArray())
        val units = mockStatic(StringUtils::class.java).also { mocks += it }
        units.`when`<String> { StringUtils.nativeGetLocalizedSpeedUnits() }.thenReturn("km/h")
        units.`when`<Int> { StringUtils.nativeFormatSpeed(anyDouble()) }.thenReturn(50)
        `when`(routing.isNavigating).thenReturn(true)
        `when`(routing.isVehicleRouterType).thenReturn(true)
        activity = Robolectric.buildActivity(AppCompatActivity::class.java)
            .apply { get().setTheme(R.style.MwmTheme) }.setup().get()
        activity.setContentView(R.layout.layout_nav)
        banner = NavigationController(activity, {}, {}, {})
        activity.findViewById<View>(R.id.navigation_frame).visibility = View.VISIBLE
    }

    @After
    fun tearDown() {
        VoltGuidanceSignal.onLocationUpdated(Location("test"))
        mocks.asReversed().forEach { it.close() }
    }

    private fun text(id: Int) = activity.findViewById<TextView>(id).text.toString()

    private fun shown(id: Int) = activity.findViewById<View>(id).visibility == View.VISIBLE

    @Test
    fun aLostPositionReplacesTheDistanceAndHidesTheSpeed() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val live = VoltGuidanceSignalTest.info(300.0)
        core.`when`<RoutingInfo?> { Framework.nativeGetRouteFollowingInfo() }.thenReturn(live)
        banner.update(live)
        assertTrue(text(R.id.distance).startsWith("300"))
        assertTrue(shown(R.id.nav_speed_limit))

        VoltGuidanceSignal.onLocationUpdateTimeout()
        assertEquals("Position perdue", text(R.id.distance))
        assertTrue(text(R.id.street).startsWith("Dernière indication"))
        assertFalse(shown(R.id.nav_speed_limit))
        // The arrival and the battery below are the last known ones, and look so.
        assertEquals("Dernière estimation connue", text(R.id.volt_nav_duration_label))
        assertTrue(shown(R.id.volt_nav_duration_label))
        assertEquals(0.5f, activity.findViewById<View>(R.id.volt_nav_arrival).alpha)

        VoltGuidanceSignal.onLocationUpdated(Location("test"))
        assertTrue(text(R.id.distance).startsWith("300"))
        assertEquals("Rue Neuve", text(R.id.street))
        assertEquals("", text(R.id.volt_nav_duration_label))
        assertEquals(1f, activity.findViewById<View>(R.id.volt_nav_arrival).alpha)
        assertTrue(shown(R.id.nav_speed_limit))
    }

    /** The arrival is the next instruction over the whole last stretch: never said as already done. */
    @Test
    fun onTheLastStretchTheDestinationIsAheadNotReached() {
        banner.update(VoltGuidanceSignalTest.info(1600.0, CarDirection.ReachedYourDestination, ""))
        assertEquals("Vous arriverez à destination", text(R.id.street))
        val spoken = (activity.findViewById<View>(R.id.turn).parent as View).contentDescription.toString()
        assertTrue(spoken, spoken.startsWith("Vous arriverez à destination, dans "))
    }

    @Test
    fun offTheRouteTheBannerSaysSo() {
        core.`when`<Boolean> { Framework.nativeIsRouteBuilding() }.thenReturn(true)
        banner.update(VoltGuidanceSignalTest.offRoute())
        assertEquals("Recalcul…", text(R.id.distance))
        core.`when`<Boolean> { Framework.nativeIsRouteBuilding() }.thenReturn(false)
        banner.update(VoltGuidanceSignalTest.offRoute())
        assertEquals("Hors itinéraire", text(R.id.distance))
        core.`when`<Boolean> { Framework.nativeIsInCarPark() }.thenReturn(true)
        banner.update(VoltGuidanceSignalTest.offRoute())
        assertEquals("Rejoignez la route", text(R.id.distance))
        assertEquals("Les indications reprennent dès la prochaine rue.", text(R.id.street))
    }
}

package fr.hexoria.volt.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Looper
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.trip.PrepState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** A trip taken up after VoltNav closed: the guidance starts again only on the same stops, and with someone looking. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, instrumentedPackages = ["app.organicmaps.sdk"])
class VoltGuidanceReturnTest {
    private val routing = mock(RoutingController::class.java)

    /** VoltNav with the screen [shown], or none. */
    private class App : MwmApplication() {
        var shown: Activity? = mock(Activity::class.java)

        init {
            attachBaseContext(RuntimeEnvironment.getApplication())
        }

        override fun getApplicationContext(): Context = this

        override fun getTopActivity(): Activity? = shown
    }

    private lateinit var app: App
    private val mocks = mutableListOf<MockedStatic<*>>()
    private val nativePoints = VoltTripResume.routePoints
    private lateinit var prep: MockedStatic<VoltTripPrep>
    private lateinit var route: RoutingController.RouteBuiltListener

    @Before
    fun setUp() {
        mockStatic(RoutingController::class.java).also { mocks += it }
            .`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        mockStatic(Framework::class.java).also { mocks += it }
        prep = mockStatic(VoltTripPrep::class.java).also { mocks += it }
        prep.`when`<Boolean> { VoltTripPrep.applies() }.thenReturn(true)
        stops(48.0)
        building()
        VoltGuidanceReturn.resetForTests()
        app = App()
        mockStatic(VoltGarage::class.java).also { mocks += it }
        VoltGuidanceReturn.afterInterruption(app)
        val listener = ArgumentCaptor.forClass(RoutingController.RouteBuiltListener::class.java)
        verify(routing).addRouteBuiltListener(listener.capture())
        route = listener.value
    }

    @After
    fun tearDown() {
        VoltTripResume.routePoints = nativePoints
        VoltGuidanceReturn.resetForTests()
        mocks.asReversed().forEach { it.close() }
    }

    private fun point(type: RouteMarkType, lat: Double) = RouteMarkData("", "", type, 0, true, false, false, lat, 2.0)

    private fun stops(vararg lats: Double) {
        val points = lats.map { point(RouteMarkType.Intermediate, it) } + point(RouteMarkType.Finish, 49.0)
        VoltTripResume.routePick = { null }
        VoltTripResume.routePoints = { points.toTypedArray() }
    }

    private fun building() {
        `when`(routing.isPlanning).thenReturn(true)
        `when`(routing.isBuilding).thenReturn(true)
        `when`(routing.isBuilt).thenReturn(false)
    }

    private fun built(state: PrepState, working: Boolean = false) {
        `when`(routing.isBuilding).thenReturn(false)
        `when`(routing.isBuilt).thenReturn(true)
        prep.`when`<PrepState> { VoltTripPrep.state() }.thenReturn(state)
        prep.`when`<Boolean> { VoltTripPrep.isWorking() }.thenReturn(working)
        tell()
    }

    private fun tell() {
        route.onRouteBuilt()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private val ready = PrepState.Ready(1, null, null)

    @Test
    fun theGuidanceGoesOnOnceTheNewPlanIsReady() {
        tell()
        verify(routing, never()).start()
        built(PrepState.Planning(1, true), working = true)
        verify(routing, never()).start()
        built(ready)
        verify(routing).start()
        tell()
        verify(routing, times(1)).start()
    }

    @Test
    fun aPlanThatDoesNotHoldStaysInThePreview() {
        built(PrepState.Unreachable(1, PrepState.Reason.ROUTE_FAILED))
        assertEquals(1, ShadowToast.shownToastCount())
        built(ready)
        verify(routing, never()).start()
    }

    @Test
    fun otherStopsThanTheAcceptedOnesAreLookedAtFirst() {
        stops(48.5)
        built(ready)
        stops(48.0)
        tell()
        verify(routing, never()).start()
    }

    @Test
    fun aFailedRouteStaysInThePreview() {
        `when`(routing.isBuilding).thenReturn(false)
        route.onRouteFailed(1)
        shadowOf(Looper.getMainLooper()).idle()
        built(ready)
        verify(routing, never()).start()
    }

    @Test
    fun aResumedGuidanceNeverStartsBehindAnotherApp() {
        app.shown = null
        built(ready)
        verify(routing, never()).start()
    }

    @Test
    fun aPreviewTheDriverClosedNeverStarts() {
        `when`(routing.isPlanning).thenReturn(false)
        tell()
        `when`(routing.isPlanning).thenReturn(true)
        built(ready)
        verify(routing, never()).start()
    }
}

package fr.hexoria.volt.app

import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** « Itinéraires » during the guidance: the preparation says that the guidance waits, and for which trip. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltNavRoutesTest {
    private val mocks = mutableListOf<MockedStatic<*>>()
    private lateinit var framework: MockedStatic<Framework>
    private lateinit var routing: RoutingController

    @Before
    fun setUp() {
        routing = mock(RoutingController::class.java)
        `when`(routing.isPlanning).thenReturn(true)
        `when`(routing.isNavigating).thenReturn(true)
        `when`(routing.resetToPlanningStateIfNavigating()).thenReturn(true)
        mocks += mockStatic(RoutingController::class.java).also {
            it.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        }
        framework = mockStatic(Framework::class.java)
        mocks += framework
        finish(50.0)
        VoltNavRoutes.forgetPause()
    }

    @After
    fun tearDown() {
        VoltNavRoutes.forgetPause()
        mocks.reversed().forEach { it.close() }
    }

    private fun finish(lat: Double) {
        val finish = RouteMarkData("Finish", "", RouteMarkType.Finish, 0, true, false, false, lat, 2.0)
        framework.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }.thenReturn(arrayOf(finish))
    }

    @Test
    fun lookingAtTheRoutesPausesTheGuidance() {
        assertFalse(VoltNavRoutes.isPaused())
        VoltNavRoutes.reopen(paused = true)
        assertTrue(VoltNavRoutes.isPaused())
        assertEquals(R.string.volt_trip_destination_paused, VoltNavRoutes.destinationText())
        assertEquals(R.string.volt_trip_resume_guidance, VoltNavRoutes.startText())
    }

    @Test
    fun aGuidanceStoppedOnPurposeIsNotPaused() {
        VoltNavRoutes.reopen(paused = false)
        assertFalse(VoltNavRoutes.isPaused())
        assertEquals(R.string.p2p_start, VoltNavRoutes.startText())
    }

    @Test
    fun anotherDestinationIsAnotherTrip() {
        VoltNavRoutes.reopen(paused = true)
        finish(51.0)
        assertFalse(VoltNavRoutes.isPaused())
    }

    @Test
    fun nothingIsPausedOnceThePlanningIsClosed() {
        VoltNavRoutes.reopen(paused = true)
        VoltTripResume.onPlanningClosed()
        assertFalse(VoltNavRoutes.isPaused())
    }
}

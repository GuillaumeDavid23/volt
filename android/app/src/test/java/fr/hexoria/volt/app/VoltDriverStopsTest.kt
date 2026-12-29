package fr.hexoria.volt.app

import android.app.Application
import android.os.Parcel
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutePointInfo
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.ask.DriverNotice
import fr.hexoria.volt.ev.ask.DriverQuestions
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyDouble
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Campaign of 29/12: a town added while guided ended the guidance and VoltNav asked when they leave. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, instrumentedPackages = ["app.organicmaps.sdk"])
class VoltDriverStopsTest {
    private val app = RuntimeEnvironment.getApplication()
    private val routing = mock(RoutingController::class.java)
    private val mocks = mutableListOf<MockedStatic<*>>()
    private val told = mutableListOf<DriverNotice>()
    private val listen: (DriverNotice) -> Unit = { told += it }
    private val nativePassStop = VoltChargeOffer.passStop
    private var passed = 0
    private var passes = true
    private lateinit var core: MockedStatic<Framework>
    private val town = MapObject.createMapObject(MapObject.SEARCH, "Town", "", 49.5, 1.7)

    @Before
    fun setUp() {
        mockStatic(RoutingController::class.java).also { mocks += it }
            .`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        `when`(routing.isNavigating).thenReturn(true)
        `when`(routing.isVehicleRouterType).thenReturn(true)
        `when`(routing.isStopPointAllowed).thenReturn(true)
        core = mockStatic(Framework::class.java).also { mocks += it }
        core.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }
            .thenReturn(arrayOf(stop(0, passed = true), stop(1, passed = false)))
        core.`when`<Boolean> {
            Framework.nativeVoltAddStopWhileFollowing(any(), any(), anyDouble(), anyDouble(), anyInt())
        }.thenReturn(true)
        VoltChargeOffer.passStop = {
            passed++
            passes
        }
        status(BUILDING)
        VoltStopAdder.cancel()
        DriverQuestions.board.addNoticeListener(listen)
    }

    @After
    fun tearDown() {
        DriverQuestions.board.removeNoticeListener(listen)
        VoltStopAdder.cancel()
        VoltChargeOffer.passStop = nativePassStop
        mocks.asReversed().forEach { it.close() }
    }

    private fun stop(index: Int, passed: Boolean, place: Int = index) =
        RouteMarkData("s$index", "", RouteMarkType.Intermediate, index, true, false, passed, 49.0 + place, 2.0)

    private fun status(value: Int) = core.`when`<Int> { Framework.nativeVoltStopStatus() }.thenReturn(value)

    private fun guidanceNeverLeft() {
        verify(routing, never()).addStop(any() ?: town)
        verify(routing, never()).removeStop(any() ?: town)
        verify(routing, never()).resetToPlanningStateIfNavigating()
    }

    @Test
    fun aTownAddedWhileGuidedNeverLeavesTheGuidance() {
        assertTrue(VoltDriverStops.add(app, town))
        core.verify { Framework.nativeVoltAddStopWhileFollowing("Town", "", 49.5, 1.7, 0) }
        VoltStopAdder.tick(app, 0)
        assertTrue("the present route goes on", VoltStopAdder.busy)
        status(DONE)
        VoltStopAdder.tick(app, 1)
        assertFalse(VoltStopAdder.busy)
        assertEquals(listOf(DriverNotice.ADDING_STOP, DriverNotice.STOP_ADDED), told)
        guidanceNeverLeft()
    }

    @Test
    fun aTownWithoutARouteIsSaidAndTheGuidanceGoesOn() {
        assertTrue(VoltDriverStops.add(app, town))
        status(FAILED)
        VoltStopAdder.tick(app, 1)
        assertEquals(DriverNotice.STOP_NOT_ADDED, told.last())
        guidanceNeverLeft()
    }

    @Test
    fun aStopTakenOffWhileGuidedNeverLeavesTheGuidance() {
        assertTrue(VoltDriverStops.remove(app, mark(1)))
        assertEquals(1, passed)
        assertEquals(listOf(DriverNotice.STOPS_CHANGED), told)
        guidanceNeverLeft()
    }

    private fun points(vararg points: RouteMarkData) =
        core.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }.thenReturn(arrayOf(*points))

    /** Reached while its place page was open: the usual way would take it off and leave the guidance. */
    @Test
    fun aStopReachedMeanwhileIsSaidAndTheGuidanceGoesOn() {
        assertTrue(VoltDriverStops.remove(app, mark(0)))
        assertEquals(0, passed)
        assertEquals(listOf(DriverNotice.STOPS_NOT_CHANGED), told)
        guidanceNeverLeft()
    }

    /** The stops reached go off the list when another is added: the others are numbered again. */
    @Test
    fun theStopShownIsTakenOffThoughNumberedAgain() {
        // The page was opened on the stop then numbered 1; it is 0 now, and 1 is another one.
        points(stop(0, passed = false, place = 1), stop(1, passed = false, place = 5))
        assertTrue(VoltDriverStops.remove(app, mark(1)))
        assertEquals("the next stop, the one shown", 1, passed)
        assertEquals(listOf(DriverNotice.STOPS_CHANGED), told)
    }

    /** Twice by the same place, and no longer known which one: neither is taken off, and it is said. */
    @Test
    fun aStopInDoubtIsNotTakenOff() {
        points(stop(0, false, place = 1), stop(1, false, place = 5), stop(2, false, place = 1))
        assertTrue(VoltDriverStops.remove(app, mark(3, lat = 50.0)))
        assertEquals(0, passed)
        assertEquals(listOf(DriverNotice.STOPS_NOT_CHANGED), told)
    }

    @Test
    fun aStopThatCannotBeTakenOffIsSaid() {
        passes = false
        assertTrue(VoltDriverStops.remove(app, mark(1)))
        assertEquals(listOf(DriverNotice.STOPS_NOT_CHANGED), told)
        guidanceNeverLeft()
    }

    @Test
    fun aSecondChangeWaitsForTheFirst() {
        VoltDriverStops.add(app, town)
        assertTrue(VoltDriverStops.remove(app, mark(1)))
        assertEquals("told what goes on", listOf(DriverNotice.ADDING_STOP, DriverNotice.ADDING_STOP), told)
        assertEquals(0, passed)
        status(DONE)
        VoltStopAdder.tick(app, 1)
        VoltDriverStops.remove(app, mark(1))
        assertEquals(1, passed)
    }

    @Test
    fun theUsualWayStaysOutsideTheGuidance() {
        `when`(routing.isStopPointAllowed).thenReturn(false)
        assertFalse("too many stops, said by the core", VoltDriverStops.add(app, town))
        `when`(routing.isStopPointAllowed).thenReturn(true)
        `when`(routing.isNavigating).thenReturn(false)
        assertFalse(VoltDriverStops.add(app, town))
        assertFalse(VoltDriverStops.remove(app, mark(1)))
        assertFalse(VoltStopAdder.busy)
    }

    companion object {
        /** The place page of the intermediate stop at [index]. */
        fun mark(index: Int, lat: Double = 49.0 + index, lon: Double = 2.0): MapObject {
            val parcel = Parcel.obtain()
            parcel.writeInt(RouteMarkType.Intermediate.ordinal)
            parcel.writeInt(index)
            parcel.setDataPosition(0)
            val info = RoutePointInfo.CREATOR.createFromParcel(parcel)
            parcel.recycle()
            return mock(MapObject::class.java).also {
                `when`(it.routePointInfo).thenReturn(info)
                `when`(it.lat).thenReturn(lat)
                `when`(it.lon).thenReturn(lon)
            }
        }

        private const val BUILDING = 1
        private const val DONE = 2
        private const val FAILED = 3
    }
}

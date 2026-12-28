package fr.hexoria.volt.app

import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.energy.TripMemory
import fr.hexoria.volt.ev.garage.GarageVehicle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What the trip showed of the consumption, through the app: the stops changed, then VoltNav closed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltTripMemoryTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val routing = mock(RoutingController::class.java)
    private lateinit var routingMock: MockedStatic<RoutingController>
    private val nativePoints = VoltTripResume.routePoints
    private val memories = VoltVehicle.tripMemories

    @Before
    fun setUp() {
        routingMock = mockStatic(RoutingController::class.java)
        routingMock.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        VoltGarage.resetForTests()
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        VoltSetup.start(app)
        VoltTripMemory.install(app)
        goTo(48.0)
        guidance(true)
    }

    @After
    fun tearDown() {
        memories.target = null
        memories.onChange = null
        memories.last = null
        VoltVehicle.setNavigating(false)
        VoltTripResume.routePoints = nativePoints
        PreferenceManager.getDefaultSharedPreferences(app).edit(commit = true) { clear() }
        VoltGarage.resetForTests()
        VoltVehicle.use(null)
        routingMock.close()
    }

    private fun goTo(lat: Double) {
        val end = RouteMarkData("", "", RouteMarkType.Finish, 0, true, false, false, lat, 2.0)
        VoltTripResume.routePoints = { arrayOf(end) }
    }

    private fun guidance(active: Boolean) {
        `when`(routing.isNavigating).thenReturn(active)
        `when`(routing.isPlanning).thenReturn(!active)
        VoltVehicle.setNavigating(active)
    }

    /** As the guidance notes it at each update. */
    private fun shown(ratio: Double) = memories.target!!.invoke()!!.let {
        val memory = TripMemory(it, System.currentTimeMillis(), ratio, 10 * ratio, 10.0, true, listOf(10.0))
        memories.last = memory
        memories.onChange!!.invoke(memory)
    }

    @Test
    fun theTripPlannedAgainCountsWhatTheGuidanceShowed() {
        shown(1.2)
        guidance(false)
        VoltVehicle.routeChanged()
        assertEquals(1.2, VoltVehicle.inTripRatio(), 0.0)
        guidance(true)
        assertEquals(1.2, VoltVehicle.inTripRatio(), 0.0)
    }

    @Test
    fun itOutlivesVoltNavButNotTheTrip() {
        shown(0.9)
        memories.last = null
        VoltTripMemory.install(app)
        guidance(false)
        assertEquals(0.9, VoltVehicle.inTripRatio(), 0.0)
        goTo(49.0)
        VoltVehicle.routeChanged()
        assertEquals("a frugal trip says nothing of another", 1.0, VoltVehicle.inTripRatio(), 0.0)
    }

    /** Before the native core exists, nothing asks it for the points. */
    @Test
    fun noPointIsReadWithoutATrip() {
        var read = false
        VoltTripResume.routePoints = {
            read = true
            emptyArray()
        }
        `when`(routing.isNavigating).thenReturn(false)
        `when`(routing.isPlanning).thenReturn(false)
        assertNull(memories.target!!.invoke()!!.destination)
        assertFalse(read)
    }
}

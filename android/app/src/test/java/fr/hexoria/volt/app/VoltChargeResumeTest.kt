package fr.hexoria.volt.app

import android.location.Location
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.trip.ResumePlan
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.TripSnapshot
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.MockedStatic
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A charge, the app killed, and the guidance started by hand: the real listener, and what the next start would do. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltChargeResumeTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val prefs get() = PreferenceManager.getDefaultSharedPreferences(app)
    private val mocks = mutableListOf<MockedStatic<*>>()
    private val nativePoints = VoltTripResume.routePoints
    private lateinit var routing: RoutingController

    private val trip = TripSnapshot(
        status = TripSnapshot.Status.DRIVING,
        destination = SavedStop(48.5, 2.5, "Arrivée"),
        stops = emptyList(),
        vehicleId = null,
        routing = "car",
        lastLat = 48.0,
        lastLon = 2.0,
        socPercent = null,
        socOrigin = null,
        socTimeMs = null,
        remainingKm = null,
        remainingS = null,
        lastActivityMs = System.currentTimeMillis(),
        tripId = "trip-test",
        guiding = true,
    )

    @Before
    fun setUp() {
        prefs.edit(commit = true) { clear().putString(KEY, trip.toJson()) }
        routing = mock(RoutingController::class.java)
        mocks += mockStatic(RoutingController::class.java).also {
            it.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        }
        val finish = RouteMarkData("Arrivée", null, RouteMarkType.Finish, 0, true, false, false, 48.5, 2.5)
        VoltTripResume.routePoints = { arrayOf(finish) }
        VoltGarage.resetForTests()
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        VoltVehicle.use(VoltSetup.manual, VehicleProfile.PEUGEOT_E208_2020)
        restartApp()
    }

    @After
    fun tearDown() {
        VoltTripResume.useContextForTests(null)
        VoltLevelQuestions.reset(app)
        VoltTripResume.routePoints = nativePoints
        mocks.forEach { it.close() }
        prefs.edit(commit = true) { clear() }
        VoltChargeStore.forgetCacheForTests()
        VoltGarage.resetForTests()
        VoltSetup.manual.clear()
        VoltSetup.estimate.clear()
        VoltVehicle.use(null)
    }

    /** The app is killed and starts again: only what was saved is left. */
    private fun restartApp() {
        VoltTripResume.useContextForTests(null)
        VoltChargeStore.forgetCacheForTests()
        VoltLevelQuestions.forgetCacheForTests()
        VoltTripResume.init(app)
    }

    private fun guidance(active: Boolean) {
        `when`(routing.isNavigating).thenReturn(active)
        val listener = ArgumentCaptor.forClass(RoutingController.NavigationStateListener::class.java)
        verify(routing, atLeastOnce()).addNavigationStateListener(listener.capture())
        listener.value.onNavigationStateChanged(active)
    }

    private fun saved() = TripSnapshot.parse(prefs.getString(KEY, null)!!)!!

    private fun startsByItself() = ResumePlan.of(saved(), emptyList(), null).startGuidance

    private fun charge() {
        val start = ChargeStart(20.0, 2.0, System.currentTimeMillis() - 10 * MIN)
        VoltChargeStore.start(app, ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 50.0, start, 80.0))
    }

    private fun fixes(count: Int, speed: Float) = repeat(count) {
        VoltLevelQuestions.onFix(
            app,
            Location("test").also {
                it.latitude = 48.0
                it.longitude = 2.0
                it.speed = speed
            },
        )
    }

    @Test
    fun aCarStillAtTheChargerStaysChargingThroughTwoDeaths() {
        charge()
        restartApp()
        `when`(routing.isNavigating).thenReturn(false)
        fixes(2, 0f)
        guidance(true)
        assertEquals(TripSnapshot.Status.CHARGING, saved().status)
        assertTrue(saved().charging)

        fixes(5, 0f)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMinutes(3))
        assertEquals("the save of every minute keeps it", TripSnapshot.Status.CHARGING, saved().status)

        restartApp()
        assertNotNull("still charging", VoltChargeStore.active(app))
        assertFalse("nothing starts by itself", startsByItself())
    }

    @Test
    fun aCarThatLeftBeforeTheGuidanceIsDriving() {
        charge()
        restartApp()
        `when`(routing.isNavigating).thenReturn(false)
        fixes(4, 10f)
        guidance(true)
        assertNull(VoltChargeStore.active(app))
        assertEquals(1, VoltChargeStore.stops(app).size)
        assertEquals("trip-test", saved().tripId)
        assertEquals(TripSnapshot.Status.DRIVING, saved().status)
        assertTrue("killed on the road, it goes on", startsByItself())
    }

    @Test
    fun aCarLeavingWithTheGuidanceIsDrivingFromThen() {
        charge()
        guidance(true)
        assertFalse(startsByItself())
        fixes(4, 10f)
        assertNull(VoltChargeStore.active(app))
        assertEquals(TripSnapshot.Status.DRIVING, saved().status)
        assertTrue(startsByItself())
    }

    private companion object {
        const val KEY = "volt_trip_snapshot"
        const val MIN = 60_000L
    }
}

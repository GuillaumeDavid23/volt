package fr.hexoria.volt.app

import android.location.Location
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.ArrivalEstimate
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.charge.RoadAhead
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.garage.GarageVehicle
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
    private val phone get() = MwmApplication.from(app).locationHelper
    private val prefs get() = PreferenceManager.getDefaultSharedPreferences(app)
    private val mocks = mutableListOf<MockedStatic<*>>()
    private val nativePoints = VoltTripResume.routePoints
    private val nativePass = VoltChargeOffer.passStop
    private var stopPassed = false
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
        VoltTripResume.routePick = { null }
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
        VoltChargeOffer.passStop = nativePass
        VoltAutoStops.clear()
        `when`(phone.savedLocation).thenReturn(null)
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
    }

    @Test
    fun aCarLeavingWithTheGuidanceIsDrivingFromThen() {
        charge()
        guidance(true)
        fixes(4, 10f)
        assertNull(VoltChargeStore.active(app))
        assertEquals(TripSnapshot.Status.DRIVING, saved().status)
    }

    /** The guidance kept the level typed before plugging in, and called the arrival short, all along the charge. */
    @Test
    fun theGuidanceShowsTheChargeAndNotTheLevelBeforeIt() {
        val road = VoltRoadAhead.now
        VoltRoadAhead.now = { VoltRoadAhead.Seen(RoadAhead(30.0, 5.0, toNextCharge = false), null) }
        VoltVehicle.charging = { VoltChargeShown.now(app, it) }
        try {
            VoltSetup.manual.restore(20.0, System.currentTimeMillis() - 10 * MIN)
            assertEquals(20.0, VoltVehicle.shown().battery!!.socPercent, 0.01)
            charge()
            fixes(1, 0f)
            val now = System.currentTimeMillis()
            val shown = VoltVehicle.shown(100.0, 3600.0, nowMs = now)
            val estimated = VoltChargeStore.active(app)!!.progressAt(now).socPercent
            assertTrue("$estimated", estimated > 21.0)
            assertEquals(estimated, shown.battery!!.socPercent, 0.01)
            assertEquals("said to be an estimate", DataOrigin.ESTIMATED, shown.origin)
            assertEquals("leaving at 80 %", ArrivalEstimate.Ok(50.0, false), shown.arrival)
            assertEquals("a charge ahead", ArrivalEstimate.ChargingPlanned(false), shown(stopsAhead = true).arrival)
            assertNull("no route", VoltVehicle.shown().arrival)
            assertEquals("what is recorded stays", 20.0, VoltVehicle.snapshot().battery!!.socPercent, 0.01)

            VoltChargeStore.end(app, null)
            assertEquals(20.0, VoltVehicle.shown().battery!!.socPercent, 0.01)
        } finally {
            VoltRoadAhead.now = road
            VoltVehicle.charging = null
        }
    }

    private fun shown(stopsAhead: Boolean) = VoltVehicle.shown(100.0, 3600.0, stopsAhead)

    /** A trip through a charger whose point is [meters] north of where the car parks. */
    private fun chargerAhead(meters: Double) {
        val lat = 48.0 + meters / M_PER_DEGREE
        VoltAutoStops.put(lat, 2.0, VoltAutoStops.Entry("S1", null, 0))
        VoltTripResume.routePoints = {
            arrayOf(
                RouteMarkData("Borne", null, RouteMarkType.Intermediate, 0, true, false, stopPassed, lat, 2.0),
                RouteMarkData("Arrivée", null, RouteMarkType.Finish, 0, true, false, false, 48.5, 2.5),
            )
        }
        VoltChargeOffer.passStop = {
            assertFalse("passed once", stopPassed)
            stopPassed = true
            true
        }
    }

    private fun at(meters: Double, speed: Float, atMs: Long) = Location("test").also {
        it.latitude = 48.0 - meters / M_PER_DEGREE
        it.longitude = 2.0
        it.speed = speed
        it.elapsedRealtimeNanos = atMs * 1_000_000
        `when`(phone.savedLocation).thenReturn(it)
        VoltLevelQuestions.onFix(app, it, atMs)
    }

    /** Arrival beside the charger, charge without OBD2, level corrected, walk, app killed, return and departure. */
    @Test
    fun aWholeStopBesideTheCharger() {
        val t0 = System.currentTimeMillis() - 60 * MIN
        chargerAhead(60.0)
        guidance(true)
        at(200.0, 12f, t0 - 20_000)
        assertNull("still driving to it", VoltChargeOffer.reachedStop(app))
        at(0.0, 0f, t0)
        assertEquals("the charge is offered", "Borne", VoltChargeOffer.reachedStop(app)?.mTitle)
        assertFalse("a stop just reached may only be a queue", stopPassed)

        VoltChargeStore.start(
            app,
            ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 50.0, ChargeStart(20.0, 2.0, t0), 80.0),
        )
        at(0.0, 0f, t0 + 1000)
        assertTrue("the guidance no longer leads to the charger", stopPassed)
        assertNotNull(VoltChargeOffer.reachedStop(app))

        val estimated = VoltChargeStore.active(app)!!.progressAt(t0 + 10 * MIN).socPercent
        assertTrue("$estimated", estimated > 21.0)
        VoltSetup.manual.restore(estimated + 5, t0 + 10 * MIN)
        VoltChargeStore.sync(app, t0 + 10 * MIN)
        val corrected = VoltChargeStore.active(app)!!.progressAt(t0 + 10 * MIN).socPercent
        assertEquals(estimated + 5, corrected, 0.1)

        // The car screen goes off with the ignition, the driver walks to a restaurant.
        repeat(20) { at(20.0 * it, 1.3f, t0 + 11 * MIN + it * 15_000) }
        val away = at(400.0, 1.3f, t0 + 16 * MIN)
        assertEquals("the route waits at the car", 48.0, VoltCarPosition.forEngine(app, away).latitude, 1e-6)
        assertNotNull(VoltChargeStore.active(app))

        restartApp()
        guidance(true)
        assertTrue(VoltChargeStore.active(app)!!.progressAt(t0 + 20 * MIN).socPercent > corrected)
        repeat(20) { at(400.0 - 20.0 * it, 1.3f, t0 + 20 * MIN + it * 15_000) }
        assertNotNull("back at the car, still charging", VoltChargeStore.active(app))

        val left = t0 + 26 * MIN
        repeat(5) { at(-20.0 * it, 8f, left + it * 1000) }
        assertNull("the car left", VoltChargeStore.active(app))
        assertEquals(1, VoltChargeStore.stops(app).size)
        assertTrue("the trip goes on with the charge", VoltSetup.estimate.lastBattery!!.socPercent > corrected)
        assertEquals(TripSnapshot.Status.DRIVING, saved().status)
        assertTrue("only the arrival is ahead", VoltTripResume.routePoints().filterNot { it.mIsPassed }.size == 1)
    }

    @Test
    fun aStopWithNothingTouchedIsDoneOnceTheCarStoodThere() {
        val t0 = System.currentTimeMillis() - 60 * MIN
        chargerAhead(60.0)
        guidance(true)
        repeat(5) { at(0.0, 0f, t0 + it * MIN) }
        assertFalse(stopPassed)
        repeat(2) { at(0.0, 0f, t0 + (5 + it) * MIN) }
        assertTrue(stopPassed)
    }

    @Test
    fun aLongQueueBeforeTheChargerIsNotTheStop() {
        val t0 = System.currentTimeMillis() - 60 * MIN
        chargerAhead(250.0)
        guidance(true)
        repeat(20) { at(0.0, 0f, t0 + it * MIN) }
        assertFalse(stopPassed)
        assertNull(VoltChargeOffer.reachedStop(app))
    }

    private companion object {
        const val M_PER_DEGREE = 111_195.0
        const val KEY = "volt_trip_snapshot"
        const val MIN = 60_000L
    }
}

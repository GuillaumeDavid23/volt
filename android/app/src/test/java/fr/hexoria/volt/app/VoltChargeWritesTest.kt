package fr.hexoria.volt.app

import android.content.SharedPreferences
import android.location.Location
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.util.Distance
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.TripSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/**
 * What a death of the app leaves on disk: every state written while a charge opens and closes is looked at, and the
 * app is started again from each of them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltChargeWritesTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val prefs get() = PreferenceManager.getDefaultSharedPreferences(app)
    private val mocks = mutableListOf<MockedStatic<*>>()
    private val nativePoints = VoltTripResume.routePoints
    private val states = mutableListOf<Map<String, Any?>>()
    private val recorder = SharedPreferences.OnSharedPreferenceChangeListener { p, _ -> states += HashMap(p.all) }
    private lateinit var routing: RoutingController

    private fun trip(id: String) = TripSnapshot(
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
        tripId = id,
        guiding = true,
    )

    @Before
    fun setUp() {
        prefs.edit(commit = true) { clear().putString(TRIP, trip("trip-test").toJson()) }
        routing = mock(RoutingController::class.java)
        mocks += mockStatic(RoutingController::class.java).also {
            it.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        }
        finishAt(48.5, 2.5)
        VoltGarage.resetForTests()
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        VoltVehicle.use(VoltSetup.manual, VehicleProfile.PEUGEOT_E208_2020)
        restartApp()
    }

    @After
    fun tearDown() {
        prefs.unregisterOnSharedPreferenceChangeListener(recorder)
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

    private fun finishAt(lat: Double, lon: Double) {
        val finish = RouteMarkData("Arrivée", null, RouteMarkType.Finish, 0, true, false, false, lat, lon)
        VoltTripResume.routePick = { null }
        VoltTripResume.routePoints = { arrayOf(finish) }
    }

    private fun restartApp() {
        VoltTripResume.useContextForTests(null)
        VoltChargeStore.forgetCacheForTests()
        VoltLevelQuestions.forgetCacheForTests()
        VoltTripResume.init(app)
    }

    private fun restartFrom(state: Map<String, Any?>) {
        prefs.edit(commit = true) {
            clear()
            state.forEach { (key, value) ->
                when (value) {
                    is String -> putString(key, value)
                    is Long -> putLong(key, value)
                    is Float -> putFloat(key, value)
                    is Boolean -> putBoolean(key, value)
                    is Int -> putInt(key, value)
                }
            }
        }
        restartApp()
    }

    private fun guidance(active: Boolean) {
        `when`(routing.isNavigating).thenReturn(active)
        val listener = ArgumentCaptor.forClass(RoutingController.NavigationStateListener::class.java)
        verify(routing, atLeastOnce()).addNavigationStateListener(listener.capture())
        listener.value.onNavigationStateChanged(active)
    }

    private fun saved() = TripSnapshot.parse(prefs.getString(TRIP, null)!!)!!

    private fun session(minutesAgo: Int = 15): ChargeSession {
        val start = ChargeStart(20.0, 2.0, System.currentTimeMillis() - minutesAgo * MIN)
        return ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 50.0, start, 80.0)
    }

    private fun fixes(count: Int, speed: Float, lat: Double = 48.0) = repeat(count) {
        VoltLevelQuestions.onFix(
            app,
            Location("test").also {
                it.latitude = lat
                it.longitude = 2.0
                it.speed = speed
            },
        )
    }

    /** The trip says « charging » exactly when a charge is open; a closed one has its cost, once. */
    private fun assertWhole(state: Map<String, Any?>, closedWithCost: Boolean) {
        val open = state["volt_charge_session"] != null
        val status = TripSnapshot.parse(state[TRIP] as String)!!.status
        val expected = if (open) TripSnapshot.Status.CHARGING else TripSnapshot.Status.DRIVING
        assertEquals("trip and charge disagree", expected, status)
        val stops = (state["volt_charge_stops"] as String?).orEmpty().lines().count { it.isNotBlank() }
        assertEquals("cost", if (closedWithCost && !open) 1 else 0, stops)
    }

    @Test
    fun aDeathWhileTheChargeOpensLeavesAllOrNothing() {
        prefs.registerOnSharedPreferenceChangeListener(recorder)
        VoltChargeStore.start(app, session())
        assertTrue(states.isNotEmpty())
        states.forEach { assertWhole(it, closedWithCost = false) }
    }

    @Test
    fun aDeathAtAnyWriteWhileTheChargeClosesRecordsOneCost() {
        val session = session()
        VoltChargeStore.start(app, session)
        `when`(routing.isNavigating).thenReturn(true)
        val before = HashMap(prefs.all)
        prefs.registerOnSharedPreferenceChangeListener(recorder)
        fixes(1, 0f)
        fixes(4, 10f)
        prefs.unregisterOnSharedPreferenceChangeListener(recorder)
        assertNull(VoltChargeStore.active(app))

        (listOf(before) + states).toList().forEachIndexed { i, state ->
            assertWhole(state, closedWithCost = true)
            restartFrom(state)
            `when`(routing.isNavigating).thenReturn(true)
            // The car is still driving when the app is back.
            fixes(4, 10f)
            assertNull("state $i", VoltChargeStore.active(app))
            assertEquals("state $i: one charge, one cost", 1, VoltChargeStore.stops(app).size)
            assertEquals("state $i", TripSnapshot.Status.DRIVING, saved().status)
        }
    }

    @Test
    fun aTripKeptOnTheRoadSaysWhatIsLeftNotTheWholeRoute() {
        fun info(km: Double) = mock(RoutingInfo::class.java).also {
            ReflectionHelpers.setField(
                it,
                "distToTarget",
                Distance(km, "", Distance.Units.Kilometers.ordinal.toByte()),
            )
            ReflectionHelpers.setField(it, "totalTimeInSeconds", (km * 40).toInt())
        }
        `when`(routing.cachedRoutingInfo).thenReturn(info(181.0)) // from when the route was built
        mocks += mockStatic(Framework::class.java).also {
            it.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }.thenReturn(emptyArray())
        }
        val native = VoltTripResume.guidance
        VoltTripResume.guidance = { info(29.0) }
        try {
            guidance(true)
        } finally {
            VoltTripResume.guidance = native
        }
        assertEquals(29.0, saved().remainingKm!!, 0.01)
        assertEquals(29.0 * 40, saved().remainingS!!, 1.0)
    }

    @Test
    fun aTripLeftWithoutItsOpenChargeIsPutRightAtStart() {
        VoltChargeStore.start(app, session())
        // As an older version could leave it: the charge open, the trip already driving.
        prefs.edit(commit = true) { putString(TRIP, trip("trip-test").copy(guiding = false).toJson()) }
        restartApp()
        VoltTripResume.reconcileCharge(app)
        assertEquals(TripSnapshot.Status.CHARGING, saved().status)
        assertTrue(saved().charging)
    }

    @Test
    fun guidanceToAnotherPlaceAskedWhilePluggedInKeepsCharging() {
        VoltChargeStore.start(app, session())
        fixes(3, 0f)
        finishAt(49.5, 3.5)
        guidance(true)
        assertNotNull("still plugged in", VoltChargeStore.active(app))
        assertEquals(TripSnapshot.Status.CHARGING, saved().status)
        assertEquals("the charge goes with the new trip", saved().tripId, VoltChargeStore.openSession(app)?.tripId)

        fixes(4, 10f)
        assertNull(VoltChargeStore.active(app))
        assertEquals(TripSnapshot.Status.DRIVING, saved().status)
        assertEquals(1, VoltChargeStore.stops(app).size)
    }

    @Test
    fun aChargeStartedOutsideAnyTripGoesOnWithTheGuidance() {
        prefs.edit(commit = true) { remove(TRIP) }
        restartApp()
        VoltChargeStore.start(app, session())
        fixes(3, 0f)
        guidance(true)
        assertNotNull(VoltChargeStore.active(app))
        assertEquals(TripSnapshot.Status.CHARGING, saved().status)
    }

    @Test
    fun anOldChargeForgottenElsewhereEndsWithTheGuidance() {
        VoltChargeStore.start(app, session(minutesAgo = 600))
        finishAt(49.5, 3.5)
        guidance(true)
        assertNull("never seen at the charger: nothing says it still charges", VoltChargeStore.active(app))
        assertTrue(VoltChargeStore.stops(app).isEmpty())
        assertEquals(TripSnapshot.Status.DRIVING, saved().status)
    }

    @Test
    fun theDurationStopsGrowingOnceTheCarLeft() {
        val session = session()
        VoltChargeStore.start(app, session)
        fixes(1, 0f)
        fixes(4, 10f)
        val left = VoltLevelQuestions.leftAtMs(app, session)!!
        // A red light 170 m after the charger, then the road again.
        fixes(1, 0f, lat = 48.00153)
        fixes(4, 10f, lat = 48.003)
        assertEquals(left, VoltLevelQuestions.leftAtMs(app, session))
    }

    @Test
    fun anotherVehicleNeverTakesTheChargeUnderWay() {
        val session = session()
        VoltChargeStore.start(app, session)
        val other = VehicleProfile.PEUGEOT_E208_2020.copy(id = "other", usableCapacityKwh = 90.0)
        val level = session.progressAt(System.currentTimeMillis()).socPercent
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(other)).select("other") }

        assertNull("closed with its own car", VoltChargeStore.active(app))
        val stop = VoltChargeStore.stops(app).single()
        assertEquals((level - 20) / 100 * session.car.usableKwh, stop.storedKwh, 0.1)
        assertNull("nothing is known of the other car", VoltSetup.estimate.lastBattery)
        assertNull(VoltSetup.manual.lastBattery)

        VoltGarage.update(app) { it.select(VehicleProfile.PEUGEOT_E208_2020.id) }
        assertEquals("the car that charged keeps its level", level, VoltSetup.estimate.lastBattery!!.socPercent, 0.5)
    }

    @Test
    fun theChargeIsReadBackWithTheCarThatWasPluggedIn() {
        val session = session()
        VoltChargeStore.start(app, session)
        VoltVehicle.use(null, VehicleProfile.PEUGEOT_E208_2020.copy(usableCapacityKwh = 90.0, maxAcKw = 22.0))
        restartApp()
        val again = VoltChargeStore.active(app)!!
        assertEquals(session.car.usableKwh, again.car.usableKwh, 1e-9)
        assertEquals(session.car.maxAcKw, again.car.maxAcKw, 1e-9)
        assertEquals(session.car.dcCurve.points, again.car.dcCurve.points)
        assertEquals(VehicleProfile.PEUGEOT_E208_2020.id, VoltChargeStore.vehicleId(app))
    }

    @Test
    fun aFarPositionWithoutSpeedNorAccuracyOnlyRaisesADoubt() {
        val session = session()
        VoltChargeStore.start(app, session)
        `when`(routing.isNavigating).thenReturn(true)
        fixes(1, 0f)
        val poor = Location("test").also {
            it.latitude = 48.05
            it.longitude = 2.0
        }
        repeat(5) { VoltLevelQuestions.onFix(app, poor) }
        assertNotNull("not closed on a guess", VoltChargeStore.active(app))
        assertTrue(VoltLevelQuestions.mayHaveLeft(app, session))
        restartApp()
        assertTrue("kept through a restart", VoltLevelQuestions.mayHaveLeft(app, session))
        fixes(1, 0f)
        assertEquals("seen at the charger again", false, VoltLevelQuestions.mayHaveLeft(app, session))
    }

    private companion object {
        const val TRIP = "volt_trip_snapshot"
        const val MIN = 60_000L
    }
}

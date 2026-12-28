package fr.hexoria.volt.app

import android.location.Location
import android.os.SystemClock
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.garage.GarageVehicle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

/** What the guidance is told of the car while it charges, position after position. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltCarPositionTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val routing = mock(RoutingController::class.java)
    private val nativePoints = VoltTripResume.routePoints
    private lateinit var singleton: MockedStatic<RoutingController>
    private var now = System.currentTimeMillis()
    private var fixNanos = SystemClock.elapsedRealtimeNanos()

    @Before
    fun guidingAndCharging() {
        clean()
        singleton = mockStatic(RoutingController::class.java)
        singleton.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        `when`(routing.isNavigating).thenReturn(true)
        VoltTripResume.routePoints = { emptyArray() }
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        VoltVehicle.use(VoltSetup.manual, VehicleProfile.PEUGEOT_E208_2020)
        VoltChargeStore.start(
            app,
            ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 100.0, ChargeStart(18.0, 2.0, now), 80.0),
        )
    }

    @After
    fun tearDown() {
        VoltTripResume.routePoints = nativePoints
        singleton.close()
        clean()
        VoltVehicle.use(null)
    }

    private fun clean() {
        PreferenceManager.getDefaultSharedPreferences(app).edit(commit = true) { clear() }
        VoltChargeStore.forgetCacheForTests()
        VoltLevelQuestions.reset(app)
        VoltGarage.resetForTests()
        VoltSetup.manual.clear()
        VoltSetup.estimate.clear()
    }

    /** One position as the app gets it: the listeners first, then the engine. Returns what the engine is told. */
    private fun fix(meters: Double, speedMps: Double?): Pair<Location, Location> {
        now += 1000
        fixNanos += 1_000_000_000
        val phone = Location("gps").apply {
            latitude = 48.0 + meters / 111_195.0
            longitude = 2.0
            accuracy = 5f
            speedMps?.let { speed = it.toFloat() }
            elapsedRealtimeNanos = fixNanos
        }
        VoltLevelQuestions.onFix(app, phone, now)
        return phone to VoltCarPosition.forEngine(app, phone)
    }

    private fun assertFollowed(meters: Double, speedMps: Double?) {
        val (phone, engine) = fix(meters, speedMps)
        assertSame("$meters m at $speedMps m/s", phone, engine)
    }

    private fun assertParked(meters: Double, speedMps: Double) {
        val (_, engine) = fix(meters, speedMps)
        assertEquals("$meters m at $speedMps m/s", 48.0, engine.latitude, 1e-9)
        assertEquals(0f, engine.speed)
    }

    @Test
    fun theGuidanceStaysAtTheChargerDuringTheMealThenFollowsTheCar() {
        assertFollowed(0.0, 0.0)
        (40..300 step 5).forEach { assertParked(it.toDouble(), 1.4) }
        repeat(100) { assertParked(300.0, 0.0) }
        assertEquals("the charge goes on", 18.0, VoltChargeStore.active(app)!!.startSoc, 0.0)
        (300 downTo 35 step 5).forEach { assertParked(it.toDouble(), 1.4) }
        assertFollowed(5.0, 0.5)
        // Drives off without ending the charge, on the phone nor in the car.
        listOf(10.0, 25.0, 45.0, 70.0).forEach { assertFollowed(it, 8.0) }
        assertNull("closed by itself", VoltChargeStore.active(app))
        repeat(20) { assertFollowed(150.0, 0.0) }
    }

    @Test
    fun aRestartDuringTheMealKeepsTheCarAtTheCharger() {
        fix(0.0, 0.0)
        assertParked(200.0, 1.4)
        VoltChargeStore.forgetCacheForTests()
        VoltLevelQuestions.forgetCacheForTests()
        assertParked(200.0, 0.0)
        // The car driven away from there after another restart is followed at once.
        VoltChargeStore.forgetCacheForTests()
        VoltLevelQuestions.forgetCacheForTests()
        assertFollowed(200.0, 9.0)
        repeat(5) { assertFollowed(250.0, 0.0) }
    }

    @Test
    fun withoutAChargeNothingChanges() {
        VoltChargeStore.end(app, null)
        assertFollowed(0.0, 0.0)
        assertFollowed(200.0, 1.4)
    }

    @Test
    fun outsideGuidanceTheMapShowsTheDriver() {
        fix(0.0, 0.0)
        `when`(routing.isNavigating).thenReturn(false)
        assertFollowed(200.0, 1.4)
    }

    @Test
    fun aPositionWithoutSpeedIsNeverHeldBack() {
        fix(0.0, 0.0)
        assertFollowed(200.0, null)
    }
}

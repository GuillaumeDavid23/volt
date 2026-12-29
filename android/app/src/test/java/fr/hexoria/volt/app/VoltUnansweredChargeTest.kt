package fr.hexoria.volt.app

import android.app.Application
import android.location.Location
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.DrivingDetector
import fr.hexoria.volt.ev.PriorityVehicleDataProvider
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.trip.BatteryInput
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

/**
 * Without OBD2, « did you charge? » asked on leaving a charger and never answered: ten minutes later the battery was
 * gone until the destination. The level goes on as if the car had not charged, and every screen says « to confirm ».
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = "fr-rFR",
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltUnansweredChargeTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val routing = mock(RoutingController::class.java)
    private val mocks = mutableListOf<MockedStatic<*>>()
    private val nativePoints = VoltTripResume.routePoints
    private val charger =
        RouteMarkData("⚡ Borne A", "", RouteMarkType.Intermediate, 0, true, true, false, 48.0, 2.0)
    private var now = System.currentTimeMillis()

    @Before
    fun setUp() {
        mockStatic(RoutingController::class.java).also { mocks += it }
            .`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        mockStatic(Framework::class.java).also { mocks += it }
            .`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }.thenReturn(emptyArray<RouteMarkData>())
        `when`(routing.isNavigating).thenReturn(true)
        `when`(routing.isVehicleRouterType).thenReturn(true)
        clean()
        VoltTripResume.routePoints = { arrayOf(charger) }
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        VoltVehicle.use(
            PriorityVehicleDataProvider(listOf(VoltSetup.manual, VoltSetup.estimate)),
            VehicleProfile.PEUGEOT_E208_2020,
        )
        // Typed on leaving home: only the estimate is left.
        VoltSetup.manual.restore(40.0, now - 10 * MIN, now + MIN)
        VoltSetup.estimate.anchor(VoltSetup.manual.lastBattery!!)
        VoltSetup.manual.clear()
    }

    @After
    fun tearDown() {
        VoltTripResume.routePoints = nativePoints
        clean()
        VoltVehicle.use(null)
        mocks.asReversed().forEach { it.close() }
    }

    private fun clean() {
        PreferenceManager.getDefaultSharedPreferences(app).edit(commit = true) { clear() }
        VoltChargeStore.forgetCacheForTests()
        VoltLevelQuestions.reset(app)
        VoltGarage.resetForTests()
        VoltSetup.manual.clear()
        VoltSetup.estimate.clear()
    }

    private fun fix(speed: Float, afterMs: Long = 1000L) {
        now += afterMs
        val here = Location("test").also {
            it.latitude = 48.0
            it.longitude = 2.0
            it.speed = speed
        }
        VoltLevelQuestions.onFix(app, here, now)
    }

    private fun leaveTheCharger() {
        fix(0f)
        fix(0f, 8 * MIN)
        repeat(3) { fix(10f) }
    }

    private fun stop() {
        fix(0f)
        fix(0f, DrivingDetector.STOP_MS)
    }

    private fun panel() = VoltNavTrip.panel(app, VoltGuidanceSignalTest.info(93.0))!!

    @Test
    fun withoutAnAnswerTheLevelStaysAndIsToConfirm() {
        leaveTheCharger()
        assertEquals("estimé", panel().socNowSource)
        fix(10f, 11 * MIN)

        assertFalse(VoltLevelQuestions.awaitingCharge)
        assertFalse(panel().levelLost)
        assertEquals("40\u00A0%", panel().socNow)
        assertEquals("à confirmer", panel().socNowSource)
        val line = VoltNavTrip.notificationLines(app, panel()).first()
        assertTrue(line, "à confirmer" in line)
        assertEquals("À confirmer", VoltBatteryUi.stateLine(app, VoltVehicle.snapshot()))
        // Another trip is not prepared on it without asking.
        val t = VoltVehicle.snapshot()
        assertEquals(40.0, (BatteryInput.choose(t.battery, t.usable, false) as BatteryInput.Ask).prefill!!, 0.1)

        stop()
        assertTrue("still asked at the next stop", DriverQuestions.board.current is DriverQuestion.LevelAfterCharge)
        DriverQuestions.board.answer("level-after-charge", DriverAnswer.No)
        assertEquals("estimé", panel().socNowSource)
        fix(0f)
        assertFalse(DriverQuestions.board.current is DriverQuestion.LevelAfterCharge)
    }

    @Test
    fun theQuestionComesBackAfterARestart() {
        leaveTheCharger()
        fix(10f, 11 * MIN)
        val saved = VoltSetup.estimate.lastBattery!!
        VoltLevelQuestions.reset(app) // As a new process: nothing asked any more.
        VoltSetup.estimate.clear()
        VoltSetup.estimate.resume(saved)
        fix(10f)
        assertEquals("à confirmer", panel().socNowSource)
        stop()
        assertTrue(DriverQuestions.board.current is DriverQuestion.LevelAfterCharge)
        // The level given at last is the one of the charge, not a correction.
        assertTrue(VoltLevelQuestions.chargeInDoubt)
        VoltSetup.enterManual(app, 80.0)
        assertEquals("80\u00A0%", panel().socNow)
    }

    /** Lost while the question waits: the figures of the plan do not come back meanwhile. */
    @Test
    fun aLevelLostWhileTheQuestionWaitsIsSaidLost() {
        leaveTheCharger()
        assertTrue(VoltLevelQuestions.awaitingCharge)
        VoltSetup.estimate.resume(VoltSetup.estimate.lastBattery!!.copy(uncertaintyPoints = 20.0, unseenPoints = 20.0))
        assertTrue(panel().levelLost)
    }

    private companion object {
        const val MIN = 60_000L
    }
}

package fr.hexoria.volt.app

import android.app.Activity
import android.location.Location
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.R
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DrivingDetector
import fr.hexoria.volt.ev.PriorityVehicleDataProvider
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.garage.GarageVehicle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A planned charging stop: what the charging screen opens with, and the level the trip goes on with. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltChargeStopTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val nativePoints = VoltTripResume.routePoints

    @Before
    fun clean() {
        PreferenceManager.getDefaultSharedPreferences(app).edit { clear() }
        VoltChargeStore.forgetCacheForTests()
        VoltSetup.manual.clear()
        VoltSetup.estimate.clear()
        VoltTripResume.routePick = { null }
        VoltTripResume.routePoints = { emptyArray() }
    }

    @After
    fun tearDown() {
        VoltTripResume.routePoints = nativePoints
        VoltAutoStops.clear()
        VoltLevelQuestions.reset(app)
        VoltGarage.resetForTests()
        clean()
        VoltVehicle.use(null)
    }

    private fun mark(title: String) =
        RouteMarkData(title, null, RouteMarkType.Intermediate, 0, true, false, true, 48.0, 2.0)

    @Test
    fun theScreenOpensWithThePlannedStopWhateverItsTitle() {
        val station = ChargingStation("S1", "Station", 48.0, 2.0, 120.0, setOf(Connector.CCS), source = "test")
        val stop = ChargeStop(StationOnRoute(station, 50.0, 0.0), 9.0, 38.0, 900.0)
        VoltAutoStops.put(48.0, 2.0, VoltAutoStops.Entry("S1", stop, 0))

        val intent = VoltChargeOffer.screen(app, mark("Another title"))

        assertEquals(120.0, intent.getDoubleExtra(VoltChargeActivity.EXTRA_KW, 0.0), 0.0)
        assertEquals(38.0, intent.getDoubleExtra(VoltChargeActivity.EXTRA_TARGET, 0.0), 0.0)
    }

    @Test
    fun awayFromAPlannedStopNothingIsPrefilled() {
        val intent = VoltChargeOffer.screen(app, null)
        assertFalse(intent.hasExtra(VoltChargeActivity.EXTRA_KW))
        assertFalse(intent.hasExtra(VoltChargeActivity.EXTRA_TARGET))
    }

    @Test
    fun theOfferStaysAsLongAsTheCarIsAtTheStop() {
        val activity = Robolectric.buildActivity(Activity::class.java).get()
        val panel = LayoutInflater.from(ContextThemeWrapper(activity, R.style.MwmTheme))
            .inflate(R.layout.layout_nav_bottom, null)
        val row = panel.findViewById<View>(R.id.volt_nav_charge_prompt)
        val text = panel.findViewById<TextView>(R.id.volt_nav_charge_text)
        VoltChargeOffer.bind(panel, null)
        assertEquals("hidden on the road", View.GONE, row.visibility)

        repeat(3) { VoltChargeOffer.bind(panel, mark("⚡ Station")) }
        assertEquals(View.VISIBLE, row.visibility)
        assertEquals("Follow the charge at Station?", text.text.toString())
        // The button moves with the height of the panel: a tap beside it must not open something else.
        row.performClick()
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(VoltChargeActivity::class.java.name, opened.component?.className)

        val session =
            ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 120.0, ChargeStart(9.0, 2.0, MIN), 38.0)
        VoltChargeStore.start(app, session)
        VoltChargeOffer.bind(panel, mark("⚡ Station"))
        assertEquals("the way back to a charge under way", View.VISIBLE, row.visibility)
        assertEquals(app.getString(R.string.volt_prep_charging), text.text.toString())

        VoltChargeStore.end(app, null)
        VoltChargeOffer.bind(panel, mark("⚡ Station"))
        assertEquals("cancelled: can be followed again", View.VISIBLE, row.visibility)

        VoltChargeStore.start(app, session)
        VoltChargeStore.end(app, session.finish(2 * MIN, 38.0).stop)
        VoltChargeOffer.bind(panel, mark("⚡ Station"))
        assertEquals("charged: nothing more to offer", View.GONE, row.visibility)

        VoltChargeOffer.bind(panel, null)
        VoltChargeOffer.bind(panel, mark("⚡ Next station"))
        assertEquals("the next stop has its own", View.VISIBLE, row.visibility)
    }

    /** The levels change height while the car is parked: 2 taps out of 6 opened the panel instead of the charge. */
    @Test
    fun theLevelsDoNotMoveTheOfferUnderTheFinger() {
        val panel = LayoutInflater.from(ContextThemeWrapper(app, R.style.MwmTheme))
            .inflate(R.layout.layout_nav_bottom, null)
        val row = panel.findViewById<View>(R.id.volt_nav_charge_prompt)
        val levels = panel.findViewById<View>(R.id.volt_nav_energy_trio)
        VoltChargeOffer.bind(panel, null)
        VoltChargeOffer.bind(panel, mark("⚡ Station"))
        assertEquals(View.VISIBLE, row.visibility)
        fun belowOffer(levelsPx: Int): Int {
            levels.visibility = View.VISIBLE
            levels.layoutParams.height = levelsPx
            levels.requestLayout()
            val width = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
            panel.measure(width, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            panel.layout(0, 0, panel.measuredWidth, panel.measuredHeight)
            var bottom = row.height
            var v = row
            while (v !== panel) {
                bottom += v.top
                v = v.parent as View
            }
            return panel.height - bottom
        }
        assertEquals(belowOffer(100), belowOffer(260))
    }

    @Test
    fun drivingOnWithTheChargeOpenKeepsTheEstimateAndAsks() {
        VoltVehicle.use(null, VehicleProfile.PEUGEOT_E208_2020)
        val now = System.currentTimeMillis()
        VoltSetup.manual.restore(9.0, now - 16 * MIN)
        val start = ChargeStart(9.0, 2.0, now - 15 * MIN)
        val session = ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 120.0, start, 38.0)
        VoltChargeStore.start(app, session)
        val expected = session.progressAt(now).socPercent

        VoltLevelQuestions.leaveCharger(app, session, now)

        assertNull("the charge is over", VoltChargeStore.active(app))
        assertEquals(1, VoltChargeStore.stops(app).size)
        assertNull("the level before the charge is gone", VoltSetup.manual.lastBattery)
        val level = VoltSetup.estimate.lastBattery!!
        assertEquals(DataOrigin.ESTIMATED, level.origin)
        assertEquals(expected, level.socPercent, 0.5)
        val question = DriverQuestions.board.current
        assertTrue("$question", question is DriverQuestion.ConfirmLevel)
    }

    private val left = Location("test").apply {
        latitude = 48.0
        longitude = 2.0
        speed = 10f
    }

    private fun charging(startMs: Long): ChargeSession {
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        VoltVehicle.use(VoltSetup.manual, VehicleProfile.PEUGEOT_E208_2020)
        VoltSetup.manual.restore(9.0, startMs - MIN)
        return ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 120.0, ChargeStart(9.0, 2.0, startMs), 38.0)
            .also { VoltChargeStore.start(app, it) }
    }

    private fun restartApp() {
        VoltChargeStore.forgetCacheForTests()
        VoltLevelQuestions.forgetCacheForTests()
    }

    private fun fixes(count: Int, speed: Float) = repeat(count) {
        VoltLevelQuestions.onFix(app, Location(left).also { it.speed = speed })
    }

    private fun guiding(active: Boolean, block: () -> Unit) {
        val routing = mock(RoutingController::class.java)
        `when`(routing.isNavigating).thenReturn(active)
        mockStatic(RoutingController::class.java).use {
            it.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
            block()
        }
    }

    @Test
    fun leavingBeforeTheGuidanceClosesTheChargeOnceItStarts() {
        val session = charging(System.currentTimeMillis() - 15 * MIN)
        restartApp()
        guiding(false) {
            fixes(1, 0f)
            fixes(3, 10f)
            assertNotNull("without the guidance, the driver may be gone without the car", VoltChargeStore.active(app))
            assertNotNull(VoltLevelQuestions.leftAtMs(app, session))
        }
        restartApp()
        guiding(true) {
            assertTrue(VoltLevelQuestions.closeIfLeft(app))
            assertNull("the charge is over", VoltChargeStore.active(app))
            assertFalse("closed once", VoltLevelQuestions.closeIfLeft(app))
            fixes(5, 10f)
        }
        assertEquals("recorded once", 1, VoltChargeStore.stops(app).size)
        assertNull("nothing to type on the move", DriverQuestions.board.current)
        val later = System.currentTimeMillis() + MIN
        standing(later)
        assertNull("a red light", DriverQuestions.board.current)
        // As in the app: the estimate follows once no typed level is left.
        VoltVehicle.use(PriorityVehicleDataProvider(listOf(VoltSetup.manual, VoltSetup.estimate)))
        VoltSetup.estimate.resume(VoltSetup.estimate.lastBattery!!.copy(socPercent = 21.0))
        standing(later + DrivingDetector.STOP_MS)
        val asked = DriverQuestions.board.current
        assertEquals("the level now, not the one on leaving", DriverQuestion.ConfirmLevel(21), asked)
        fixes(1, 3f)
        assertNull("creeping in the car park", DriverQuestions.board.current)
    }

    private fun standing(atMs: Long) = VoltLevelQuestions.onFix(app, Location(left).also { it.speed = 0f }, atMs)

    @Test
    fun aRedLightRightAfterTheGuidanceStartsDoesNotHideTheDeparture() {
        charging(System.currentTimeMillis() - 15 * MIN)
        guiding(false) { fixes(4, 10f) }
        guiding(true) { fixes(1, 0f) }
        assertNull(VoltChargeStore.active(app))
    }

    @Test
    fun aCarStandingAtTheChargerKeepsCharging() {
        charging(System.currentTimeMillis() - 15 * MIN)
        guiding(false) { fixes(3, 0f) }
        restartApp()
        guiding(true) {
            assertFalse(VoltLevelQuestions.closeIfLeft(app))
            fixes(20, 0f)
        }
        assertNotNull(VoltChargeStore.active(app))
        assertTrue(VoltChargeStore.stops(app).isEmpty())
    }

    @Test
    fun theLevelTypedAfterLeavingIsKept() {
        charging(System.currentTimeMillis() - 15 * MIN)
        guiding(false) { fixes(4, 10f) }
        VoltSetup.manual.restore(31.0, System.currentTimeMillis())
        guiding(true) { fixes(1, 10f) }
        assertNull(VoltChargeStore.active(app))
        assertEquals(31.0, VoltSetup.manual.lastBattery!!.socPercent, 0.0)
        assertNull("nothing to confirm", DriverQuestions.board.current)
    }

    @Test
    fun aLevelConfirmedAfterTheChargeClosedItselfIsNotRecordedTwice() {
        val session = charging(System.currentTimeMillis() - 15 * MIN)
        // The driver opens the level picker, the car leaves with the guidance, then the level is confirmed.
        guiding(true) { fixes(4, 10f) }
        val stop = session.finish(System.currentTimeMillis(), 30.0).stop
        assertFalse(VoltChargeStore.endOnce(app, session, stop))
        assertEquals(1, VoltChargeStore.stops(app).size)

        val next = charging(System.currentTimeMillis())
        assertFalse("another charge is not ended by an old picker", VoltChargeStore.endOnce(app, session, stop))
        assertTrue(VoltChargeStore.endOnce(app, next, stop))
        assertEquals(2, VoltChargeStore.stops(app).size)
    }

    @Test
    fun aDepartureIsNoticedWithPositionsWithoutSpeed() {
        val session = charging(System.currentTimeMillis() - 15 * MIN)
        guiding(false) {
            repeat(20) { second ->
                val fix = Location("test").apply {
                    latitude = 48.0 + second * 14 / 111_195.0
                    longitude = 2.0
                    accuracy = 10f
                    elapsedRealtimeNanos = (second + 1) * 1_000_000_000L
                }
                VoltLevelQuestions.onFix(app, fix)
            }
        }
        assertNotNull(VoltLevelQuestions.leftAtMs(app, session))
    }

    private companion object {
        const val MIN = 60_000L
    }
}

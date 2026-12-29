package fr.hexoria.volt.app

import android.app.Dialog
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** After a charge, the check of the rest of the trip survives a turned screen, during the computation or after it. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = "fr-rFR-w412dp-h915dp-xhdpi",
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltChargeReplanTest {
    private val routing = mock(RoutingController::class.java)
    private val mocks = mutableListOf<MockedStatic<*>>()
    private val nativePoints = VoltTripResume.routePoints
    private lateinit var screen: ActivityController<AppCompatActivity>
    private var done = 0

    @Before
    fun setUp() {
        mockStatic(RoutingController::class.java).also { mocks += it }
            .`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        `when`(routing.isNavigating).thenReturn(true)
        `when`(routing.isVehicleRouterType).thenReturn(true)
        val core = mockStatic(Framework::class.java).also { mocks += it }
        core.`when`<DoubleArray> { Framework.nativeGetRouteEnergyProfile() }.thenReturn(CORRIDOR)
        core.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }.thenReturn(emptyArray())
        goTo(48.0)
        open()
    }

    private fun goTo(lat: Double) {
        val end = RouteMarkData("", "", RouteMarkType.Finish, 0, true, false, false, lat, 2.0)
        VoltTripResume.routePick = { null }
        VoltTripResume.routePoints = { arrayOf(end) }
    }

    @After
    fun tearDown() {
        screen.get().finish()
        screen.destroy()
        VoltTripResume.routePoints = nativePoints
        mocks.asReversed().forEach { it.close() }
    }

    private fun open() {
        screen = Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }
        screen.setup()
        VoltChargeReplan.resume(screen.get(), { done++ }, {})
    }

    private fun turn() {
        screen.pause().stop().destroy()
        open()
    }

    private fun check() = VoltChargeReplan.check(screen.get(), 80.0, { done++ }, {})

    /** The computation runs on its own thread, the answer comes back on the main one. */
    private fun waitForDialog(): Dialog {
        repeat(TRIES) {
            shadowOf(Looper.getMainLooper()).idle()
            ShadowDialog.getLatestDialog()?.let { return it }
            Thread.sleep(PAUSE_MS)
        }
        error("no dialog")
    }

    private fun accept(dialog: Dialog) {
        (dialog as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun turnedDuringTheComputationTheNewScreenGetsTheAnswer() {
        check()
        turn()
        val dialog = waitForDialog()
        assertTrue(dialog.isShowing)
        accept(dialog)
        assertEquals(1, done)
    }

    @Test
    fun turnedBeforeTheAnswerItIsAskedAgainOnce() {
        check()
        val first = waitForDialog()
        turn()
        assertFalse(first.isShowing)
        val second = ShadowDialog.getLatestDialog()
        assertNotSame(first, second)
        accept(second)
        assertEquals(1, done)
        turn()
        assertEquals("answered: not asked a third time", second, ShadowDialog.getLatestDialog())
    }

    @Test
    fun anotherTripMeanwhileIsNotAskedAbout() {
        check()
        goTo(49.0)
        repeat(TRIES) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done == 0) Thread.sleep(PAUSE_MS)
        }
        assertEquals(1, done)
        assertNull(ShadowDialog.getLatestDialog())
    }

    private companion object {
        const val TRIES = 200
        const val PAUSE_MS = 20L

        /** [lat, lon, distance m, time s, altitude m] per point: 20 km on the flat. */
        val CORRIDOR = doubleArrayOf(48.0, 2.0, 0.0, 0.0, 50.0, 48.18, 2.0, 20_000.0, 1_200.0, 50.0)
    }
}

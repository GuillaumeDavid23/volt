package fr.hexoria.volt.app

import android.app.Dialog
import android.os.Looper
import android.os.SystemClock
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.ask.DriverNotice
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.garage.GarageVehicle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDialog

/**
 * « Je repars », other stops accepted, and the car drives off at once: the guidance is never left, on the old route
 * until the new one is ready. The engine is played by a list of points, and a route it is computing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = "fr-rFR-w412dp-h915dp-xhdpi",
    shadows = [VoltGuidedStopsTest.Core::class],
)
class VoltGuidedStopsTest {
    class Point(val name: String, val lat: Double, val passed: Boolean = false)

    @Implements(Framework::class)
    object Core {
        val points = ArrayList<Point>()
        val built = ArrayList<List<String>>()
        var profile: DoubleArray? = null
        var drivenM = 0.0
        private var status = 0
        private var computed: List<Point>? = null

        fun reset() {
            points.clear()
            built.clear()
            computed = null
            status = 0
        }

        /** The route through the new stop is there, or there is none. */
        fun answer(ok: Boolean) {
            val new = checkNotNull(computed) { "no route asked" }
            computed = null
            status = if (ok) 2 else 3
            if (!ok) return
            points.clear()
            points += new
            built += new.map { it.name }
        }

        val computing get() = computed != null

        private fun compute(points: List<Point>): Boolean {
            computed = points.filterNot { it.passed }
            status = 1
            return true
        }

        @JvmStatic
        @Implementation
        fun nativeGetRoutePoints(): Array<RouteMarkData> = points.mapIndexed { i, p ->
            val type = when (i) {
                0 -> RouteMarkType.Start
                points.lastIndex -> RouteMarkType.Finish
                else -> RouteMarkType.Intermediate
            }
            RouteMarkData(p.name, "", type, maxOf(0, i - 1), true, false, p.passed, p.lat, 0.0)
        }.toTypedArray()

        @JvmStatic
        @Implementation
        fun nativeGetRouteEnergyProfile(): DoubleArray? = profile

        @JvmStatic
        @Implementation
        fun nativeGetRouteDistanceFromBeginM(): Double = drivenM

        @JvmStatic
        @Implementation
        fun nativeVoltStopStatus(): Int = status

        @JvmStatic
        @Implementation
        @Suppress("LongParameterList", "UNUSED_PARAMETER")
        fun nativeVoltReplaceStopWhileFollowing(
            title: String?,
            subtitle: String?,
            lat: Double,
            lon: Double,
            oldLat: Double,
            oldLon: Double,
        ): Boolean = compute(points.map { if (it.lat == oldLat) Point(title.orEmpty(), lat) else it })

        @JvmStatic
        @Implementation
        @Suppress("UNUSED_PARAMETER")
        fun nativeVoltAddStopWhileFollowing(
            title: String?,
            subtitle: String?,
            lat: Double,
            lon: Double,
            position: Int,
        ): Boolean {
            val passed = points.count { it.passed }
            return compute(points.toMutableList().apply { add(1 + passed + position, Point(title.orEmpty(), lat)) })
        }

        @JvmStatic
        @Implementation
        @Suppress("LongParameterList", "UNUSED_PARAMETER")
        fun nativeAddRoutePoint(
            title: String?,
            subtitle: String?,
            type: RouteMarkType,
            isMyPosition: Boolean,
            lat: Double,
            lon: Double,
            allowOptimization: Boolean,
        ): Boolean = points.add(points.size - 1, Point(title.orEmpty(), lat)).let { true }

        @JvmStatic
        @Implementation
        @Suppress("UNUSED_PARAMETER")
        fun nativeRemoveRoutePoint(type: RouteMarkType, intermediateIndex: Int) {
            points.removeAt(1 + intermediateIndex)
        }

        @JvmStatic
        @Implementation
        fun nativeMoveRoutePoint(currentIndex: Int, targetIndex: Int) {
            points.add(targetIndex, points.removeAt(currentIndex))
        }
    }

    private val app get() = RuntimeEnvironment.getApplication()
    private val controller = mock(RoutingController::class.java)
    private val nativePassStop = VoltChargeOffer.passStop
    private lateinit var routing: MockedStatic<RoutingController>
    private val told = mutableListOf<DriverNotice>()
    private val listen: (DriverNotice) -> Unit = { told += it }
    private var changed = 0

    /** Due north, 1 km every 0.009 degree, at 90 km/h. */
    private val road = (0..KM).map { RoutePoint(lat(it), 0.0, it * 1000.0, it * 40.0) }

    private fun lat(km: Int) = 45.0 + km * 0.009

    @Before
    fun setUp() {
        Core.reset()
        Core.profile = road.flatMap { listOf(it.lat, it.lon, it.distM, it.timeS, 90.0) }.toDoubleArray()
        Core.points += listOf(Point("start", lat(0)), Point("left", lat(1), passed = true), Point("finish", lat(KM)))
        routing = mockStatic(RoutingController::class.java)
        routing.`when`<Any> { RoutingController.get() }.thenReturn(controller)
        `when`(controller.isNavigating).thenReturn(true)
        `when`(controller.isVehicleRouterType).thenReturn(true)
        VoltChargeOffer.passStop = {
            val next = Core.points.indexOfFirst { !it.passed && it.name != "start" }
            val p = Core.points[next]
            Core.points[next] = Point(p.name, p.lat, passed = true)
            true
        }
        DriverQuestions.board.addNoticeListener(listen)
    }

    @After
    fun tearDown() {
        // What every test here is about.
        verify(controller, never()).resetToPlanningStateIfNavigating()
        verify(controller, never()).checkAndBuildRoute()
        verify(controller, never()).removeStop(any(RouteMarkType::class.java) ?: RouteMarkType.Intermediate, anyInt())
        DriverQuestions.board.removeNoticeListener(listen)
        VoltChargeOffer.passStop = nativePassStop
        VoltStopAdder.cancel()
        VoltAutoStops.clear()
        VoltChargeReplan.stationsAlong = VoltRouteCharging::stationsAlong
        VoltGarage.resetForTests()
        routing.close()
        Core.reset()
        Core.profile = null
    }

    private fun has(name: String, km: Int) = Core.points.add(Core.points.size - 1, Point(name, lat(km)))

    private fun station(km: Int) = StationOnRoute(
        ChargingStation("$km", "S$km", lat(km), 0.0, 150.0, setOf(Connector.CCS), source = "test"),
        km.toDouble(),
        0.0,
    )

    private fun stop(km: Int) = ChargeStop(station(km), 15.0, 60.0, 900.0)

    private fun change(remove: List<Int>, add: List<Int>) =
        VoltGuidedStops.change(app, remove.map(::station), add.map(::stop), RouteCorridor(road)) { changed++ }

    private fun names() = Core.points.filterNot { it.passed }.map { it.name }.drop(1).dropLast(1)

    private fun kms() = Core.points.filterNot { it.passed }.drop(1).dropLast(1)
        .map { Math.round((it.lat - 45.0) / 0.009).toInt() }

    private fun answer(ok: Boolean = true) {
        Core.answer(ok)
        VoltStopAdder.tick(app, SystemClock.elapsedRealtime())
    }

    @Test
    fun theOldRouteStaysUntilTheOneThroughTheAcceptedChargerIsReady() {
        has("closed", 50)
        change(listOf(50), listOf(70))
        assertEquals("driven until then", listOf(50), kms())
        VoltStopAdder.tick(app, SystemClock.elapsedRealtime())
        assertEquals(0, changed)
        answer()
        assertEquals("the accepted one, no other", listOf(70), kms())
        assertEquals(1, changed)
        assertEquals(DriverNotice.STOPS_CHANGED, told.last())
        assertFalse(VoltStopAdder.busy)
    }

    @Test
    fun withoutAnotherRouteTheOldOneGoesOn() {
        has("closed", 50)
        change(listOf(50), listOf(70))
        answer(ok = false)
        assertEquals(listOf(50), kms())
        assertEquals(0, changed)
        assertEquals(DriverNotice.STOPS_NOT_CHANGED, told.last())
    }

    /** Before the driver's own stop or after it, as the road passes them. */
    @Test
    fun theDriversOwnStopKeepsItsPlace() {
        has("closed", 50)
        has("the driver's own", 90)
        change(listOf(50), listOf(150, 40))
        answer()
        answer()
        assertEquals(listOf(40, 90, 150), kms())
        assertEquals("the driver's own", names()[1])
    }

    @Test
    fun aChargerFurtherThanTheDriversStopDoesNotTakeThePlaceBefore() {
        has("closed", 50)
        has("the driver's own", 90)
        change(listOf(50), listOf(120))
        answer()
        assertEquals(listOf(90, 120), kms())
        assertEquals(1, changed)
    }

    @Test
    fun aRefusedChangePutsThePointsBackWhereTheRouteStillGoes() {
        has("closed", 50)
        has("the driver's own", 90)
        change(listOf(50), listOf(120))
        answer(ok = false)
        assertEquals(listOf(50, 90), kms())
        assertEquals(listOf("start", "left", "closed", "the driver's own", "finish"), Core.points.map { it.name })
    }

    @Test
    fun theNextStopsNoLongerNeededArePassed() {
        has("a", 50)
        has("b", 90)
        has("c", 130)
        change(listOf(50, 90), emptyList())
        assertEquals(listOf("c"), names())
        assertEquals(1, changed)
        assertFalse("the guidance builds it itself", Core.computing)
    }

    @Test
    fun aLaterStopNoLongerNeededIsTakenOffAndTheNextKept() {
        has("a", 50)
        has("b", 90)
        change(listOf(90), emptyList())
        assertEquals(0, changed)
        answer()
        assertEquals(listOf("a"), names())
        assertEquals(listOf("start", "a", "finish"), Core.built.single())
        assertEquals(1, changed)
    }

    @Test
    fun aLaterStopThatCannotBeTakenOffIsStillThere() {
        has("a", 50)
        has("b", 90)
        change(listOf(90), emptyList())
        answer(ok = false)
        assertEquals(listOf("a", "b"), names())
    }

    @Test
    fun removingTheSecondVisitKeepsTheFirstAtTheSameCoordinates() {
        has("first", 50)
        has("turn", 90)
        has("return", 50)
        VoltGuidedStops.remove(app, VoltSpareCharge.pointsAhead().takeLast(1)) { changed++ }
        answer()
        assertEquals(listOf("first", "turn"), names())
    }

    @Test
    fun nothingToTakeOffIsSaid() {
        has("a", 50)
        VoltGuidedStops.remove(app, emptyList()) { changed++ }
        assertEquals(listOf("a"), names())
        assertEquals(0, changed)
        assertEquals(DriverNotice.STOPS_NOT_CHANGED, told.last())
    }

    @Test
    fun aStopOfTheDriverIsTakenOffInTheSameWay() {
        has("a", 50)
        has("the driver's own", 90)
        VoltGuidedStops.remove(app, VoltSpareCharge.pointsAhead().takeLast(1)) { changed++ }
        answer()
        assertEquals(listOf("a"), names())
        assertEquals(1, changed)
    }

    /** From the window itself, with the planner: charged less than planned, the charger ahead is not enough. */
    @Test
    fun theWindowAfterAChargeNeverLeavesTheGuidance() {
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        has("⚡ S190", 190)
        VoltAutoStops.put(lat(190), 0.0, VoltAutoStops.Entry("190", stop(190), 0))
        VoltChargeReplan.stationsAlong = { listOf(60, 80, 100, 120, 190).map(::station) }
        val screen = Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }
        screen.setup()
        VoltChargeReplan.check(screen.get(), 50.0, {}, {})
        (dialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("a route is computed", Core.computing)
        assertEquals("driven until then", listOf(190), kms())
        repeat(3) { if (Core.computing) answer() }
        assertTrue("${kms()}", kms().first() < 190)
        assertEquals(DriverNotice.STOPS_CHANGED, told.last())
        screen.get().finish()
        screen.destroy()
    }

    private fun dialog(): Dialog {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            ShadowDialog.getLatestDialog()?.let { return it }
            Thread.sleep(20)
        }
        error("no dialog")
    }

    private companion object {
        const val KM = 222
    }
}

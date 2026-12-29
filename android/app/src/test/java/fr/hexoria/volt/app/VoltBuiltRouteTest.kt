package fr.hexoria.volt.app

import android.os.Looper
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.util.Config
import app.organicmaps.sdk.util.Distance
import fr.hexoria.volt.ev.BaseVehicleDataProvider
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.charge.BuiltRouteCheck
import fr.hexoria.volt.ev.charge.ChargeNeed
import fr.hexoria.volt.ev.garage.GarageVehicle
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowSystemClock

/**
 * The charger accepted after a charge is driven to on the road really built, which may take more than its estimate:
 * the time from that road to the question, a guidance update every second as on the phone. The engine is played by
 * [VoltGuidedStopsTest.Core]; the road is SYNTHETIC, the 4.77 % is the prudent arrival of an emulator trip.
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = "fr-rFR",
    shadows = [VoltGuidedStopsTest.Core::class, VoltBuiltRouteTest.Settings::class],
)
class VoltBuiltRouteTest {
    /** The language of the voice, read when the question is spoken. */
    @Implements(Config::class)
    object Settings {
        @JvmStatic
        @Implementation
        fun nativeGetString(name: String?, default: String?): String? = if (name.isNullOrEmpty()) null else default
    }

    private class Car : BaseVehicleDataProvider() {
        override fun start() = Unit

        override fun stop() = Unit

        fun read(soc: Double, error: Double? = null) {
            val state = BatteryState(
                soc,
                System.currentTimeMillis(),
                DataOrigin.ESTIMATED,
                source = TelemetrySource.ESTIMATE,
                trust = DataTrust.ESTIMATED,
                uncertaintyPoints = error,
            )
            publish(ConnectionState.CONNECTED, state)
        }
    }

    private val core = VoltGuidedStopsTest.Core
    private val app get() = RuntimeEnvironment.getApplication()
    private val controller = mock(RoutingController::class.java)
    private lateinit var routing: MockedStatic<RoutingController>
    private val car = Car()
    private val road = (0..KM).map { RoutePoint(lat(it), 0.0, it * 1000.0, it * 33.0) }
    private val question get() = DriverQuestions.board.current as? DriverQuestion.AddCharge

    private fun lat(km: Int) = 45.0 + km * 0.009

    private fun station(km: Int) = StationOnRoute(
        ChargingStation("$km", "S$km", lat(km), 0.0, 150.0, setOf(Connector.CCS), source = "test"),
        km.toDouble(),
        0.0,
    )

    private fun stop(km: Int, to: Double) = ChargeStop(station(km), 15.0, to, 900.0)

    private fun point(km: Int) = VoltGuidedStopsTest.Point("⚡ S$km", lat(km))

    @Before
    fun setUp() {
        core.reset()
        core.profile = road.flatMap { listOf(it.lat, it.lon, it.distM, it.timeS, 50.0) }.toDoubleArray()
        core.points += listOf(VoltGuidedStopsTest.Point("start", lat(0)), VoltGuidedStopsTest.Point("finish", lat(KM)))
        routing = mockStatic(RoutingController::class.java)
        routing.`when`<Any> { RoutingController.get() }.thenReturn(controller)
        `when`(controller.isNavigating).thenReturn(true)
        `when`(controller.isVehicleRouterType).thenReturn(true)
        VoltGarage.resetForTests()
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        VoltVehicle.use(car)
        VoltEnRouteCharge.stationsAlong = { listOf(30, 50, ACCEPTED, 150, 170).map(::station) }
        VoltEnRouteCharge.reset()
        VoltEnRouteCharge.onRouteBuilt()
        // A phone on for a while: its clock starts at zero here.
        ShadowSystemClock.advanceBy(Duration.ofHours(1))
    }

    @After
    fun tearDown() {
        verify(controller, never()).resetToPlanningStateIfNavigating()
        verify(controller, never()).checkAndBuildRoute()
        verify(controller, never()).removeStop(any(), anyInt())
        VoltEnRouteCharge.reset()
        VoltEnRouteCharge.stationsAlong = VoltRouteCharging::stationsAlong
        VoltAutoStops.clear()
        VoltVehicle.use(null)
        VoltGarage.resetForTests()
        routing.close()
        core.reset()
        core.profile = null
    }

    private fun check(soc: Double, vararg charges: ChargeStop) = BuiltRouteCheck(
        VoltVehicle.planningProfile(),
        System.currentTimeMillis().let { VoltVehicle.planningEstimator(it).goingOnAt(it) },
        PlannerPreferences(),
    ).run(RouteCorridor(road).segments, charges.toList(), soc)

    /** The level now that gives this prudent arrival at the accepted charger. */
    private fun levelFor(prudent: Double): Double {
        val full = check(100.0, stop(ACCEPTED, 80.0), stop(150, 60.0))
        val spread = check(0.0, stop(ACCEPTED, 80.0), stop(150, 60.0)).gap!!.let { it.percent - it.prudentPercent }
        return 100.0 - (full.charges.first().arrivalSocPercent - spread) + prudent
    }

    private fun info(): RoutingInfo = VoltGuidanceSignalTest.info(300.0).also {
        fun set(name: String, value: Any) =
            RoutingInfo::class.java.getField(name).apply { isAccessible = true }.set(it, value)
        set("distToTarget", Distance(KM.toDouble(), "$KM", Distance.Units.Kilometers.ordinal.toByte()))
        set("completionPercent", 0.0)
        set("totalTimeInSeconds", KM * 33)
    }

    /** « Mettre à jour » at the charger, then the route through [charges] is there. */
    private fun accepted(vararg charges: ChargeStop) {
        charges.forEach { VoltAutoStops.put(it.stationOnRoute.station.lat, 0.0, entry(it)) }
        core.points += core.points.removeLast().let { end ->
            charges.drop(1).map { c -> point(c.stationOnRoute.routeKm.toInt()) } + end
        }
        VoltGuidedStops.change(app, emptyList(), listOf(charges.first()), RouteCorridor(road)) {}
        core.answer(ok = true)
    }

    private fun entry(c: ChargeStop) = VoltAutoStops.Entry(c.stationOnRoute.station.id, c, 0)

    /** Seconds from the first guidance update on the new route to the question; null when none comes. */
    private fun secondsToTheQuestion(within: Int = 60): Int? {
        for (s in 0..within) {
            VoltEnRouteCharge.onNavigationUpdate(app, info())
            if (question != null) return s
            // The search has its own thread, here with no road to ask the router about.
            Thread.sleep(SEARCH_MS)
            shadowOf(Looper.getMainLooper()).idle()
            ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
        }
        return null
    }

    private fun kms() = core.points.drop(1).dropLast(1).map { Math.round((it.lat - 45.0) / 0.009).toInt() }

    /** The two points of a typed level were counted when the charger was proposed; the driver is not asked again. */
    @Test
    fun theDoubtCountedInTheProposalAsksNothing() {
        car.read(levelFor(6.0), error = 2.0)
        accepted(stop(ACCEPTED, 80.0), stop(150, 60.0))
        assertNull(secondsToTheQuestion())
    }

    @Test
    fun aLevelLessSureThanThatIsAskedAbout() {
        car.read(levelFor(6.0), error = 4.0)
        accepted(stop(ACCEPTED, 80.0), stop(150, 60.0))
        assertNotNull(secondsToTheQuestion())
    }

    @Test
    fun justUnderTheFloorIsAskedInAFewSeconds() {
        car.read(levelFor(4.77))
        accepted(stop(ACCEPTED, 80.0), stop(150, 60.0))
        val seconds = secondsToTheQuestion()
        assertNotNull("never asked", seconds)
        assertTrue("$seconds s", seconds!! <= A_FEW_S)
        val proposal = question!!.proposal
        assertTrue("before the accepted one", proposal.first!!.stationOnRoute.routeKm < ACCEPTED)
        assertEquals("nothing changes without a yes", listOf(ACCEPTED, 150), kms())

        DriverQuestions.board.answer(question!!.id, DriverAnswer.Yes)
        core.answer(ok = true)
        assertNull("covered now", secondsToTheQuestion())
        assertEquals("the accepted charger stays", listOf(ACCEPTED, 150), kms().drop(1))
    }

    @Test
    fun farTooLowIsAskedInAFewSeconds() {
        car.read(levelFor(-15.0))
        accepted(stop(ACCEPTED, 80.0), stop(150, 60.0))
        val seconds = secondsToTheQuestion()
        assertTrue("$seconds s", seconds != null && seconds <= A_FEW_S)
        assertNotNull(question!!.proposal.first)
    }

    /** Without any charger that helps, it is said too. */
    @Test
    fun withoutAnyChargerItIsStillSaid() {
        VoltEnRouteCharge.stationsAlong = { emptyList() }
        car.read(levelFor(4.77))
        accepted(stop(ACCEPTED, 80.0), stop(150, 60.0))
        val seconds = secondsToTheQuestion()
        assertTrue("$seconds s", seconds != null && seconds <= A_FEW_S)
        assertNull(question!!.proposal.first)
    }

    @Test
    fun aLaterStretchThatIsTooLongIsSaidBeforeTheNextCharge() {
        car.read(levelFor(30.0))
        VoltEnRouteCharge.stationsAlong = { listOf(10, 100, 190, 280).map(::station) }
        accepted(stop(10, 80.0))
        val seconds = secondsToTheQuestion()
        assertTrue("$seconds s", seconds != null && seconds <= A_FEW_S)
        assertTrue("after the next charge", question!!.proposal.first!!.stationOnRoute.routeKm > 10)
    }

    @Test
    fun aRouteThatHoldsAsksNothing() {
        car.read(levelFor(12.0))
        accepted(stop(ACCEPTED, 80.0), stop(150, 60.0))
        assertNull(secondsToTheQuestion())
        assertEquals("looked at", ChargeNeed.NONE, VoltEnRouteCharge.need)
    }

    @Test
    fun goingOnIsNotAskedAgain() {
        car.read(levelFor(4.77))
        accepted(stop(ACCEPTED, 80.0), stop(150, 60.0))
        secondsToTheQuestion()
        DriverQuestions.board.answer(question!!.id, DriverAnswer.No)
        assertNull(secondsToTheQuestion())
    }

    private fun guidedThrough(vararg stops: VoltGuidedStopsTest.Point) {
        listOf(stop(ACCEPTED, 80.0), stop(150, 60.0)).forEach {
            VoltAutoStops.put(it.stationOnRoute.station.lat, 0.0, entry(it))
        }
        core.points += core.points.removeLast().let { end -> stops.toList() + end }
        `when`(controller.isStopPointAllowed).thenReturn(true)
        car.read(levelFor(4.77))
    }

    /** A town the driver adds makes the road another one, as a charger does. */
    @Test
    fun aTownAddedIsCheckedAtOnce() {
        guidedThrough(point(ACCEPTED), point(150))
        assertTrue(VoltDriverStops.add(app, MapObject.createMapObject(MapObject.SEARCH, "Town", "", lat(60), 0.0)))
        core.answer(ok = true)
        VoltStopAdder.tick(app, 0)
        assertEquals(listOf(60, ACCEPTED, 150), kms())
        val seconds = secondsToTheQuestion()
        assertTrue("$seconds s", seconds != null && seconds <= A_FEW_S)
    }

    @Test
    fun aStopTakenOffIsCheckedOnTheNewRoute() {
        guidedThrough(VoltGuidedStopsTest.Point("Town", lat(60)), point(ACCEPTED), point(150))
        val native = VoltChargeOffer.passStop
        VoltChargeOffer.passStop = { core.points.removeAt(1).let { true } }
        try {
            assertTrue(VoltDriverStops.remove(app, VoltDriverStopsTest.mark(0, lat(60), 0.0)))
        } finally {
            VoltChargeOffer.passStop = native
        }
        VoltEnRouteCharge.onRouteBuilt()
        assertEquals(listOf(ACCEPTED, 150), kms())
        val seconds = secondsToTheQuestion()
        assertTrue("$seconds s", seconds != null && seconds <= A_FEW_S)
    }

    private companion object {
        const val KM = 300
        const val ACCEPTED = 90
        const val A_FEW_S = 2
        const val SEARCH_MS = 60L
    }
}

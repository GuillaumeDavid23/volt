package fr.hexoria.volt.app

import android.os.Looper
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
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverNotice
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.charge.ArrivalNow
import fr.hexoria.volt.ev.charge.EnRouteChargePlanner
import fr.hexoria.volt.ev.energy.TripMemory
import fr.hexoria.volt.ev.energy.TripTarget
import fr.hexoria.volt.ev.energy.WeatherField
import fr.hexoria.volt.ev.energy.WeatherPoint
import fr.hexoria.volt.ev.garage.GarageVehicle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyDouble
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The next charger breaks down while driving: another is offered, and only a yes changes the route. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    qualifiers = "fr",
    application = VoltAppStartTest.NoCoreApplication::class,
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltNextStopStatusTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val mocks = mutableListOf<MockedStatic<*>>()
    private lateinit var core: MockedStatic<Framework>
    private val told = mutableListOf<DriverNotice>()
    private val listen: (DriverNotice) -> Unit = { told += it }

    /** The place of each replacement asked to the engine: the new one, then the one it replaces. */
    private val swapped = mutableListOf<List<Double>>()
    private val corridor = RouteCorridor(
        (0..LENGTH_KM.toInt()).map { RoutePoint(lat(it.toDouble()), 5.0, it * 1000.0, it * 40.0) },
    )
    private var now = 1_000_000L

    private fun lat(km: Double) = 47.0 + km / 111.195

    private fun at(id: String, km: Double) = StationOnRoute(
        ChargingStation(id, "Borne $id", lat(km), 5.0, 150.0, setOf(Connector.CCS), source = "test"),
        km,
        0.0,
    )

    @Before
    fun setUp() {
        VoltChargeAvailability.forgetForTests()
        VoltGarage.resetForTests()
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        val routing = mock(RoutingController::class.java)
        `when`(routing.isNavigating).thenReturn(true)
        mockStatic(RoutingController::class.java).also { mocks += it }
            .`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        core = mockStatic(Framework::class.java).also { mocks += it }
        val stop =
            RouteMarkData("⚡ Borne A", "", RouteMarkType.Intermediate, 0, true, false, false, lat(BROKEN_KM), 5.0)
        core.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }.thenReturn(arrayOf(stop))
        core.`when`<Boolean> {
            Framework.nativeVoltReplaceStopWhileFollowing(
                any(),
                any(),
                anyDouble(),
                anyDouble(),
                anyDouble(),
                anyDouble(),
            )
        }.thenAnswer { call -> swapped.add((2..5).map { call.getArgument<Double>(it) }) }
        VoltAutoStops.put(
            lat(BROKEN_KM),
            5.0,
            VoltAutoStops.Entry("A", ChargeStop(at("A", BROKEN_KM), 15.0, 80.0, 1500.0), 1),
        )
        VoltNextStopStatus.stationsAlong = { listOf(at("A", BROKEN_KM), at("B", 64.0), at("C", 61.0)) }
        serveChargerStates(
            listOf("A 0 0 2 0 0 0 2 0 30 1 30", "B 2 0 0 0 2 0 0 0 30 1 30", "C 0 0 2 0 0 0 2 0 30 1 30"),
        )
        DriverQuestions.board.addNoticeListener(listen)
        VoltChargeAvailability.keepFresh(app) {}
        settle()
    }

    @After
    fun tearDown() {
        DriverQuestions.board.removeNoticeListener(listen)
        VoltStopAdder.cancel()
        VoltNextStopStatus.reset()
        VoltNextStopStatus.stationsAlong = VoltRouteCharging::stationsAlong
        VoltAutoStops.clear()
        VoltVehicle.setWeather(null)
        VoltVehicle.tripMemories.target = null
        VoltVehicle.tripMemories.last = null
        VoltVehicle.routeChanged()
        VoltChargeAvailability.forgetForTests()
        mocks.asReversed().forEach { it.close() }
        VoltGarage.resetForTests()
    }

    /** Downloads and searches run on their own threads. */
    private fun settle() {
        while (VoltChargeAvailability.busy || VoltNextStopStatus.searching) {
            Thread.sleep(2)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun trip(drivenKm: Double): VoltSpareCharge.Trip {
        val left = LENGTH_KM - drivenKm
        val rest = corridor.segmentsAhead(left)
        val percent = 60.0 - VoltVehicle.estimator.withTripRatio(VoltVehicle.inTripRatio()).routeKwh(rest) /
            VoltVehicle.planningProfile().usableCapacityKwh * 100
        return VoltSpareCharge.Trip(corridor, rest, ArrivalNow(now, left, percent, percent - 5))
    }

    private fun look(drivenKm: Double = 10.0, stationId: String? = "A", known: Boolean = true) {
        now += 3000
        VoltNextStopStatus.check(app, stationId, trip(drivenKm).takeIf { known }, now)
        settle()
    }

    private fun asked() = DriverQuestions.board.current as? DriverQuestion.ReplaceCharge

    @Test
    fun aYesReplacesItAndTheOldRouteStaysUntilThen() {
        look()
        assertTrue("nothing changes alone", swapped.isEmpty())
        look()
        val question = asked()!!
        assertEquals("the broken one near it is left out", "B", question.swap.stop.stationOnRoute.station.id)
        assertEquals("Prochaine borne signalée hors service. La remplacer ?", VoltQuestionText.title(app, question))
        assertTrue(VoltQuestionText.detail(app, question)!!, VoltQuestionText.detail(app, question)!!.contains("54"))
        assertEquals(
            listOf("Remplacer", "Garder"),
            question.choices.map { VoltQuestionText.button(app, question, it) },
        )
        look(drivenKm = 20.0)
        assertEquals("closer now", 44.0, asked()!!.swap.stop.stationOnRoute.routeKm, 0.5)

        core.`when`<Int> { Framework.nativeVoltStopStatus() }.thenReturn(BUILDING)
        DriverQuestions.board.answer(question.id, DriverAnswer.Yes)
        assertEquals(listOf(listOf(lat(64.0), 5.0, lat(BROKEN_KM), 5.0)), swapped)
        assertTrue(VoltStopAdder.busy)
        core.`when`<Int> { Framework.nativeVoltStopStatus() }.thenReturn(ADDED)
        VoltStopAdder.tick(app, now)
        assertFalse(VoltStopAdder.busy)
        assertEquals(DriverNotice.STOP_REPLACED, told.last())
        assertFalse("nothing was only told", DriverNotice.CHARGER_OUT in told)
    }

    /** Rain and a car that uses more than expected cost the way to the new charger, and are not forgotten after. */
    @Test
    fun rainAndWhatTheTripShowedCountForTheNewCharger() {
        look()
        look()
        val expected = asked()!!.swap.stop.arrivalSocPercent
        VoltNextStopStatus.reset()

        val time = System.currentTimeMillis()
        val rain = (0..LENGTH_KM.toInt() step 20).map {
            WeatherPoint(lat(it.toDouble()), 5.0, time, 15.0, 0.0, 0.0, 8.0, time)
        }
        VoltVehicle.setWeather(WeatherField(rain, time))
        val target = TripTarget("car", "there")
        VoltVehicle.tripMemories.target = { target }
        VoltVehicle.tripMemories.last = TripMemory(target, time, 1.2, 12.0, 10.0, true, listOf(10.0))
        VoltVehicle.routeChanged()
        assertEquals(1.2, VoltVehicle.inTripRatio(), 0.0)
        look()
        look()
        val question = asked()!!
        val estimator = VoltVehicle.estimator.withTripRatio(1.2)
        val used = estimator.routeKwh(EnRouteChargePlanner.until(trip(10.0).rest, 54.0)) /
            VoltVehicle.planningProfile().usableCapacityKwh * 100
        val arrival = question.swap.stop.arrivalSocPercent
        assertEquals(60.0 - used, arrival, 0.5)
        assertTrue("$arrival after $expected", arrival < expected - 5)

        DriverQuestions.board.answer(question.id, DriverAnswer.Yes)
        core.`when`<Int> { Framework.nativeVoltStopStatus() }.thenReturn(ADDED)
        VoltStopAdder.tick(app, now)
        VoltVehicle.routeChanged()
        assertEquals("still counted on the new route", 1.2, VoltVehicle.inTripRatio(), 0.0)
        assertEquals(question.swap.arrivalPercent, VoltEnRouteCharge.plannedArrivalPercent!!, 0.0)
    }

    @Test
    fun aNoKeepsTheChargerAndIsNotAskedAgain() {
        look()
        look()
        DriverQuestions.board.answer(asked()!!.id, DriverAnswer.No)
        repeat(3) { look() }
        assertNull(asked())
        assertTrue(swapped.isEmpty())
        VoltNextStopStatus.reset()
        look()
        look()
        assertTrue("another trip", asked() != null)
    }

    /** The router finds no way: the route goes on, and that charger is not offered twice. */
    @Test
    fun aChargerThatCannotBeReachedIsNotOfferedAgain() {
        look()
        look()
        core.`when`<Int> { Framework.nativeVoltStopStatus() }.thenReturn(FAILED)
        DriverQuestions.board.answer(asked()!!.id, DriverAnswer.Yes)
        VoltStopAdder.tick(app, now)
        assertEquals(DriverNotice.STOP_NOT_ADDED, told.last())
        look()
        look()
        assertNull(asked())
        assertEquals("the breakdown is still said", DriverNotice.CHARGER_OUT, told.last())
    }

    @Test
    fun withoutAnotherOneItIsToldOnce() {
        VoltNextStopStatus.stationsAlong = { listOf(at("A", BROKEN_KM)) }
        repeat(3) { look() }
        assertEquals(listOf(DriverNotice.CHARGER_OUT), told)
        assertNull(asked())
        VoltNextStopStatus.reset()
        look(known = false)
        assertEquals("the levels ahead are not known", 2, told.size)
    }

    @Test
    fun aChargerThatWorksAgainOrIsReachedAsksNothing() {
        look(stationId = "B")
        look(stationId = "B")
        assertNull("it works", asked())
        look()
        look()
        assertTrue(asked() != null)
        look(stationId = null)
        assertNull("at the charger", asked())
        look()
        assertTrue(asked() != null)
        serveChargerStates(listOf("A 2 0 0 0 2 0 0 0 1 1 1"), System.currentTimeMillis() + 1000)
        VoltChargeAvailability.keepFresh(app, System.currentTimeMillis() + 6 * 60_000) {}
        settle()
        look()
        assertNull("it works again", asked())
        assertTrue(told.isEmpty())
    }

    private companion object {
        const val LENGTH_KM = 200.0
        const val BROKEN_KM = 60.0
        const val BUILDING = 1
        const val ADDED = 2
        const val FAILED = 3
    }
}

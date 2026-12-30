package fr.hexoria.volt.app

import android.content.Context
import android.location.Location
import android.os.Looper
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.routing.ResultCodes
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.ui.VoltTripPanel
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverNotice
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.garage.VehicleCatalog
import fr.hexoria.volt.ev.routing.RouteStop
import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.TripKey
import fr.hexoria.volt.ev.trip.TripSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyDouble
import org.mockito.ArgumentMatchers.anyInt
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
import org.robolectric.shadows.ShadowToast

/** What the preparation does when its chargers cannot be used, and what it forgets from one trip to the next. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = "fr-rFR",
    // Robolectric gives a body to the native methods, which Mockito can then replace.
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltTripRepairTest {
    private val app get() = RuntimeEnvironment.getApplication() as MwmApplication
    private val routing = mock(RoutingController::class.java)
    private val mocks = mutableListOf<MockedStatic<*>>()
    private lateinit var core: MockedStatic<Framework>
    private lateinit var maps: MockedStatic<MapManager>
    private var points = listOf<RouteMarkData>()

    private fun mark(type: RouteMarkType, lat: Double, index: Int = 0) =
        RouteMarkData("", "", type, index, true, false, false, lat, 5.0)

    private fun station(id: String, lat: Double) = StationOnRoute(
        ChargingStation(id, id, lat, 5.0, 150.0, setOf(Connector.CCS), source = "test"),
        (lat - START) * 111,
        0.2,
    )

    private fun plan(vararg stops: StationOnRoute) =
        ChargePlan(true, stops.map { ChargeStop(it, 20.0, 80.0, 1200.0) }, 30.0, 7200.0, 1200.0)

    @Before
    fun setUp() {
        mockStatic(RoutingController::class.java).also { mocks += it }
            .`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        core = mockStatic(Framework::class.java).also { mocks += it }
        maps = mockStatic(MapManager::class.java).also { mocks += it }
        core.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }.thenAnswer { points.toTypedArray() }
        `when`(routing.isPlanning).thenReturn(true)
        points = listOf(mark(RouteMarkType.Start, START), mark(RouteMarkType.Finish, FINISH))
        set("appContext", app as Context)
        VoltStopReplace.forget()
        VoltDriverChoices.clear(app)
        VoltDriverChoices.forDestination(app, TripKey.place(FINISH, 5.0))
    }

    @After
    fun tearDown() {
        // Nothing the worker still computes may touch the next test.
        VoltTripPrep.prep.reset()
        set("planCorridor", null)
        set("assumeFullFor", null)
        VoltTripPrep.worker.submit {}.get()
        shadowOf(Looper.getMainLooper()).idle()
        VoltDriverChoices.clear(app)
        mocks.asReversed().forEach { it.close() }
    }

    private fun set(field: String, value: Any?) =
        VoltTripPrep::class.java.getDeclaredField(field).apply { isAccessible = true }.set(VoltTripPrep, value)

    private fun read(field: String): Any? =
        VoltTripPrep::class.java.getDeclaredField(field).apply { isAccessible = true }.get(VoltTripPrep)

    @Test
    fun aPriceTheDriverChangesPlansTheTripAgain() {
        fun key() = VoltTripInputs.keyFor(app, VoltTripInputs.asked(app)!!, BatteryInput.Ask(null, null), CORRIDOR)
        val entry = VoltCatalog.get(app).entries.first { it.id == "openev:peugeot/e_208/2024/e_208" }
        val car = VehicleCatalog.toVehicle(entry, "car")
        fun price(eur: Double, atMs: Long) {
            val home = Sourced(eur, Provenance.MANUAL, asOfMs = atMs)
            VoltGarage.update(app) { it.put(car.copy(tariffs = EnergyTariffs(homeEurPerKwh = home))).select("car") }
        }
        price(0.20, 1)
        val before = key()
        price(0.20, 2)
        assertEquals("the same price saved again", before, key())
        price(0.30, 3)
        assertNotEquals(before, key())
    }

    /** A trip whose chargers were chosen: the router now builds the route through them. */
    private fun finalizing(plan: ChargePlan): Int {
        val asked = VoltTripInputs.asked(app)!!
        val key = TripKey(
            asked.start,
            asked.finish,
            asked.userStops,
            asked.vehicleId,
            46.0,
            100,
            DataOrigin.MANUAL,
            asked.routing,
            0,
            PlannerPreferences(),
            "1",
        )
        set("planCorridor", CORRIDOR)
        set("assumeFullFor", TripKey.place(FINISH, 5.0))
        val gen = VoltTripPrep.prep.request(key)
        VoltTripPrep.prep.routeBuilt(gen, BatteryInput.Use(100.0, DataOrigin.MANUAL), false)
        assertTrue(VoltTripPrep.prep.planned(gen, plan))
        return gen
    }

    /**
     * VoltNav killed during a charge, then resumed: the route starts at the charger. Planned with the level before
     * plugging in, it went through that same charger again.
     */
    @Test
    fun aTripPreparedDuringAChargeStartsWithTheLevelItLeavesWith() {
        val finish = TripKey.place(FINISH, 5.0)
        val now = System.currentTimeMillis()
        VoltTripResume.useContextForTests(app)
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        VoltVehicle.use(VoltSetup.manual, VehicleProfile.PEUGEOT_E208_2020)
        VoltSetup.manual.restore(34.0, now - 10 * MIN)
        val start = ChargeStart(34.0, 2.0, now - 10 * MIN)
        val session = ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 50.0, start, 69.0)
        try {
            assertEquals(34.0, used(finish), 0.01)
            VoltChargeStore.start(app, session)
            VoltChargeStore.forgetCacheForTests()
            assertEquals("the target", 69.0, used(finish), 0.01)

            VoltLevelQuestions.onFix(app, at(START, 0f), now)
            `when`(app.locationHelper.savedLocation).thenReturn(at(START + 0.004, 1f))
            assertEquals("at the restaurant", 69.0, used(finish), 0.01)
            `when`(app.locationHelper.savedLocation).thenReturn(at(START + 0.1, 0f))
            assertEquals("opened far from the charger", 34.0, used(finish), 0.01)
            `when`(app.locationHelper.savedLocation).thenReturn(null)

            VoltChargeStore.end(app, null)
            VoltSetup.manual.restore(70.0, now)
            assertEquals("what the driver confirmed", 70.0, used(finish), 0.01)
        } finally {
            `when`(app.locationHelper.savedLocation).thenReturn(null)
            VoltChargeStore.end(app, null)
            VoltLevelQuestions.reset(app)
            VoltTripResume.useContextForTests(null)
            VoltGarage.resetForTests()
            VoltSetup.manual.clear()
            VoltVehicle.use(null)
        }
    }

    private fun used(finish: String) = (VoltTripPrep.batteryInput(finish) as BatteryInput.Use).socPercent

    private fun at(lat: Double, speed: Float) = Location("test").also {
        it.latitude = lat
        it.longitude = 5.0
        it.speed = speed
    }

    /** « Remplacer » then a route the router refuses: the first charger is back, the others are not left out. */
    @Test
    fun aRefusedReplacementGivesTheFirstChargerBack() {
        val chosen = plan(station("new", 47.5), station("other", 47.8))
        val gen = finalizing(chosen)
        VoltDriverChoices.choices.replaced("old", "new")
        VoltStopReplace.replacing(gen, "old", "new")

        assertTrue(VoltStopReplace.refused(gen, chosen))
        assertEquals(setOf("new"), VoltDriverChoices.choices.excluded)
        assertTrue(VoltDriverChoices.choices.pinned.isEmpty())
        assertTrue(VoltTripPrep.prep.state is PrepState.Planning)
        assertEquals(
            "Aucun trajet possible par la borne choisie\u00a0: la précédente est de retour.",
            ShadowToast.getTextOfLatestToast(),
        )
        assertFalse("told and undone once", VoltStopReplace.refused(gen, chosen))
    }

    /** The missing maps were only for one charger: it is left out instead of waiting for them for ever. */
    @Test
    fun withoutTheMapsTheirChargersAreLeftOut() {
        maps.`when`<String?> { MapManager.nativeFindCountry(anyDouble(), anyDouble()) }.thenAnswer {
            if (it.getArgument<Double>(0) > 47.7) "Missing" else "Here"
        }
        finalizing(plan(station("near", 47.5), station("far", 47.8)))
        assertTrue(VoltStopChecks.withoutMaps(setOf("Missing")))
        assertEquals(setOf("far"), VoltDriverChoices.choices.excluded)
        assertTrue(VoltTripPrep.prep.state is PrepState.Planning)
    }

    /** The road itself needs the maps: nothing to leave out, the reminder stays. */
    @Test
    fun withoutTheMapsOfTheRoadNothingIsPlanned() {
        assertFalse(VoltStopChecks.withoutMaps(setOf("Missing")))
    }

    @Test
    fun aClosedPlanningForgetsTheFullBatteryAndThePickedRoute() {
        set("assumeFullFor", TripKey.place(FINISH, 5.0))
        assertTrue(VoltTripPrep.isAssumingFull())
        // The driver's own answer: the level alone, without « simulated » behind it.
        assertEquals(VoltTripPanel.Departure(100.0), VoltTripPanel.departure(app))
        VoltTripPrep.forgetTrip()
        assertFalse(VoltTripPrep.isAssumingFull())
    }

    /** The picked alternative waits for the route without the chargers; that route failing drops it. */
    @Test
    fun anAlternativeDoesNotOutliveAFailedRoute() {
        val listener = org.mockito.ArgumentCaptor.forClass(RoutingController.RouteBuiltListener::class.java)
        set("appContext", null)
        VoltTripPrep.init(app)
        verify(routing, atLeastOnce())
            .addRouteBuiltListener(listener.capture() ?: RoutingController.RouteBuiltListener {})
        set("pendingVariant", VoltTripInputs.asked(app)!! to 1)
        // No electric car selected here: the route belongs to no preparation, which forgets the choice too.
        listener.allValues.forEach { it.onRouteBuilt() }
        assertEquals(null, read("pendingVariant"))
        listener.allValues.forEach { it.onRouteFailed(ResultCodes.ROUTE_NOT_FOUND) }
        shadowOf(Looper.getMainLooper()).idle()
        core.verify({ Framework.nativeSelectRouteVariant(anyInt()) }, org.mockito.Mockito.never())
    }

    /** The car drove on during the preparation: the route built again from it keeps the resumed trip's charge. */
    @Test
    fun aResumedChargeIsKeptByEveryRouteOfTheResume() {
        val charger = SavedStop(47.5, 5.0, "Borne", chargeId = "x")
        val saved = """{"version":4,"status":"DRIVING","destination":{"lat":48.0,"lon":5,"title":"","passed":false},
            "stops":[],"routing":"car","lastActivity":1,"charging":false}"""
        val trip = TripSnapshot.parse(saved)!!.copy(stops = listOf(charger))
        points = listOf(points[0], mark(RouteMarkType.Intermediate, 47.5), points[1])
        VoltAutoStops.restore(listOf(Triple(47.5, 5.0, "x")))
        finalizing(plan(station("x", 47.5)))
        val first = VoltTripPrep.prep.key!!
        VoltTripPrep.resumeFrom(trip)
        assertEquals(trip, VoltResumedStops.take(first))

        val further = first.copy(start = "47.20,5.000", stationsVersion = "2")
        assertEquals(trip, VoltResumedStops.take(further))
        // The driver gives another level: planned anew.
        assertEquals(null, VoltResumedStops.take(further.copy(socPercent = 60)))
        // And that new plan is the trip's from then on.
        assertEquals(null, VoltResumedStops.take(further))

        VoltTripPrep.resumeFrom(trip)
        VoltResumedStops.take(first)
        VoltAutoStops.restore(listOf(Triple(47.5, 5.0, "other")))
        assertEquals("another charger was chosen", null, VoltResumedStops.take(further))
        VoltAutoStops.clear()
        VoltTripPrep.forgetTrip()
    }

    /** A charger of an older trip that the driver put there is VoltNav's own stop in the next one. */
    @Test
    fun aDriversChargerIsForgottenOnceOffTheRoute() {
        val stop = mark(RouteMarkType.Intermediate, 47.5)
        val entry = VoltAutoStops.Entry("x", null, 1)
        VoltAutoStops.restore(emptyList())
        VoltAutoStops.addDriverCharger(47.5, 5.0)
        VoltAutoStops.put(47.5, 5.0, entry)
        points = listOf(points[0], stop, points[1])
        VoltAutoStops.dropDriverChargersOffRoute()
        assertFalse("still the driver's", VoltAutoStops.isAuto(stop))
        points = listOf(points[0], points[2])
        VoltAutoStops.dropDriverChargersOffRoute()
        assertTrue(VoltAutoStops.isAuto(stop))
        VoltAutoStops.clear()
    }

    /** Stops were added or taken off since the dialog opened: the right one is removed, by its place. */
    @Test
    fun undoRemovesTheAddedStopWhereItIsNow() {
        val added = RouteStop(47.8, 5.0, intermediate = true)
        points = listOf(
            points[0],
            mark(RouteMarkType.Intermediate, 47.3, 0),
            mark(RouteMarkType.Intermediate, 47.5, 1),
            mark(RouteMarkType.Intermediate, 47.8, 2),
            points[1],
        )
        VoltRouteChanges.undo(listOf(added))
        verify(routing).removeStop(RouteMarkType.Intermediate, 2)
    }

    /** A long computation is not a failure: the stop can still be added after it was announced as refused. */
    @Test
    fun aSlowStopIsNotAnnouncedAsRefused() {
        val told = mutableListOf<DriverNotice>()
        val listen: (DriverNotice) -> Unit = { told += it }
        DriverQuestions.board.addNoticeListener(listen)
        core.`when`<Boolean> {
            Framework.nativeVoltAddStopWhileFollowing(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                anyDouble(),
                anyDouble(),
                anyInt(),
            )
        }.thenReturn(true)
        core.`when`<Int> { Framework.nativeVoltStopStatus() }.thenReturn(1)
        var result: Pair<String?, Int>? = null
        val stop = VoltStopAdder.Stop("s", 47.5, 5.0) {
            MapObject.createMapObject(MapObject.POI, "s", "", 47.5, 5.0)
        }
        VoltStopAdder.add(app, listOf(stop)) { failed, count -> result = failed to count }
        val now = android.os.SystemClock.elapsedRealtime()
        VoltStopAdder.tick(app, now + 200_000)
        VoltStopAdder.tick(app, now + 400_000)
        assertTrue(VoltStopAdder.busy)
        assertEquals(null, result)
        assertEquals("told once that it goes on", listOf(DriverNotice.ADDING_STOP, DriverNotice.ADDING_STOP), told)
        core.`when`<Int> { Framework.nativeVoltStopStatus() }.thenReturn(2)
        VoltStopAdder.tick(app, now + 401_000)
        assertEquals(null to 1, result)
        assertEquals(DriverNotice.STOP_ADDED, told.last())
        DriverQuestions.board.removeNoticeListener(listen)
    }

    private companion object {
        const val MIN = 60_000L
        const val START = 47.0
        const val FINISH = 49.0
        val CORRIDOR = RouteCorridor(
            listOf(RoutePoint(START, 5.0, 0.0, 0.0), RoutePoint(FINISH, 5.0, 222_000.0, 7200.0)),
        )
    }
}

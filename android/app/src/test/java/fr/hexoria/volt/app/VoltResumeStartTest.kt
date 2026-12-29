package fr.hexoria.volt.app

import android.content.Context
import android.os.Looper
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingOptions
import app.organicmaps.sdk.settings.RoadType
import app.organicmaps.sdk.util.Config as AppConfig
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.IrvePack
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.StationData
import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.TripKeeper
import fr.hexoria.volt.ev.trip.TripPreparation
import fr.hexoria.volt.ev.trip.TripSnapshot
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyDouble
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** « Reprendre » on an electric trip: its charge stays on the route, and nothing starts before it is checked. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = "fr-rFR",
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltResumeStartTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val routing = mock(RoutingController::class.java)
    private val mocks = mutableListOf<MockedStatic<*>>()
    private lateinit var core: MockedStatic<Framework>
    private lateinit var route: RoutingController.RouteBuiltListener
    private var points = listOf(mark(RouteMarkType.Start, 47.0), mark(RouteMarkType.Finish, FINISH))

    /** Minutes and tolled km of the routes the router knows, the shown one, and the toll option. */
    private var known = listOf(60 to 0.0)
    private var active = 0

    /** Routes asked by the preparation, not built yet. */
    private var builds = 0
    private val nativeSave = VoltTripResume.saveRoutePointsNow
    private var avoidTolls = false

    private fun mark(type: RouteMarkType, lat: Double) = RouteMarkData("", "", type, 0, true, false, false, lat, 5.0)

    private fun set(owner: Any, field: String, value: Any?) =
        owner.javaClass.getDeclaredField(field).apply { isAccessible = true }.set(owner, value)

    /** The road goes straight north, a point every 5 km. */
    private fun profile(minutes: Int): DoubleArray {
        val from = points.first().mLat
        val steps = 12
        val metres = (FINISH - from) * 111_195
        return (0..steps).flatMap { i ->
            val done = i.toDouble() / steps
            listOf(from + (FINISH - from) * done, 5.0, metres * done, minutes * 60 * done, 100.0)
        }.toDoubleArray()
    }

    /** Neither the car and energy model another test class left, nor today's forecast at these places. */
    private fun knownCarAndWeather() {
        PreferenceManager.getDefaultSharedPreferences(app).edit { putBoolean(VoltWeather.KEY_ONLINE, false) }
        VoltWeather.awaitIdle()
        VoltVehicle.useLegacyEnergyModel()
        VoltVehicle.use(VoltSetup.manual, VehicleProfile.PEUGEOT_E208_2020)
    }

    @Before
    fun setUp() {
        mockStatic(RoutingController::class.java).also { mocks += it }
            .`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        mocks += mockStatic(AppConfig::class.java)
        mockStatic(RoutingOptions::class.java).also { mocks += it }.`when`<Set<*>> {
            RoutingOptions.getActiveRoadTypes(any())
        }.thenAnswer { if (avoidTolls) setOf(RoadType.Toll) else emptySet<Any>() }
        core = mockStatic(Framework::class.java).also { mocks += it }
        core.`when`<String> { Framework.nativeGetWritableDir() }.thenReturn(app.filesDir.path)
        core.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }.thenAnswer { points.toTypedArray() }
        core.`when`<DoubleArray> { Framework.nativeGetRouteVariants() }.thenAnswer {
            known.flatMapIndexed { i, (min, toll) ->
                listOf(if (i == active) 1.0 else 0.0, 60_000.0 + min * 100, min * 60.0, toll * 1000, toll * 1000)
            }.toDoubleArray()
        }
        core.`when`<DoubleArray> { Framework.nativeGetRouteVariantEnergyProfile(anyInt()) }
            .thenAnswer { known.getOrNull(it.getArgument(0))?.let { (min, _) -> profile(min) } }
        core.`when`<DoubleArray> { Framework.nativeGetRouteEnergyProfile() }
            .thenAnswer { profile(known[active].first) }
        core.`when`<DoubleArray> { Framework.nativeGetRouteSummary() }.thenAnswer {
            known[active].let { (min, toll) -> doubleArrayOf(60_000.0 + min * 100, min * 60.0, toll * 1000) }
        }
        core.`when`<Boolean> { Framework.nativeSelectRouteVariant(anyInt()) }.thenAnswer {
            active = it.getArgument(0)
            true
        }
        core.`when`<Any> {
            Framework.nativeAddRoutePoint(any(), any(), any(), anyBoolean(), anyDouble(), anyDouble(), anyBoolean())
        }.thenAnswer {
            points = listOf(points.first(), mark(RouteMarkType.Intermediate, it.getArgument(4)), points.last())
            true
        }
        core.`when`<Any> { Framework.nativeRemoveRoutePoint(any(), anyInt()) }
            .thenAnswer {
                points = listOf(points.first(), points.last())
                null
            }
        `when`(routing.checkAndBuildRoute()).thenAnswer { builds++ }
        `when`(routing.isPlanning).thenReturn(true)
        `when`(routing.isBuilt).thenReturn(true)
        `when`(routing.isVehicleRouterType).thenReturn(true)
        VoltGarage.resetForTests()
        set(VoltGarage, "cached", Garage(listOf(CAR), CAR.id))
        val charger = ChargingStation("x", "Borne", CHARGER, 5.0, 150.0, setOf(Connector.CCS), 4, source = "IRVE")
        VoltRouteCharging.Stations.of(IrvePack.Result(emptyList(), listOf(charger))).install()
        VoltDriverChoices.clear(app)
        VoltAutoStops.clear()
        VoltTripPrep.forgetTrip()
        VoltTripResume.useContextForTests(app)
        VoltTripResume.saveRoutePointsNow = {}
        knownCarAndWeather()
        set(VoltTripPrep, "appContext", null)
        VoltTripPrep.init(app as Context)
        val listener = ArgumentCaptor.forClass(RoutingController.RouteBuiltListener::class.java)
        verify(routing, org.mockito.Mockito.atLeastOnce())
            .addRouteBuiltListener(listener.capture() ?: RoutingController.RouteBuiltListener {})
        route = listener.allValues.first()
    }

    @After
    fun tearDown() {
        VoltResumeStart.resetForTests()
        VoltResumedStops.forget()
        VoltTripResume.useContextForTests(null)
        VoltTripResume.saveRoutePointsNow = nativeSave
        VoltVehicle.use(null)
        VoltSetup.manual.clear()
        VoltTripPrep.prep.reset()
        VoltTripPrep.forgetTrip()
        settled()
        VoltAutoStops.clear()
        VoltRouteAlternatives.forget()
        VoltDriverChoices.clear(app)
        VoltGarage.resetForTests()
        mocks.asReversed().forEach { it.close() }
    }

    private fun settled() = repeat(8) {
        if (builds > 0) {
            builds = 0
            route.onRouteBuilt()
        }
        VoltTripPrep.worker.submit {}.get()
        val own = VoltRouteAlternatives::class.java.getDeclaredField("worker").apply { isAccessible = true }
        (own.get(VoltRouteAlternatives) as java.util.concurrent.ExecutorService).submit {}.get()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private var trip = TripSnapshot.parse(
        """{"version":4,"status":"DRIVING","destination":{"lat":$FINISH,"lon":5,"title":"","passed":false},
            "stops":[],"routing":"car","lastActivity":1,"charging":false,"tripId":"t"}""",
    )!!.copy(stops = listOf(SavedStop(CHARGER, 5.0, "Borne", chargeId = "x")))

    /** Every wait on the way back of a trip whose charge is on the route: position, list of chargers, plan. */
    private fun resume() {
        val stop = trip.stops.single()
        points = listOf(points.first(), mark(RouteMarkType.Intermediate, stop.lat), points.last())
        VoltAutoStops.restore(listOf(Triple(stop.lat, 5.0, stop.chargeId!!)))
        VoltTripPrep.resumeFrom(trip)
    }

    private fun charges() = points.count { it.mPointType == RouteMarkType.Intermediate }

    /** « Reprendre » with [level] %, then the route built again from the car 2 km further. */
    private fun resumedTwice(level: Double): List<Int> {
        VoltTripPrep.prep.reset()
        VoltSetup.manual.clear()
        VoltSetup.manual.enter(level)
        points = listOf(mark(RouteMarkType.Start, 47.0), mark(RouteMarkType.Finish, FINISH))
        resume()
        route.onRouteBuilt()
        settled()
        val first = charges()
        points = listOf(mark(RouteMarkType.Start, 47.02)) + points.drop(1)
        route.onRouteBuilt()
        settled()
        return listOf(first, charges())
    }

    /** Short of the level planned, or a few points above it: the charge went, and the driver was warned on the road. */
    @Test
    fun aResumedTripKeepsItsCharge() {
        for (level in 14..36 step 2) {
            assertEquals("$level %", listOf(1, 1), resumedTwice(level.toDouble()))
        }
    }

    /** Proposed with a typed level, then VoltNav killed: a little lower on the way back, the charger is the same. */
    @Test
    fun theChargerProposedStaysAfterAKill() {
        val places = listOf("x" to CHARGER, "y" to 47.2, "z" to 47.4)
        val chargers = places.map { (id, lat) ->
            ChargingStation(id, "Borne $id", lat, 5.0, 150.0, setOf(Connector.CCS), 4, source = "IRVE")
        }
        VoltRouteCharging.Stations.of(IrvePack.Result(emptyList(), chargers)).install()
        val first = trip
        val proposed = mutableSetOf<Double>()
        for (level in 16..34) {
            VoltTripPrep.prep.reset()
            VoltTripPrep.forgetTrip()
            VoltAutoStops.clear()
            VoltSetup.manual.clear()
            VoltSetup.manual.enter(level.toDouble())
            points = listOf(mark(RouteMarkType.Start, 47.0), mark(RouteMarkType.Finish, FINISH))
            route.onRouteBuilt()
            settled()
            val at = points.singleOrNull { it.mPointType == RouteMarkType.Intermediate }?.mLat ?: continue
            proposed += at
            trip =
                first.copy(
                    stops = listOf(
                        SavedStop(
                            at,
                            5.0,
                            "Borne",
                            chargeId = places.first {
                                it.second == at
                            }.first,
                        ),
                    ),
                )
            resumedTwice(level - 0.4)
            assertEquals("$level %", at, points[1].mLat, 0.0)
        }
        assertTrue("$proposed", proposed.size > 1)
    }

    /** Another charger is easier to reach: it does not take the place of the one accepted, a point or two short. */
    @Test
    fun anAcceptedChargerIsNotReplacedForAPoint() {
        val chargers = listOf("x" to CHARGER, "y" to 47.2).map { (id, lat) ->
            ChargingStation(id, "Borne $id", lat, 5.0, 150.0, setOf(Connector.CCS), 4, source = "IRVE")
        }
        VoltRouteCharging.Stations.of(IrvePack.Result(emptyList(), chargers)).install()
        val short = (140..300).map { it / 10.0 }.filter { level ->
            resumedTwice(level)
            VoltTripPrep.prep.state is PrepState.Ready &&
                VoltTripPrep.lastCheck!!.shortfallPercent > TripPreparation.SHORTFALL_TOLERANCE_PERCENT &&
                points[1].mLat == CHARGER
        }
        assertTrue("none kept", short.isNotEmpty())
    }

    @Test
    fun aChargeNoLongerNeededAtAllIsTakenOff() = assertEquals(listOf(0, 0), resumedTwice(80.0))

    /** Every moment of the way back, a tap on « Démarrer » is refused; it passes on the final plan only. */
    @Test
    fun startIsRefusedUntilTheChargesAreChecked() {
        resumed()
        assertFalse("nothing built yet", VoltTripPrep.canStart())
        assertFalse(VoltTripResume.mayStart())
        route.onRouteBuilt()
        assertFalse("the plan is being checked", VoltTripPrep.canStart())
        assertFalse(VoltTripResume.mayStart())
        settled()
        assertTrue(VoltTripPrep.canStart())
        assertFalse(VoltResumeStart.isRestoring())
        assertEquals(1, charges())
    }

    /** The list of chargers never comes: after a minute the driver may leave, told that nothing is checked. */
    @Test
    fun aRestoreThatNeverEndsDoesNotHoldTheDriver() {
        VoltRouteCharging.data.set(StationData.Loading)
        resumed()
        route.onRouteBuilt()
        settled()
        assertFalse(VoltResumeStart.mayLeaveAnyway())
        assertFalse(VoltTripResume.mayStart())
        var told = 0
        val listener = { told++ }.let { count ->
            {
                count()
                Unit
            }
        }
        VoltTripPrep.addListener(listener)
        shadowOf(Looper.getMainLooper()).idleFor(61, TimeUnit.SECONDS)
        VoltTripPrep.removeListener(listener)
        assertTrue("the car shows its button then", told > 0)
        assertTrue(VoltResumeStart.mayLeaveAnyway())
        val car = VoltCarPreparationSource(app).state()
        assertTrue(car.canStart() && car.warning())
        assertEquals(app.getString(R.string.volt_resume_anyway_charges), car.text())
        // Still not by a plain tap: the driver says so.
        assertFalse(VoltTripResume.mayStart())
        VoltResumeStart.leaveAnyway()
        assertTrue(VoltTripResume.mayStart())
        assertEquals("the charge stays on the route", 1, charges())
        // What was still awaited no longer touches the route.
        VoltRouteCharging.data.set(StationData.Available(1, "test"))
        settled()
        assertEquals(1, charges())
    }

    /** The trip is taken up as « Reprendre » does, its Organic Maps' points already back. */
    private fun resumed() {
        VoltSetup.manual.enter(24.0)
        resume()
        val keeper = VoltTripResume::class.java.getDeclaredField("keeper").apply { isAccessible = true }
        (keeper.get(VoltTripResume) as TripKeeper).resume(trip, System.currentTimeMillis()) {}
        set(VoltTripResume, "resumed", true)
        VoltResumeStart.begin()
    }

    private companion object {
        const val FINISH = 47.6
        const val CHARGER = 47.3
        val CAR = GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)
    }
}

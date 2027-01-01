package fr.hexoria.volt.app

import android.content.Context
import android.os.Looper
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingOptions
import app.organicmaps.sdk.settings.RoadType
import app.organicmaps.sdk.util.Config as AppConfig
import fr.hexoria.volt.app.smart.VoltSmartPanel
import fr.hexoria.volt.ev.ChargerSummary
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.charge.StationData
import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.TripKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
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
import org.robolectric.annotation.Config

/** An electric trip whose first route is shown and planned at once, while the router still looks for the others. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = "fr-rFR",
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltTripVariantsTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val routing = mock(RoutingController::class.java)
    private val mocks = mutableListOf<MockedStatic<*>>()
    private lateinit var core: MockedStatic<Framework>
    private lateinit var route: RoutingController.RouteBuiltListener
    private var points = listOf(mark(RouteMarkType.Start, 47.0), mark(RouteMarkType.Finish, FINISH))

    /** Minutes and tolled km of the routes the router knows, the shown one, and the toll option. */
    private var known = listOf(80 to 60.0)
    private var active = 0
    private var avoidTolls = false

    private fun mark(type: RouteMarkType, lat: Double) = RouteMarkData("", "", type, 0, true, false, false, lat, 5.0)

    private fun set(owner: Any, field: String, value: Any?) =
        owner.javaClass.getDeclaredField(field).apply { isAccessible = true }.set(owner, value)

    private fun profile(minutes: Int) =
        doubleArrayOf(47.0, 5.0, 0.0, 0.0, 100.0, FINISH, 5.0, 60_000.0 + minutes * 100, minutes * 60.0, 100.0)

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
        `when`(routing.isPlanning).thenReturn(true)
        `when`(routing.isVehicleRouterType).thenReturn(true)
        VoltGarage.resetForTests()
        set(VoltGarage, "cached", Garage(listOf(CAR), CAR.id))
        VoltRouteCharging.data.set(AVAILABLE)
        VoltDriverChoices.clear(app)
        VoltAutoStops.clear()
        VoltTripPrep.forgetTrip()
        set(VoltTripPrep, "appContext", null)
        VoltTripPrep.init(app as Context)
        val listener = ArgumentCaptor.forClass(RoutingController.RouteBuiltListener::class.java)
        verify(routing, org.mockito.Mockito.atLeastOnce())
            .addRouteBuiltListener(listener.capture() ?: RoutingController.RouteBuiltListener {})
        route = listener.allValues.first()
        set(VoltTripPrep, "assumeFullFor", TripKey.place(FINISH, 5.0))
    }

    @After
    fun tearDown() {
        VoltTripPrep.prep.reset()
        VoltTripPrep.forgetTrip()
        settled()
        VoltAutoStops.clear()
        VoltRouteAlternatives.forget()
        VoltDriverChoices.clear(app)
        VoltGarage.resetForTests()
        mocks.asReversed().forEach { it.close() }
    }

    private fun settled() = repeat(4) {
        VoltTripPrep.worker.submit {}.get()
        val own = VoltRouteAlternatives::class.java.getDeclaredField("worker").apply { isAccessible = true }
        (own.get(VoltRouteAlternatives) as java.util.concurrent.ExecutorService).submit {}.get()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun variants() = VoltTripPrep.options.all.map { it.variant }

    /** « Prises, type de recharge et enseignes » opened from the trip being prepared: its charges follow. */
    @Test
    fun aKindOfChargeAskedForPlansTheTripAgain() {
        route.onRouteBuilt()
        settled()
        val first = VoltTripPrep.prep.state.generation
        VoltSmartPanel.onPreferences(app)
        settled()
        assertEquals("nothing changed", first, VoltTripPrep.prep.state.generation)
        val wish = ChargeChoicePrefs(powers = setOf(ChargerSummary.PowerClass.NORMAL))
        set(VoltGarage, "cached", Garage(listOf(CAR.copy(chargeChoice = wish)), CAR.id))
        VoltSmartPanel.onPreferences(app)
        settled()
        assertTrue(VoltTripPrep.prep.state.generation > first)
        assertEquals(wish.powers, VoltTripPrep.prep.key?.prefs?.choice?.powers)
    }

    @Test
    fun theFirstRouteIsReadyBeforeTheOthersWhichThenJoinIt() {
        route.onRouteBuilt()
        settled()
        assertTrue(VoltTripPrep.prep.state.toString(), VoltTripPrep.prep.state is PrepState.Ready)
        assertEquals(listOf(0), variants())
        val generation = VoltTripPrep.prep.state.generation
        known = listOf(80 to 60.0, 110 to 0.0, 118 to 0.0)
        route.onRouteVariantsReady()
        settled()
        assertEquals(listOf(0, 1, 2), variants())
        // The plan on screen stays: nothing was asked again for it.
        assertEquals(generation, VoltTripPrep.prep.state.generation)
        core.verify({ Framework.nativeSelectRouteVariant(anyInt()) }, never())
    }

    /** With a charger on the way, the other route is planned on its own roads: no build without the charger first. */
    @Test
    fun anotherRouteIsPlannedAtOnceWithChargersOnTheWay() {
        known = listOf(80 to 60.0, 110 to 0.0)
        route.onRouteBuilt()
        settled()
        VoltAutoStops.put(47.3, 5.0, VoltAutoStops.Entry("x", null, 1))
        points = listOf(points[0], mark(RouteMarkType.Intermediate, 47.3), points[1])
        VoltTripPrep.chooseAlternative(VoltTripPrep.options.all[1])
        core.verify { Framework.nativeSelectRouteVariant(1) }
        core.verify({ Framework.nativeRemoveRoutePoint(any(), anyInt()) }, never())
        assertEquals(1, VoltTripPrep.prep.key?.variant)
        assertEquals(71.0, VoltTripPrep.planCorridor!!.lengthKm, 0.1)
        assertEquals(listOf(0, 1), VoltRouteAlternatives.offered().indices.toList())
    }

    @Test
    fun theSearchGoesOnWhileVoltNavAddsItsChargers() {
        VoltRouteSearch.onRouteBuilt()
        VoltAutoStops.put(47.3, 5.0, VoltAutoStops.Entry("x", null, 1))
        points = listOf(points[0], mark(RouteMarkType.Intermediate, 47.3), points[1])
        VoltRouteSearch.onRouteBuilt()
        assertTrue(VoltRouteSearch.isSearching())
        VoltAutoStops.clear()
        VoltRouteSearch.onRouteBuilt()
        assertFalse(VoltRouteSearch.isSearching())
    }

    @Test
    fun aStopOfTheDriverLeavesASingleRoute() {
        known = listOf(80 to 60.0, 110 to 0.0)
        points = listOf(points[0], mark(RouteMarkType.Intermediate, 47.3), points[1])
        assertTrue(VoltRouteAlternatives.offered().isEmpty())
    }

    /** The chargers of the toll road are not kept on the road without tolls. */
    @Test
    fun anotherOptionStartsAgainFromTheDirectRoute() {
        route.onRouteBuilt()
        settled()
        assertFalse(VoltTripVariants.optionsChanged(CHARGERS))
        avoidTolls = true
        assertTrue(VoltTripVariants.optionsChanged(CHARGERS))
        VoltAutoStops.put(47.3, 5.0, VoltAutoStops.Entry("x", null, 1))
        points = listOf(points[0], mark(RouteMarkType.Intermediate, 47.3), points[1])
        route.onRouteBuilt()
        core.verify { Framework.nativeRemoveRoutePoint(RouteMarkType.Intermediate, 0) }
        verify(routing).checkAndBuildRoute()
    }

    private companion object {
        const val FINISH = 47.6
        val CHARGERS = listOf("47.3 5.0")
        val AVAILABLE = StationData.Available(1, "test")
        val CAR = GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)
    }
}

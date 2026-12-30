package fr.hexoria.volt.app.smart

import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingOptions
import app.organicmaps.sdk.util.Config as AppConfig
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltCarPreparationSource
import fr.hexoria.volt.app.VoltDeparture
import fr.hexoria.volt.app.VoltDriveRoutes
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltPreferredRoute
import fr.hexoria.volt.app.VoltTolls
import fr.hexoria.volt.app.VoltTripResume
import fr.hexoria.volt.app.VoltWeather
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.energy.WeatherCell
import fr.hexoria.volt.ev.energy.WeatherPoint
import fr.hexoria.volt.ev.garage.FuelSpec
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.smart.DepartureOption
import fr.hexoria.volt.ev.smart.LiveProposal
import fr.hexoria.volt.ev.smart.LiveTopic
import fr.hexoria.volt.ev.smart.TripLimits
import fr.hexoria.volt.ev.smart.TripStyle
import fr.hexoria.volt.ev.trip.TripOption
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The smart planner wired in the app, for a car without any charge to plan; the engine is simulated. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = "fr-rFR-w412dp-h915dp-xhdpi",
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltSmartPlannerTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val mocks = mutableListOf<MockedStatic<*>>()
    private val told = mutableListOf<Boolean>()
    private val departures = mutableListOf<Long>()
    private lateinit var framework: MockedStatic<Framework>

    @Before
    fun setUp() {
        val routing = mock(RoutingController::class.java)
        `when`(routing.isPlanning).thenReturn(true)
        `when`(routing.isBuilt).thenReturn(true)
        `when`(routing.isVehicleRouterType).thenReturn(true)
        mocks += mockStatic(RoutingController::class.java).also {
            it.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        }
        mocks += mockStatic(RoutingOptions::class.java)
        mocks += mockStatic(AppConfig::class.java)
        framework = mockStatic(Framework::class.java)
        mocks += framework
        to(47.0)
        framework.`when`<Array<Array<String>>> { Framework.nativeGetRouteVariantRoads() }
            .thenReturn(arrayOf(arrayOf("A 5"), arrayOf("N 6"), arrayOf("D 965")))
        VoltSmart.tellEngine = { told += it }
        VoltDeparture.tellEngine = { departures += it }
        reset()
    }

    @After
    fun tearDown() {
        reset()
        mocks.reversed().forEach { it.close() }
    }

    private fun reset() {
        VoltGarage.resetForTests()
        VoltDriveRoutes.resetForTests()
        VoltPreferredRoute.forget()
        VoltDeparture.forget()
        VoltTolls.forgetForTests()
        VoltLiveAdvice.tripId = VoltTripResume::liveTripId
        VoltLiveAdvice.reset()
    }

    private fun to(lat: Double) = framework.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }
        .thenReturn(
            arrayOf(
                RouteMarkData("", "", RouteMarkType.Start, 0, true, true, false, 48.0, 5.0),
                RouteMarkData("", "", RouteMarkType.Finish, 0, true, false, false, lat, 5.0),
            ),
        )

    /** Minutes of each route with its tolled kilometres; the first one is shown. */
    private fun routes(vararg routes: Pair<Int, Double>) {
        val flat = routes.flatMapIndexed { i, (min, tollKm) ->
            listOf(if (i == 0) 1.0 else 0.0, 120_000.0 + i * 1_000, min * 60.0, tollKm * 1000, tollKm * 1000)
        }
        framework.`when`<DoubleArray> { Framework.nativeGetRouteVariants() }.thenReturn(flat.toDoubleArray())
    }

    private class Shown(val compact: View, val panel: View)

    private fun bind(): Shown {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java)
            .also { it.get().setTheme(R.style.MwmTheme) }.setup().get()
        val root = FrameLayout(a)
        val inflater = LayoutInflater.from(a)
        val compact = inflater.inflate(R.layout.volt_trip_compact, root, false).apply { isVisible = true }
        val panel = inflater.inflate(R.layout.altitude_chart_panel, root, false)
        VoltSmartPanel.bind(compact, panel)
        return Shown(compact, panel)
    }

    @Test
    fun aTapOnACardShowsItsRoute() {
        routes(79 to 80.0, 100 to 0.0)
        VoltSmart.setStyle(app, TripStyle.FAST)
        val shown = bind()
        val advice = requireNotNull(VoltSmartTrip.advice(app))
        assertEquals(0, advice.recommended?.id?.variant)
        assertTrue(shown.compact.findViewById<View>(R.id.volt_smart_strip).isVisible)
        assertTrue(shown.panel.findViewById<View>(R.id.volt_smart_details).isVisible)
        VoltSmartTrip.choose((advice.cards + advice.others).first { it.id.variant == 1 }.route.option)
        framework.verify { Framework.nativeSelectRouteVariant(1) }
    }

    @Test
    fun theMapSaysTheLetterAndTheTimeOfEachCard() {
        val said = mutableListOf<List<String>>()
        framework.`when`<Unit> { Framework.nativeSetVoltRouteLabels(any()) }.thenAnswer {
            said += it.getArgument<Array<String>>(0).toList()
            Unit
        }
        routes(79 to 80.0, 100 to 0.0)
        VoltSmart.setStyle(app, TripStyle.FAST)
        val cards = bind().compact.findViewById<ViewGroup>(R.id.volt_smart_cards)
        val advice = requireNotNull(VoltSmartTrip.advice(app))
        advice.cards.forEachIndexed { i, card ->
            val role = cards.getChildAt(i).findViewById<TextView>(R.id.volt_smart_card_role).text
            val time = cards.getChildAt(i).findViewById<TextView>(R.id.volt_smart_card_time).text
            assertTrue("$role", role.startsWith("${'A' + i}\u00A0· "))
            assertEquals("${'A' + i}\u00A0· $time", said.last()[card.id.variant])
        }
    }

    /** The sheet is refreshed many times while a trip is prepared: the rows are not made again for nothing. */
    @Test
    fun aRefreshWithNothingNewKeepsTheRows() {
        routes(79 to 80.0, 100 to 0.0)
        VoltSmart.setStyle(app, TripStyle.FAST)
        val shown = bind()
        val rows = shown.panel.findViewById<ViewGroup>(R.id.volt_smart_sections)
        val first = rows.getChildAt(1)
        VoltSmartPanel.bind(shown.compact, shown.panel)
        assertTrue(first === rows.getChildAt(1))
    }

    @Test
    fun switchedOffThePreparationIsTheOneOfThe62() {
        routes(79 to 80.0, 100 to 0.0)
        VoltSmart.setOn(app, false)
        val shown = bind()
        assertNull(VoltSmartTrip.advice(app))
        assertFalse(shown.compact.findViewById<View>(R.id.volt_smart_strip).isVisible)
        assertFalse(shown.panel.findViewById<View>(R.id.volt_smart_details).isVisible)
        assertFalse(VoltSmartPanel.hasDriveSheet(app))
        assertEquals(listOf(false), told)
    }

    /** Without a car there is no fuel price: no total is made up. */
    @Test
    fun aMissingPriceIsSaidNotGuessed() {
        routes(79 to 80.0, 100 to 0.0)
        val shown = bind()
        val words = texts(shown.panel.findViewById(R.id.volt_smart_details))
        assertTrue(words.toString(), app.getString(R.string.volt_smart_cost_unknown) in words)
        assertTrue(words.none { it.contains("0,00") })
    }

    private fun texts(v: View): List<String> = when {
        !v.isVisible -> emptyList()
        v is TextView -> listOf(v.text.toString())
        v is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    @Test
    fun theCarShowsTheRoutesOfThePhone() {
        routes(79 to 80.0, 100 to 0.0, 104 to 0.0)
        framework.`when`<Boolean> { Framework.nativeSelectRouteVariant(org.mockito.ArgumentMatchers.anyInt()) }
            .thenReturn(true)
        val source = VoltCarPreparationSource(app)
        val advice = requireNotNull(VoltSmartTrip.advice(app))
        val list = requireNotNull(source.trip()).routes()
        if (advice.cards.size > 1) assertEquals(advice.cards.map { it.id.variant }, list.map { it.variant() })
        assertEquals(1, list.count { it.shown() })
        assertTrue(source.choose(list.first { !it.shown() }))
        assertTrue(VoltPreferredRoute.isDrivers())
    }

    @Test
    fun whatTheDriverSetIsKept() {
        val limits = TripLimits(maxExtraMin = 20, maxTollEur = 10.0, maxStops = 0, avoidSmallRoads = true)
        VoltSmart.setLimits(app, limits)
        VoltSmart.setStyle(app, TripStyle.COMFORT)
        assertEquals(limits, VoltSmart.limits(app))
        assertEquals(TripStyle.COMFORT, VoltSmart.style(app))
        VoltSmart.setLimits(app, TripLimits())
        assertEquals(TripLimits(), VoltSmart.limits(app))
    }

    @Test
    fun anArrivalAskedForSetsTheDeparture() {
        val target = System.currentTimeMillis() + 5 * HOUR_MS
        VoltArriveBy.set(target)
        VoltArriveBy.onTrip(3600.0)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(target - HOUR_MS - 10 * MIN_MS, VoltDeparture.plannedMs)
        assertEquals(target, VoltArriveBy.targetMs)
        // The same trip told again asks for nothing.
        val asked = departures.size
        VoltArriveBy.onTrip(3600.0)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(asked, departures.size)
        // A departure chosen by the driver replaces it.
        VoltDeparture.set(null)
        assertNull(VoltArriveBy.targetMs)
    }

    @Test
    fun anArrivalOutOfReachIsSaid() {
        VoltArriveBy.set(System.currentTimeMillis() + 30 * MIN_MS)
        VoltArriveBy.onTrip(3600.0)
        assertNotNull(VoltArriveBy.lateMs)
        assertNull(VoltDeparture.plannedMs)
    }

    @Test
    fun aRefusalOutlivesTheApp() {
        val p = LiveProposal(LiveTopic.CHARGE_USELESS, "station")
        var trip = "one"
        VoltLiveAdvice.tripId = { trip }
        assertTrue(VoltLiveAdvice.mayAsk(app, p, 2 * MIN_MS))
        // On screen, it stays there.
        assertTrue(VoltLiveAdvice.mayAsk(app, p, 2 * MIN_MS + 10_000))
        VoltLiveAdvice.refused(app, p, 3 * MIN_MS)
        // The app was killed: read from the disk.
        VoltLiveAdvice.reset()
        assertFalse(VoltLiveAdvice.mayAsk(app, p, 4 * MIN_MS))
        assertFalse(VoltLiveAdvice.mayAsk(app, p, 60 * MIN_MS))
        // Another trip asks again.
        trip = "two"
        assertTrue(VoltLiveAdvice.mayAsk(app, p, 61 * MIN_MS))
    }

    /** Mild and calm, then freezing with a strong wind from the fifth hour. */
    private fun forecast(cell: WeatherCell, now: Long) = (0..14).map { h ->
        val cold = h >= 5
        val temp = if (cold) -15.0 else 20.0
        WeatherPoint(cell.lat, cell.lon, now + h * HOUR_MS, temp, if (cold) 14.0 else 0.0, 0.0, 0.0, now)
    }

    private fun petrolTrip(): TripOption {
        routes(120 to 0.0)
        val points = (0..200).flatMap { listOf(48.0 + it * 0.009, 5.0, it * 1000.0, it * 36.0, 100.0) }
        framework.`when`<DoubleArray> { Framework.nativeGetRouteVariantEnergyProfile(0) }
            .thenReturn(points.toDoubleArray())
        val spec = FuelSpec(
            FuelType.SP95_E10,
            tankLiters = Sourced.manual(50.0),
            consumptionL100km = Sourced.manual(7.0),
        )
        val car = GarageVehicle(
            id = "petrol",
            name = "Petrol",
            powertrain = Powertrain.PETROL,
            fuel = spec,
            tariffs = EnergyTariffs(fuelEurPerLiter = Sourced.manual(1.8)),
        )
        VoltGarage.update(app) { it.put(car).select(car.id) }
        return VoltDriveRoutes.current(app).single()
    }

    private fun departuresOfTheTrip(): List<DepartureOption> {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            val fresh = VoltDriveRoutes.current(app).single()
            VoltSmartStudies.fuel(app, fresh)?.departures?.takeIf { it.isNotEmpty() }?.let { return it }
            Thread.sleep(20)
            shadowOf(Looper.getMainLooper()).idle()
        }
        error("no departure compared")
    }

    @Test
    fun aPetrolCarComparesItsDepartures() {
        val real = VoltWeather.download
        var asked = 0
        VoltWeather.download = { cell, now -> forecast(cell, now).also { asked++ } }
        try {
            val shown = petrolTrip()
            val told = departuresOfTheTrip()
            assertEquals(4, told.size)
            assertFalse("soon", told.first().matters)
            val late = told.last()
            assertTrue("${late.headline}", late.matters)
            assertTrue(requireNotNull(late.figures.liters) > requireNotNull(told.first().figures.liters))
            VoltWeather.awaitIdle()
            val once = asked
            assertTrue(once > 0)
            VoltSmartStudies.fuel(app, shown)
            VoltWeather.awaitIdle()
            assertEquals("the forecast is asked for once per route", once, asked)
            fun price() = (VoltDriveRoutes.current(app).first { it.active }.energyCost as Money.Known).eur
            val now = price()
            VoltDeparture.set(late.departMs)
            assertTrue("the price follows the departure chosen", price() > now)
        } finally {
            VoltWeather.download = real
            VoltWeather.onOnlineChanged(app, false)
            VoltWeather.awaitIdle()
        }
    }

    private companion object {
        const val MIN_MS = 60_000L
        const val HOUR_MS = 60 * MIN_MS
    }
}

package app.organicmaps.car.screens

import android.app.Application
import android.location.Location
import androidx.car.app.testing.TestCarContext
import androidx.test.core.app.ApplicationProvider
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.car.renderer.CardsPlace
import app.organicmaps.sdk.car.renderer.TripBadge
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.util.Distance
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltAutoStops
import fr.hexoria.volt.app.VoltCarTripPlan
import fr.hexoria.volt.app.VoltCarVehicleSource
import fr.hexoria.volt.app.VoltChargeAvailability
import fr.hexoria.volt.app.VoltChargeOffer
import fr.hexoria.volt.app.VoltEnRouteCharge
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGuidanceSignalTest
import fr.hexoria.volt.app.VoltMealStay
import fr.hexoria.volt.app.VoltNavTrip
import fr.hexoria.volt.app.VoltQuestionText
import fr.hexoria.volt.ev.BaseVehicleDataProvider
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.charge.ChargeNeed
import fr.hexoria.volt.ev.charge.FoodPlace
import fr.hexoria.volt.ev.charge.MealKind
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.refuel.LocalTime
import fr.hexoria.volt.ev.trip.Meal
import fr.hexoria.volt.ev.trip.MealPause
import fr.hexoria.volt.ev.trip.MealStop
import java.io.IOException
import java.time.Duration
import kotlin.math.roundToInt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
import org.robolectric.shadows.ShadowSystemClock

/**
 * The same battery on the phone panel, in the notification and in Android Auto: now, at the charger and at the
 * destination, on a whole trip, whatever feeds the level. Only what the app says; nothing seen in a car.
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = "fr-rFR",
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltEnergyCoherenceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val phone get() = MwmApplication.from(app).locationHelper
    private val routing = mock(RoutingController::class.java)
    private val mocks = mutableListOf<MockedStatic<*>>()
    private lateinit var core: MockedStatic<Framework>

    private class Battery : BaseVehicleDataProvider() {
        override fun start() = Unit

        override fun stop() = Unit

        fun read(soc: Double, origin: DataOrigin, untilMs: Long? = null) = publish(
            ConnectionState.CONNECTED,
            BatteryState(
                soc,
                System.currentTimeMillis(),
                origin,
                source = if (origin == DataOrigin.MEASURED) TelemetrySource.OBD2 else TelemetrySource.ESTIMATE,
                validUntilMs = untilMs,
                trust = if (origin == DataOrigin.MEASURED) DataTrust.VALIDATED_ON_VEHICLE else DataTrust.ESTIMATED,
            ),
        )
    }

    private val battery = Battery()

    @Before
    fun setUp() {
        mockStatic(RoutingController::class.java).also { mocks += it }
            .`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        core = mockStatic(Framework::class.java).also { mocks += it }
        `when`(routing.isNavigating).thenReturn(true)
        `when`(routing.isVehicleRouterType).thenReturn(true)
        core.`when`<DoubleArray> { Framework.nativeGetRouteEnergyProfile() }.thenReturn(profile())
        VoltGarage.resetForTests()
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        VoltVehicle.use(battery)
        VoltVehicle.setNavigating(true)
        VoltCarTripSource.set(VoltCarTripPlan(app))
        VoltCarVehicle.set(VoltCarVehicleSource(app))
        VoltEnRouteCharge.onRouteBuilt()
        VoltChargeAvailability.fetch = { _, _ -> throw IOException("no network in the tests") }
        val station =
            ChargingStation("a", "Borne A", lat(CHARGER_KM), 2.0, 150.0, setOf(Connector.CCS), source = "test")
        val planned = ChargeStop(StationOnRoute(station, CHARGER_KM, 0.0), 40.0, 80.0, 1200.0)
        VoltAutoStops.put(lat(CHARGER_KM), 2.0, VoltAutoStops.Entry("a", planned, 1))
    }

    @After
    fun tearDown() {
        VoltCarTripSource.set(null)
        VoltCarVehicle.set(null)
        VoltAutoStops.clear()
        VoltEnRouteCharge.reset()
        VoltChargeAvailability.forgetForTests()
        VoltChargeOffer.passStop = { Framework.nativeVoltPassStop() }
        `when`(phone.savedLocation).thenReturn(null)
        VoltVehicle.setNavigating(false)
        VoltVehicle.use(null)
        VoltGarage.resetForTests()
        mocks.asReversed().forEach { it.close() }
    }

    private fun lat(km: Double) = 48.0 + km / KM_PER_DEGREE

    /** Straight north, 110 km/h, flat: [lat, lon, distM, timeS, altM] per kilometre. */
    private fun profile() = (0..ROUTE_KM.toInt()).flatMap {
        listOf(lat(it.toDouble()), 2.0, it * 1000.0, it / KMH * 3600, 50.0)
    }.toDoubleArray()

    private fun info(drivenKm: Double): RoutingInfo = VoltGuidanceSignalTest.info(300.0).also {
        val left = ROUTE_KM - drivenKm
        fun set(name: String, value: Any) =
            RoutingInfo::class.java.getField(name).apply { isAccessible = true }.set(it, value)
        set("distToTarget", Distance(left, "$left", Distance.Units.Kilometers.ordinal.toByte()))
        set("totalTimeInSeconds", (left / KMH * 3600).toInt())
        set("completionPercent", drivenKm / ROUTE_KM * 100)
    }

    /** What each screen says: now, at the charger, at the destination; null when it says nothing. */
    private data class Said(val now: String?, val charger: String?, val end: String?)

    private fun percent(text: String?) = text?.let { FIGURE.find(it)?.value }

    private fun look(drivenKm: Double, vararg before: RouteMarkData, afterMs: Long = 3000): Triple<Said, Said, Said> {
        val passed = drivenKm >= CHARGER_KM
        val stop =
            RouteMarkData("⚡ Borne A", "", RouteMarkType.Intermediate, 0, true, false, passed, lat(CHARGER_KM), 2.0)
        core.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }.thenReturn(arrayOf(*before, stop))
        val info = info(drivenKm)
        ShadowSystemClock.advanceBy(Duration.ofMillis(afterMs))
        VoltEnRouteCharge.onNavigationUpdate(app, info)
        val panel = VoltNavTrip.panel(app, info)!!
        val phone = Said(percent(panel.socNow), percent(panel.nextCellValue), percent(panel.socDest))
        val lines = VoltNavTrip.notificationLines(app, panel)
        val notification = if (passed) {
            val both = FIGURE.findAll(lines.first()).map { it.value }.toList()
            Said(both.getOrNull(0), null, both.getOrNull(1))
        } else {
            Said(percent(lines.getOrNull(0)), percent(lines.getOrNull(1)), percent(lines.getOrNull(2)))
        }
        val badges = VoltCarTrip().show(TestCarContext.createCarContext(app), info, CardsPlace.LEFT_COLUMN).badges()
        fun badge(kind: TripBadge.Kind) = percent(badges.firstOrNull { it.kind() == kind }?.text())
        val car = Said(phone.now, badge(TripBadge.Kind.CHARGING_STOP), badge(TripBadge.Kind.ARRIVAL))
        return Triple(phone, notification, car)
    }

    /** Eating at a stop of its own: the same later arrival everywhere, and it runs out while the driver eats. */
    @Test
    fun aMealIsInTheArrivalOfEveryScreen() {
        val place = FoodPlace(MealKind.BAKERY, "Chez Paul", 60, 80, null)
        val pause = MealPause(MealStop(Meal.LUNCH, place, true), lat(MEAL_KM), 2.0, MEAL_KM, LocalTime(3, 750), 60.0)
        fun meal(passed: Boolean) =
            RouteMarkData("Chez Paul", "", RouteMarkType.Intermediate, 0, true, false, passed, lat(MEAL_KM), 2.0)
        fun seconds(km: Double, vararg before: RouteMarkData): Long {
            look(km, *before)
            val total = VoltNavTrip.summary(app, info(km))!!.times.totalSeconds
            assertEquals(total, VoltNavTrip.panel(app, info(km))!!.totalSeconds)
            assertEquals(total.toInt(), VoltCarTripSource.destinationSeconds(info(km)))
            return total
        }
        battery.read(80.0, DataOrigin.MEASURED)
        val away = seconds(5.0)
        val near = seconds(MEAL_KM)
        VoltMealStay.keep(pause)
        assertEquals("not on the route", away, seconds(5.0))
        assertEquals(away + 25 * 60, seconds(5.0, meal(passed = false)))
        assertEquals(near + 25 * 60, seconds(MEAL_KM, meal(passed = true)))
        val now = System.currentTimeMillis()
        assertEquals(5 * 60.0, VoltMealStay.ahead(now + 20 * 60_000)!!.seconds.toDouble(), 10.0)
        assertNull(VoltMealStay.ahead(now + 30 * 60_000))
        assertEquals("eaten", near, seconds(MEAL_KM, meal(passed = true)))
    }

    @Test
    fun everyScreenSaysTheSameFromAFullBatteryToAnEmptyOne() {
        for (origin in listOf(DataOrigin.ESTIMATED, DataOrigin.MEASURED)) {
            for (start in listOf(100, 90, 80, 50, 30, 20, 15, 10)) {
                for (km in 0..<ROUTE_KM.toInt() step 20) {
                    val level = start - km * 0.3
                    if (level < 1) break
                    battery.read(level, origin)
                    val (phone, notification, car) = look(km.toDouble())
                    val at = "$origin, $start % at the start, $km km"
                    assertEquals("$at: notification", phone, notification)
                    assertEquals("$at: car", phone, car)
                }
            }
        }
    }

    /** The engine gives no route for a moment: the plan's 40 % at the charger must not show meanwhile. */
    @Test
    fun aRouteThatCannotBeReadShowsNoPlannedLevel() {
        core.`when`<DoubleArray?> { Framework.nativeGetRouteEnergyProfile() }.thenReturn(null)
        VoltEnRouteCharge.onRouteBuilt()
        battery.read(50.0, DataOrigin.ESTIMATED)
        val unknown = Said("50", null, null)
        assertEquals(Triple(unknown, unknown, unknown), look(0.0))
        core.`when`<DoubleArray> { Framework.nativeGetRouteEnergyProfile() }.thenReturn(profile())
        assertTrue(look(1.0).first.charger != null)
    }

    /** Typed too low, then corrected: the charge planned is offered to go, never taken off alone. */
    @Test
    fun aChargeNoLongerNeededIsOfferedToGo() {
        fun asked() = DriverQuestions.board.current as? DriverQuestion.DropCharge
        var passed = 0
        VoltChargeOffer.passStop = { ++passed > 0 }
        val km = 130.0
        battery.read(45.0, DataOrigin.ESTIMATED)
        repeat(20) { look(km) }
        assertNull("still needed", asked())
        battery.read(95.0, DataOrigin.ESTIMATED)
        repeat(20) { look(km) }
        val question = asked()!!
        val title = VoltQuestionText.title(app, question)
        val without = VoltVehicle.arrivalRange(ROUTE_KM - km, (ROUTE_KM - km) / KMH * 3600)!!.centralSocPercent
        assertEquals("${without.roundToInt()}", percent(title))
        assertEquals(0, passed)

        DriverQuestions.board.answer(question.id, DriverAnswer.No)
        repeat(20) { look(km) }
        assertNull("asked once", asked())

        VoltEnRouteCharge.reset()
        repeat(20) { look(km) }
        DriverQuestions.board.answer(question.id, DriverAnswer.Yes)
        assertEquals(1, passed)
        assertNull(asked())
    }

    @Test
    fun aLevelLostIsAFigureNowhere() {
        battery.read(40.0, DataOrigin.ESTIMATED)
        assertTrue(look(20.0).first.charger != null)
        battery.read(40.0, DataOrigin.ESTIMATED, untilMs = System.currentTimeMillis() - 1)
        val nothing = Said(null, null, null)
        assertEquals(Triple(nothing, nothing, nothing), look(20.0))
        assertEquals(Triple(nothing, nothing, nothing), look(160.0))
    }

    /** The phone asked for a charge; the car showed 0 % at the charger and nothing for the destination. */
    @Test
    fun aChargerOutOfReachAsksForAChargeInTheCarToo() {
        battery.read(20.0, DataOrigin.ESTIMATED)
        look(0.0)
        assertTrue("Recharge" in badges())
        battery.read(90.0, DataOrigin.ESTIMATED)
        look(0.0)
        assertTrue("Recharge" !in badges())
    }

    /**
     * Seen on the simulated car: the road leaves for the charger and comes back by the same way, its distance could
     * not be told, and VoltNav counted no stop at all: a second charge asked, and the plan's figures ahead.
     */
    @Test
    fun aChargerThatCannotBePlacedIsStillAStop() {
        core.`when`<DoubleArray> { Framework.nativeGetRouteEnergyProfile() }.thenReturn(passingThreeTimes())
        VoltEnRouteCharge.onRouteBuilt()
        battery.read(95.0, DataOrigin.ESTIMATED)
        repeat(20) { look(0.0) }
        val (phone, notification, car) = look(0.0)
        assertEquals(Said("95", null, null), phone)
        assertEquals(phone, notification)
        assertEquals(phone, car)
        assertEquals("no second charge looked for", ChargeNeed.NONE, VoltEnRouteCharge.need)
        assertEquals("Niveau inconnu", VoltNavTrip.panel(app, info(0.0))!!.trioDestLabel)

        battery.read(15.0, DataOrigin.ESTIMATED)
        repeat(20) { look(0.0) }
        assertEquals("not reached even at the nearest", ChargeNeed.BREAKDOWN, VoltEnRouteCharge.need)

        core.`when`<DoubleArray> { Framework.nativeGetRouteEnergyProfile() }.thenReturn(profile())
        VoltEnRouteCharge.onRouteBuilt()
        battery.read(90.0, DataOrigin.ESTIMATED)
        assertTrue("known again on the next route", look(0.0).first.let { it.charger != null && it.end != null })
    }

    /**
     * Emulator, 28/12: a planned charger passed at 114 km/h without charging. For 25 s, 13 % at the next one and 15 %
     * at the destination, as planned, instead of a charge needed; the same just after stopping there.
     */
    @Test
    fun aChargerPassedWithoutChargingNeverBringsThePlanBack() {
        val here = Location("test").apply {
            latitude = lat(10.0)
            longitude = 2.0
        }
        `when`(phone.savedLocation).thenReturn(here)
        fun first(passed: Boolean) =
            RouteMarkData("⚡ Borne", "", RouteMarkType.Intermediate, 0, true, false, passed, lat(10.0), 2.0)
        val passed = first(passed = true)
        val station = ChargingStation("b", "Borne B", lat(10.0), 2.0, 150.0, setOf(Connector.CCS), source = "test")
        val charge = ChargeStop(StationOnRoute(station, 10.0, 0.0), 17.0, 80.0, 1200.0)
        VoltAutoStops.put(lat(10.0), 2.0, VoltAutoStops.Entry("b", charge, 1))
        battery.read(18.0, DataOrigin.ESTIMATED)

        here.speed = 114 / 3.6f
        look(9.9, first(passed = false))
        val (screen, notification, _) = look(10.0, passed, afterMs = 100)
        val known = "level ${VoltVehicle.freshBattery()}, next ${VoltEnRouteCharge.nextStopArrival}, " +
            "unknown ${VoltEnRouteCharge.aheadUnknown}"
        assertEquals(known, Said("18", "0", null), screen)
        assertEquals(screen, notification)
        assertEquals("Recharge nécessaire avant l'arrivée", VoltNavTrip.panel(app, info(10.0))!!.trioDestLabel)
        assertTrue("Recharge" in badges(10.0))

        here.speed = 0f
        val standing = look(10.1, passed)
        val nothingAhead = Said("18", null, null)
        assertEquals(Triple(nothingAhead, nothingAhead, nothingAhead), standing)
        assertEquals("Niveau inconnu", VoltNavTrip.panel(app, info(10.1))!!.trioDestLabel)
    }

    /** A tunnel hides the first charger: seen again beyond it, it was gone by, not used. */
    @Test
    fun aChargerGoneByWithoutAPositionIsNoCharge() {
        fun first(passed: Boolean) =
            RouteMarkData("⚡ Borne", "", RouteMarkType.Intermediate, 0, true, false, passed, lat(10.0), 2.0)
        val station = ChargingStation("b", "Borne B", lat(10.0), 2.0, 150.0, setOf(Connector.CCS), source = "test")
        val charge = ChargeStop(StationOnRoute(station, 10.0, 0.0), 17.0, 80.0, 1200.0)
        VoltAutoStops.put(lat(10.0), 2.0, VoltAutoStops.Entry("b", charge, 1))
        battery.read(18.0, DataOrigin.ESTIMATED)
        look(8.0, first(passed = false))

        battery.read(16.0, DataOrigin.ESTIMATED)
        val (screen, notification, _) = look(13.0, first(passed = true), afterMs = 160_000)
        assertEquals("16", screen.now)
        assertEquals(screen, notification)
        assertEquals("not the plan's level after the charge", "0", screen.charger)
        assertEquals("Recharge nécessaire avant l'arrivée", VoltNavTrip.panel(app, info(13.0))!!.trioDestLabel)
    }

    /** Up to km 160, down to km 140, up again: three passes at the charger, 10 km apart. */
    private fun passingThreeTimes() = (0..ROUTE_KM.toInt()).flatMap {
        val north = if (it <= 160) it else maxOf(320 - it, 140) + maxOf(it - 180, 0)
        listOf(lat(north.toDouble()), 2.0, it * 1000.0, it / KMH * 3600, 50.0)
    }.toDoubleArray()

    private fun badges(drivenKm: Double = 0.0) = VoltCarTrip()
        .show(TestCarContext.createCarContext(app), info(drivenKm), CardsPlace.LEFT_COLUMN).badges().map { it.text() }

    private companion object {
        /** The space before % does not break. */
        val FIGURE = Regex("-?\\d+(?=[\\s\u00A0\u202F]?%)")
        const val ROUTE_KM = 240.0
        const val CHARGER_KM = 150.0
        const val MEAL_KM = 60.0
        const val KMH = 110.0
        const val KM_PER_DEGREE = 111.195
    }
}

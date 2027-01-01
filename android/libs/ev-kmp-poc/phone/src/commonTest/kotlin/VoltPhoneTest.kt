package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.energy.RefuelNeed
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.ui.LevelState
import java.io.File
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoltPhoneTest {
    private var now = 1_780_000_000_000L
    private val folder = File("/tmp/volt-phone-${Random.nextLong().toULong()}").apply { mkdirs() }.path
    private val catalog = PhoneCatalog("""{"version":1,"entries":[],"sources":[]}""")

    private fun phone() = VoltPhone(folder) { now }

    @AfterTest
    fun leaveNothingBehind() {
        VoltVehicle.use(null)
        VoltVehicle.useLegacyEnergyModel()
        VoltVehicle.routeLengthKm = null
        VoltVehicle.setNavigating(false)
    }

    /** Due north from the Somme, 90 km/h, flat: one point per kilometre. */
    private fun route(km: Int) = DoubleArray((km + 1) * 5) { i ->
        val at = (i / 5).toDouble()
        when (i % 5) {
            0 -> 45.0 + at / 111.2
            1 -> 2.0
            2 -> at * 1000
            3 -> at * 40
            else -> 50.0
        }
    }

    private fun VoltPhone.addE208() = add(catalog.search("e-208").first(), "e208")

    private fun VoltPhone.addDiesel() = addTyped(
        "diesel",
        "308",
        Powertrain.DIESEL,
        FuelType.SP95,
        PhoneFigures().apply {
            set(PhoneField.LITERS_PER_100KM, 5.0)
            set(PhoneField.TANK_LITERS, 50.0)
        },
    )

    @Test
    fun anEmptyGarageShowsNothing() {
        val phone = phone()
        phone.routeBuilt(route(50))
        assertNull(phone.activeVehicle)
        assertNull(phone.trip())
        assertNull(phone.arrival(50.0, 2000.0, 0.0))
    }

    @Test
    fun theFirstCarIsActiveAndEverythingSurvivesARestart() {
        var changes = 0
        phone().apply {
            onChange = { changes++ }
            addE208()
            assertEquals(LevelState.UNKNOWN, level().state)
            enterLevel(80)
        }
        assertEquals(2, changes)
        now += 60_000
        val again = phone()
        assertEquals("e208", again.activeVehicle?.id)
        assertEquals(80, again.level().percent)
        assertEquals(LevelState.MANUAL, again.level().state)
        assertEquals(now - 60_000, again.level().sourceTimeMs)
        assertTrue(assertNotNull(again.level().rangeKm) in 150..400)
    }

    @Test
    fun anOldLevelIsNeverUsed() {
        val phone = phone()
        phone.addE208()
        phone.enterLevel(80)
        phone.routeBuilt(route(50))
        now += 12 * 3_600_000L
        val level = phone.level()
        assertEquals(80, level.percent)
        assertEquals(LevelState.OLD_TO_CONFIRM, level.state)
        assertNull(level.rangeKm)
        assertNull(phone.trip()?.departurePercent)
        assertNull(phone.trip()?.arrival)
        assertNotNull(phone.trip()?.kwh)
    }

    @Test
    fun aRouteTellsWhatIsLeftOnArrival() {
        val phone = phone()
        phone.addE208()
        phone.enterLevel(80)
        phone.routeBuilt(route(50))
        val near = assertNotNull(phone.trip())
        assertEquals(80, near.departurePercent)
        assertEquals(PhoneArrivalKind.OK, near.arrival?.kind)
        assertTrue(assertNotNull(near.arrival).percent in 50..70, "${near.arrival?.percent}")
        phone.routeBuilt(route(500))
        assertEquals(PhoneArrivalKind.INSUFFICIENT, phone.trip()?.arrival?.kind)
        phone.routeBuilt(null)
        assertNull(phone.trip())
    }

    @Test
    fun guidanceFollowsTheRouteAhead() {
        val phone = phone()
        phone.addE208()
        phone.enterLevel(80)
        phone.routeBuilt(route(50))
        val planned = assertNotNull(phone.trip()?.arrival).percent
        phone.setNavigating(true)
        val shown = assertNotNull(phone.arrival(50.0, 2000.0, 0.0))
        assertTrue(shown.percent in planned - 2..planned + 2, "$planned then ${shown.percent}")
        // 20 km at 90 km/h, one position a second.
        repeat(800) {
            now += 1000
            phone.moved(45.0 + it * 25 / 111_200.0, 2.0, 25.0, 5.0, it * 1000L)
        }
        val left = phone.level()
        assertEquals(LevelState.ESTIMATED, left.state)
        assertTrue(assertNotNull(left.percent) in 68..77, "${left.percent}")
        assertEquals(now - 800_000, left.sourceTimeMs)
        val again = phone()
        assertEquals(LevelState.ESTIMATED, again.level().state)
        assertTrue(assertNotNull(again.level().percent) in 68..77)
    }

    @Test
    fun eachCarKeepsItsOwnLevel() {
        val phone = phone()
        phone.addE208()
        phone.enterLevel(80)
        phone.addTyped("mine", "Zoe", Powertrain.ELECTRIC, FuelType.SP95, PhoneFigures().apply { set(PhoneField.USABLE_KWH, 41.0) })
        phone.select("mine")
        assertNull(phone.level().percent)
        assertEquals("mine", phone.vehicles.first().id)
        phone.select("e208")
        assertEquals(80, phone.level().percent)
        phone.remove("e208")
        assertEquals("mine", phone.activeVehicle?.id)
        assertNull(phone.level().percent)
    }

    @Test
    fun aDieselHasATankAndNoBattery() {
        val phone = phone()
        phone.addE208()
        phone.enterLevel(80)
        phone.addDiesel()
        phone.select("diesel")
        phone.routeBuilt(route(100))
        assertNull(phone.level().percent)
        assertTrue(assertNotNull(phone.trip()).asksFuelLevel)
        phone.enterFuel("diesel", 30.0)
        val level = phone.level()
        assertEquals(30.0, level.fuelLiters?.value)
        assertEquals(60, level.fuelPercent)
        assertTrue(assertNotNull(level.fuelRangeKm) in 400..800)
        val trip = assertNotNull(phone.trip())
        assertNull(trip.arrival)
        assertNull(trip.kwh)
        assertTrue(assertNotNull(trip.liters) in 3.0..8.0)
        assertEquals(RefuelNeed.NOT_NEEDED, trip.refuel)
        assertNull(phone.arrival(100.0, 4000.0, 0.0))
        phone.routeBuilt(route(900))
        assertEquals(RefuelNeed.NEEDED, phone.trip()?.refuel)
    }

    @Test
    fun drivingBurnsTheTankAndAFullOneFillsIt() {
        val phone = phone()
        phone.addDiesel()
        phone.enterFuel("diesel", 30.0)
        repeat(800) {
            now += 1000
            phone.moved(45.0, 2.0, 25.0, 5.0, it * 1000L)
        }
        val left = assertNotNull(phone().level().fuelLiters)
        assertEquals(Provenance.ESTIMATED, left.origin)
        assertTrue(left.value in 28.0..29.6, "${left.value}")
        assertTrue(phone.filled("diesel", 0.0, true, 0.0))
        assertEquals(50.0, phone.level().fuelLiters?.value)
        assertFalse(phone.filled("diesel", 0.0, false, 0.0))
    }

    @Test
    fun aPlugInHybridUsesItsBatteryFirst() {
        val phone = phone()
        phone.addTyped(
            "phev",
            "3008",
            Powertrain.PLUG_IN_HYBRID,
            FuelType.SP95_E10,
            PhoneFigures().apply {
                set(PhoneField.USABLE_KWH, 11.0)
                set(PhoneField.LITERS_PER_100KM, 6.5)
            },
        )
        phone.enterLevel(90)
        phone.routeBuilt(route(150))
        val trip = assertNotNull(phone.trip())
        assertTrue(assertNotNull(trip.kwh) in 4.0..9.0, "${trip.kwh}")
        assertTrue(assertNotNull(trip.liters) > 4)
        assertTrue(assertNotNull(phone.level().rangeKm) in 20..70)
        assertNull(phone.arrival(150.0, 6000.0, 0.0))
    }

    @Test
    fun theDriverCorrectsTheFigures() {
        val phone = phone()
        phone.addE208()
        val before = assertNotNull(phone.activeVehicle)
        phone.edit("e208", " ", null, null, null, PhoneFigures().apply { set(PhoneField.USABLE_KWH, 44.0) })
        val after = assertNotNull(phone.activeVehicle)
        assertEquals(before.name, after.name)
        assertEquals(44.0, after.figure(PhoneField.USABLE_KWH)?.value)
        assertEquals(Provenance.MANUAL, after.figure(PhoneField.USABLE_KWH)?.origin)
        assertEquals(before.figure(PhoneField.KWH_PER_100KM)?.origin, after.figure(PhoneField.KWH_PER_100KM)?.origin)
        val wrong = PhoneFigures().apply {
            set(PhoneField.USABLE_KWH, 400.0)
            set(PhoneField.DC_KW, 100.0)
        }
        assertEquals(listOf(PhoneField.USABLE_KWH), wrong.mistyped())
    }

    @Test
    fun forecastsAreAskedOnceForTheRouteAndForgottenWhenTurnedOff() {
        val phone = phone()
        phone.addE208()
        assertEquals(emptyList(), phone.forecastsToAsk())
        phone.routeBuilt(route(120))
        val asked = phone.forecastsToAsk()
        assertTrue(asked.size in 3..4)
        assertTrue(asked.all { it.startsWith("https://api.met.no/") })
        val time = kotlin.time.Instant.fromEpochMilliseconds(now).toString()
        val step = """{"time":"$time","data":{"instant":{"details":{"air_temperature":-5.0,"wind_speed":8.0,""" +
            """"wind_from_direction":0.0}},"next_1_hours":{"details":{"precipitation_amount":2.0}}}}"""
        val mild = assertNotNull(phone.trip()?.kwh)
        asked.forEach { url ->
            val (lat, lon) = Regex("lat=(.*)&lon=(.*)").find(url)!!.destructured
            phone.forecastReceived(
                url,
                """{"geometry":{"coordinates":[$lon,$lat,0]},"properties":{"timeseries":[$step]}}""",
            )
        }
        assertEquals(emptyList(), phone.forecastsToAsk())
        assertTrue(assertNotNull(phone.trip()?.kwh) > mild * 1.1)
        phone.setWeatherOnline(false)
        assertEquals(emptyList(), phone.forecastsToAsk())
        assertEquals(mild, assertNotNull(phone.trip()?.kwh), 0.01)
    }
}

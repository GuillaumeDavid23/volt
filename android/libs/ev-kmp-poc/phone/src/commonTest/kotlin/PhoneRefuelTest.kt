package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.places.ShortcutKind
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The road of [PhoneChargingTest], with fuel stations beside it. No real place. */
class PhoneRefuelTest {
    private var now = 1_780_000_000_000L
    private val nowS = now / 1000
    private val folder = File("/tmp/volt-refuel-${Random.nextLong().toULong()}").apply { mkdirs() }.path
    private val tasks = ArrayDeque<() -> Unit>()
    private val added = ArrayList<PhonePoint>()
    private var builds = 0
    private val phone = VoltPhone(folder) { now }

    private val map = object : PhoneMap {
        override fun points() = listOf(PhonePoint(45.0, 2.0, "", PhonePointKind.START, 0, false)) + added +
            PhonePoint(45.0 + KM / PER_DEGREE, 2.0, "", PhonePointKind.FINISH, 0, false)

        override fun roadChoice() = ""

        override fun removeStop(index: Int) = Unit

        override fun addStop(stop: PhoneStop) = error("No battery here")

        override fun addFuelStop(stop: PhoneRefuelStop) {
            added += PhonePoint(
                stop.latitude, stop.longitude, PhoneRefuel.MARK + stop.name, PhonePointKind.STOP, added.size, false,
            )
        }

        override fun build() {
            builds++
        }

        override fun variants(): DoubleArray? = null

        override fun builtRoute(): DoubleArray? = null

        override fun variantRoads() = emptyList<List<String>>()

        override fun variantProfile(index: Int): DoubleArray? = null

        override fun selectVariant(index: Int) = false

        override fun access(asked: DoubleArray, budgetS: Double, waitS: Double): DoubleArray? = null

        override fun minuteOfWeek() = 10 * 60

        override fun background(work: () -> Unit) {
            tasks += work
        }

        override fun main(work: () -> Unit) {
            tasks += work
        }
    }
    private val refuel = phone.refuelOn(map)

    private fun settle() {
        while (tasks.isNotEmpty()) tasks.removeFirst()()
    }

    /** One every 50 km, all at the same price but the one at 250 km, and an old price at 200 km. */
    private fun install() {
        val lines = (50..550 step 50).map { km ->
            val price = if (km == 250) 1.500 else 1.900
            val at = if (km == 200) nowS - 20 * 86_400 else nowS - 3600
            "fr:$km\t${45.0 + km / PER_DEGREE}\t2.001\t10\t\tB7:$price:$at\t\t24/7\t\t10000\tVille $km\tMarque"
        }
        val text = "# kind=fuel-prices\tschema=2\tcountry=FR\tcurrency=EUR\tversion=1\tfetched=$nowS\t" +
            "latest_price=$nowS\tstations=${lines.size}\tlicense=etalab-2.0\n# attribution=Prix des carburants\n" +
            lines.joinToString("\n") + "\n"
        val file = File(folder, "download.gz")
        GZIPOutputStream(file.outputStream()).use { it.write(text.encodeToByteArray()) }
        val sha = MessageDigest.getInstance("SHA-256").digest(file.inputStream().use { it.readBytes() })
            .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        assertFailsWith<Exception> { refuel.install(file.path, "00", false) }
        refuel.install(file.path, sha, false)
        refuel.load()
        settle()
    }

    private fun diesel(liters: Double = 20.0) {
        val figures = PhoneFigures()
        figures.set(PhoneField.LITERS_PER_100KM, 5.0)
        figures.set(PhoneField.TANK_LITERS, 50.0)
        phone.addTyped("d", "308", Powertrain.DIESEL, FuelType.DIESEL, figures)
        phone.enterFuel("d", liters)
        val points = (0..KM).flatMap { listOf(45.0 + it / PER_DEGREE, 2.0, it * 1000.0, it * 40.0, 50.0) }
        phone.routeBuilt(points.toDoubleArray())
        refuel.refresh()
        settle()
    }

    @AfterTest
    fun leaveNothingBehind() {
        VoltVehicle.use(null)
        VoltVehicle.routeLengthKm = null
        VoltVehicle.setNavigating(false)
    }

    @Test
    fun aLongTripIsAdvisedTheCheapStationWithinReachAndAddsItOnlyWhenAsked() {
        assertFalse(refuel.needsPrices)
        diesel()
        assertTrue(refuel.needsPrices)
        assertNull(refuel.plan, "Nothing can be said without the prices")
        install()
        val plan = assertNotNull(refuel.plan)
        assertEquals(true, plan.reachesEnd)
        val stop = plan.stops.single()
        assertEquals(250, stop.km)
        assertEquals(1.5, stop.eurPerLiter)
        assertEquals(0, stop.priceDays)
        assertTrue(assertNotNull(stop.savingEur) > 5)
        assertEquals(PhoneHoursKind.ALWAYS, stop.hours.kind)
        assertTrue(added.isEmpty() && builds == 0)

        refuel.add()
        assertEquals(1, builds)
        assertTrue(added.single().title.startsWith(PhoneRefuel.MARK))
        refuel.refresh()
        assertNull(refuel.plan, "Once on the route, no more advice")
    }

    @Test
    fun anotherStationIsPickedForThisRouteOnlyAndItsOldPriceIsDated() {
        diesel()
        install()
        val first = assertNotNull(refuel.plan).stops.first()
        val other = assertNotNull(refuel.plan).others(0, PhoneRefuelRank.FASTEST).first { it.km == 200 }
        assertEquals(20, other.priceDays)
        refuel.pick(other.id, first.id)
        assertNull(refuel.plan)
        settle()
        assertEquals(other.id, assertNotNull(refuel.plan).stops.first().id)
        diesel()
        assertEquals(first.id, assertNotNull(refuel.plan).stops.first().id)
    }

    @Test
    fun aFullTankOrAnElectricCarNeedsNoStation() {
        install()
        diesel(50.0)
        assertNull(refuel.plan)
        phone.enterFuel("d", 10.0)
        refuel.refresh()
        settle()
        assertNotNull(refuel.plan)
        phone.setNavigating(true)
        refuel.refresh()
        assertNull(refuel.plan)
        phone.setNavigating(false)
    }

    @Test
    fun theNearestStationsSayTheirPriceAndItsAge() {
        diesel()
        val nearest = phone.nearestOn(map, phone.chargingOn(map), refuel)
        assertEquals(listOf(PhoneNearestKind.FUEL), nearest.kinds)
        val here = PhoneFix(45.0 + 195 / PER_DEGREE, 2.0, 5.0, 0, -1.0, 0.0)
        var found: List<PhoneNear>? = emptyList()
        nearest.look(PhoneNearestKind.FUEL, here) { found = it }
        settle()
        assertNull(found, "Without the prices, the stations of the map are searched")
        install()
        nearest.look(PhoneNearestKind.FUEL, here) { found = it }
        settle()
        val station = assertNotNull(found).single()
        assertFalse(station.isBehind, "Nothing is behind a car that does not move")
        assertTrue(station.distanceKm in 4.9..5.1)
        val pump = assertNotNull(station.pump)
        assertEquals(FuelType.DIESEL, pump.fuel)
        assertEquals(1.9, pump.eurPerLiter)
        assertEquals(20, pump.priceDays)
        assertFalse(pump.isShut)
        assertEquals(PhoneHoursKind.ALWAYS, pump.hours.kind)
    }

    @Test
    fun homeAndWorkAreKeptOnThePhone() {
        val places = PhonePlaces(folder)
        assertNull(places.get(ShortcutKind.HOME))
        assertTrue(places.set(ShortcutKind.HOME, "1 rue; du Test", 45.5, 2.25))
        assertFalse(places.set(ShortcutKind.HOME, "Nulle part", 95.0, 2.25))
        assertFalse(places.set(ShortcutKind.WORK, " ", 45.5, 2.25))
        val home = assertNotNull(PhonePlaces(folder).get(ShortcutKind.HOME))
        assertEquals("1 rue; du Test", home.name)
        assertEquals(45.5, home.latitude)
        assertEquals(2.25, home.longitude)
        assertNull(places.get(ShortcutKind.WORK))
        places.clear(ShortcutKind.HOME)
        assertNull(places.get(ShortcutKind.HOME))
    }

    // A refuel proposed while driving

    private val asked = ArrayList<Pair<PhoneRefuelStop, Int>>()
    private var adding = PhoneAdding.NONE
    private val said = ArrayList<String>()
    private val notices = ArrayList<PhoneAddNotice>()
    private lateinit var charges: PhoneEnRoute
    private lateinit var fuel: PhoneEnRouteFuel

    /** The guidance begins with [liters], at 5 l/100 km: about 20 km each. */
    private fun leaveWith(liters: Double) {
        diesel(liters)
        val adder = object : PhoneStopAdder {
            override fun addWhileDriving(stop: PhoneStop, place: Int) = error("No battery here")

            override fun addFuelWhileDriving(stop: PhoneRefuelStop, place: Int): Boolean {
                asked += stop to place
                adding = PhoneAdding.BUILDING
                return true
            }

            override fun adding() = adding
        }
        val voice = object : PhoneSpeaker {
            override fun isOn() = true

            override fun isSpeaking() = false

            override fun metersToTurn() = 5_000.0

            override fun speak(text: String) {
                said += text
            }
        }
        phone.setNavigating(true)
        charges = phone.enRouteOn(map, phone.chargingOn(map), adder, voice)
        charges.onNotice = { notices += it }
        fuel = phone.enRouteFuelOn(map, refuel, charges, adder, voice)
        fuel.words = { if (it.stop == null) "none" else "in ${it.stop.km}" }
    }

    /** At 90 km/h, a position every five seconds; the tank does not move by itself here. */
    private fun drive(minutes: Int, from: Double): Double {
        var at = from
        repeat(minutes * 12) {
            now += 5_000
            at += 0.125
            charges.follow(KM - at, (KM - at) * 40, at / KM * 100, 25.0)
            fuel.follow(KM - at, (KM - at) * 40, at / KM * 100, 25.0)
            settle()
        }
        return at
    }

    @Test
    fun aRefuelIsProposedNearTheReserveAndAddedWhileDriving() {
        install()
        leaveWith(20.0)
        val at = drive(3, from = 0.0)
        assertNull(fuel.proposal, "The tank still leads far")
        phone.enterFuel("d", 3.5)
        val then = drive(3, at)
        val shown = assertNotNull(fuel.proposal)
        val stop = assertNotNull(shown.stop)
        assertTrue(stop.km + then in 48.0..52.0, "The first station ahead: ${stop.km} after $then")
        assertTrue(shown.rangeKm in 40..100 && shown.rangeKm % 10 == 0)
        assertFalse(shown.hasNoList)
        assertEquals(1, said.size, "$said")

        fuel.add(shown)
        assertNull(fuel.proposal)
        assertEquals(listOf(stop.id to 0), asked.map { (s, place) -> s.id to place })
        val later = drive(1, then)
        assertNull(fuel.proposal, "Nothing else is asked meanwhile")
        map.addFuelStop(stop)
        adding = PhoneAdding.ADDED
        drive(1, later)
        assertEquals(listOf(PhoneAddNotice.ADDING, PhoneAddNotice.ADDED), notices)
        assertNull(fuel.proposal, "A station is on the way")
    }

    @Test
    fun goingOnWithoutFuelIsRespectedUntilHalfOfTheRangeIsGone() {
        install()
        leaveWith(3.5)
        val at = drive(3, from = 0.0)
        assertNotNull(fuel.proposal)
        fuel.goOn()
        val then = drive(3, at)
        assertNull(fuel.proposal)
        phone.enterFuel("d", 1.0)
        drive(2, then)
        assertTrue(assertNotNull(fuel.proposal).isRisk)
    }

    @Test
    fun withoutPricesOnlyARealRiskIsSaidAndNoStationIsMadeUp() {
        leaveWith(5.0)
        val at = drive(3, from = 0.0)
        assertNull(fuel.proposal)
        phone.enterFuel("d", 1.0)
        drive(2, at)
        val shown = assertNotNull(fuel.proposal)
        assertTrue(shown.isRisk && shown.hasNoList)
        assertNull(shown.stop)
        assertEquals(listOf("none"), said)
    }

    @Test
    fun pastAFuelStopOnlyTheDriverSaysWhetherTheTankIsFull() {
        install()
        leaveWith(5.0)
        added += PhonePoint(45.0, 2.0, PhoneRefuel.MARK + "Ville", PhonePointKind.STOP, 0, true)
        val at = drive(3, from = 0.0)
        assertTrue(fuel.asksIfFilled)
        assertNull(fuel.proposal, "Nothing is proposed before the answer")
        fuel.answerFilled(true)
        assertFalse(fuel.asksIfFilled)
        assertEquals(50.0, phone.level().fuelLiters?.value)
        drive(3, at)
        assertFalse(fuel.asksIfFilled, "Asked once for each stop")
        assertNull(fuel.proposal)
        phone.setNavigating(false)
    }

    @Test
    fun preferencesAreKept() {
        assertEquals(PhoneRefuelRank.RECOMMENDED, refuel.prefs.rank)
        refuel.prefs = PhoneRefuelPrefs(listOf("A", "B c"), listOf("D"), 5.0, 0.0, PhoneRefuelRank.CHEAPEST, true, false)
        val again = VoltPhone(folder) { now }.refuelOn(map).prefs
        assertEquals(listOf("A", "B c"), again.preferredBrands)
        assertEquals(listOf("D"), again.avoidedBrands)
        assertEquals(5.0, again.maxDetourMin)
        assertEquals(PhoneRefuelRank.CHEAPEST, again.rank)
        assertTrue(again.acceptsE10)
    }

    private companion object {
        const val KM = 600
        const val PER_DEGREE = 111.2
    }
}

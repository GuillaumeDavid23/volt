package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.places.ShortcutKind
import fr.hexoria.volt.ev.ui.LevelState
import java.io.File
import java.util.zip.GZIPOutputStream
import kotlin.math.roundToLong
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A road due north from 45° N on the meridian of 2° E, and chargers beside it. No real place. */
class PhoneChargingTest {
    private var now = 1_780_000_000_000L
    private val folder = File("/tmp/volt-charging-${Random.nextLong().toULong()}").apply { mkdirs() }.path
    private val tasks = ArrayDeque<() -> Unit>()

    /** A way to the destination, [secondsPerKm] for its speed. */
    private class Way(val km: Int, val secondsPerKm: Int = 40, val tollKm: Int = 0, val road: String = "N 1")

    /** The map and the router: every answer comes later, as in the app. */
    private inner class Road(val km: Int, val fromKm: Int = 0) : PhoneMap {
        val stops = ArrayList<PhonePoint>()
        val builds = ArrayList<List<String>>()
        var refused = emptySet<String>()
        var needsMaps = false
        var roads = "all"
        var failed = false
        var ways = listOf(Way(km - fromKm))
        var active = 0
        lateinit var phone: VoltPhone
        lateinit var charging: PhoneCharging
        lateinit var trips: Trips
        lateinit var resume: PhoneResume

        override fun points() = listOf(PhonePoint(45.0 + fromKm / KM, 2.0, "", PhonePointKind.START, 0, false)) +
            stops.mapIndexed { i, p -> PhonePoint(p.latitude, p.longitude, p.title, PhonePointKind.STOP, i, p.passed) } +
            PhonePoint(45.0 + km / KM, 2.0, "", PhonePointKind.FINISH, 0, false)

        override fun roadChoice() = roads

        override fun removeStop(index: Int) {
            stops.removeAt(index)
        }

        override fun addStop(stop: PhoneStop) =
            putStop(PhoneCharging.MARK + stop.station.name, stop.station.latitude, stop.station.longitude)

        override fun addFuelStop(stop: PhoneRefuelStop) = error("No tank here")

        fun putStop(title: String, latitude: Double, longitude: Double) {
            stops += PhonePoint(latitude, longitude, title, PhonePointKind.STOP, 0, false)
            stops.sortBy { it.latitude }
        }

        override fun build() {
            val names = stops.map { it.title.removePrefix(PhoneCharging.MARK) }
            builds += names
            tasks += {
                failed = false
                if (names.any { it in refused }) {
                    failed = !charging.routeFailed(needsMaps)
                } else {
                    answer()
                }
            }
        }

        private fun answer() {
            phone.routeBuilt(route(ways[active]))
            if (::resume.isInitialized) resume.routeBuilt()
            charging.routeBuilt()
        }

        /** The router brings the other ways after its first answer. */
        fun offer(vararg others: Way) {
            ways = ways + others
            charging.routes.variantsReady()
        }

        private fun figures(i: Int) = ways[i].run {
            val distance = km * 1000.0
            listOf(if (i == active) 1.0 else 0.0, distance, distance / 1000 * secondsPerKm, tollKm * 1000.0, tollKm * 1000.0)
        }

        override fun variants() = ways.indices.flatMap(::figures).toDoubleArray()

        override fun builtRoute() = figures(active).toDoubleArray()

        override fun variantRoads() = ways.map { listOf(it.road) }

        override fun variantProfile(index: Int): DoubleArray? = ways.getOrNull(index)?.let { route(it) }

        override fun selectVariant(index: Int): Boolean {
            if (index !in ways.indices) return false
            active = index
            if (stops.isEmpty()) answer()
            return true
        }

        /** Longer or shorter, a way ends at the same place. */
        private fun route(way: Way) = DoubleArray((way.km + 1) * 5) { i ->
            val at = (i / 5).toDouble()
            when (i % 5) {
                0 -> 45.0 + (fromKm + at / way.km * (km - fromKm)) / KM
                1 -> 2.0
                2 -> at * 1000
                3 -> at * way.secondsPerKm
                else -> 50.0
            }
        }

        override fun access(asked: DoubleArray, budgetS: Double, waitS: Double): DoubleArray? = null

        override fun minuteOfWeek() = 10 * 60

        override fun background(work: () -> Unit) {
            tasks += work
        }

        override fun main(work: () -> Unit) {
            tasks += work
        }

        fun settle() {
            var left = 200
            while (tasks.isNotEmpty()) {
                check(left-- > 0) { "The trip never settles: $builds" }
                tasks.removeFirst()()
            }
        }
    }

    /** Chargers 300 m from the road every 40 km, and one 7 kW post. */
    private fun chargers(): PhoneChargers {
        val lines = (40..440 step 40).map { km ->
            "S$km\t${45.0 + km / KM}\t2.0038\t150\tCT\t4\tReseau\tBorne $km\t1\t\tVille\t24/7"
        } + "SLOW\t45.05\t2.0\t7\tT\t2\tReseau\tBorne lente\t0\t\tVille\t"
        val file = File(folder, "irve.pack")
        GZIPOutputStream(file.outputStream()).use {
            it.write(("# Source last modified: 2026-12-01; x\n" + lines.joinToString("\n")).encodeToByteArray())
        }
        val tariffs = File(folder, "tariffs.gz")
        GZIPOutputStream(tariffs.outputStream()).use { it.write("S120\t0\t0\t0\t0-1440:0.4\n".encodeToByteArray()) }
        return PhoneChargers(file.path, tariffs.path)
    }

    /** The points on the disk of the phone outlive the app, as the folder does. */
    private class Disk(var stops: List<PhonePoint>? = null)

    private inner class Trips(private val road: Road, private val disk: Disk, var here: PhoneFix?) : PhoneTripMap {
        var starts = 0
        var isFromCar = true

        override fun hasSavedRoute() = disk.stops != null

        override fun saveRoute() {
            disk.stops = road.stops.filterNot { it.passed }
        }

        override fun loadRoute(): Boolean {
            road.stops.clear()
            road.stops += disk.stops ?: return false
            disk.stops = null
            road.build()
            return true
        }

        override fun deleteSavedRoute() {
            disk.stops = null
        }

        override fun plan(from: PhoneTripPlace, isPosition: Boolean, stops: List<PhoneTripPlace>, finish: PhoneTripPlace) {
            road.stops.clear()
            stops.forEach { road.putStop(it.title, it.latitude, it.longitude) }
            isFromCar = isPosition
            road.build()
        }

        override fun startFromHere() {
            starts++
            isFromCar = true
            road.build()
        }

        override fun position() = here

        override fun isStartPosition() = isFromCar

        override fun isBuilding() = false
    }

    private fun fix(km: Int, ageMs: Long = 0) = PhoneFix(45.0 + km / KM, 2.0, 5.0, ageMs, -1.0, 0.0)

    // A charge followed

    private lateinit var charge: PhoneCharge

    /** A guidance that has just reached its first charger. */
    private fun atCharger(level: Int = 80): Road = killedGuidance(Disk(), level).apply {
        charge = phone.chargeOn(this, charging)
        charging.chargeAheadS()
        val first = stops.first()
        stops[0] = first.run { PhonePoint(latitude, longitude, title, kind, index, true) }
        // What is left as the router tells it, at the place of this charger.
        resume.follow(km - (first.latitude - 45.0) * KM, 1_000.0)
        stand(1)
    }

    /** One position a second beside the first charger. */
    private fun Road.stand(seconds: Int) = repeat(seconds) {
        now += 1_000
        phone.moved(stops[0].latitude, stops[0].longitude, 0.0, 5.0, now)
    }

    private fun Road.driveAway(seconds: Int) = repeat(seconds) {
        now += 1_000
        phone.moved(stops[0].latitude + (it + 1) * 25 / (KM * 1000), stops[0].longitude, 25.0, 5.0, now)
    }

    @Test
    fun aChargeIsFollowedFromThePlugToTheDeparture() {
        val road = atCharger()
        val offer = assertNotNull(charge.offer)
        assertEquals("Borne", offer.name.substringBefore(' '))
        val power = assertNotNull(offer.power)
        assertTrue(power.isFast && power.kw == 150.0)
        val powers = charge.powers(power.kw)
        assertEquals(power.kw, powers[charge.powerIndex(powers, power.kw)].kw)
        val target = charge.target(assertNotNull(offer.targetPercent))
        assertTrue(target >= offer.targetPercent!! && target % 5 == 0)
        road.phone.enterLevel(20)
        val before = charge.view(power, 80)
        assertEquals(PhoneLevelBasis.TYPED, before.basis)
        assertFalse(before.isRunning)
        assertTrue(charge.start(power, 80))
        now += 10 * 60_000L
        val during = charge.view(power, 80)
        assertTrue(during.isRunning)
        assertEquals(PhoneLevelBasis.ESTIMATED, during.basis)
        assertTrue(assertNotNull(during.percent) in 30..79, "${during.percent}")
        assertTrue(assertNotNull(during.minutesLeft) < assertNotNull(before.minutesLeft))
        assertTrue(during.points >= 2)
        assertNull(road.phone.arrival(300.0, 12_000.0, 10.0), "The level is the one before the charge")
        var told: PhoneReplan? = null
        assertTrue(charge.leave(85) { told = it })
        road.settle()
        assertFalse(charge.isRunning)
        assertEquals(85, road.phone.level().percent)
        val rest = assertNotNull(told)
        assertEquals(85, rest.percent)
        assertTrue(rest.kind != PhoneReplanKind.INFEASIBLE)
        road.stand(1)
        assertNull(charge.offer, "It has charged here")
    }

    private object Nobody : PhoneTesterStore, PhoneTesterNet {
        override var secret: String? = null

        override fun read(name: String): String? = null

        override fun write(name: String, value: String?) = Unit

        override fun randomId() = "id"

        override fun send(request: PhoneTesterRequest, done: (Int, String) -> Unit) = Unit
    }

    @Test
    fun onlyAChargeThatTookPlaceCountsForTheTrip() {
        val road = atCharger()
        road.phone.notesOn(PhoneTesters(folder, Nobody, Nobody, 7) { now })
        val counted = File(folder, "volt_trip_charges.txt")
        charge.start(PhoneChargePower(true, 100.0), 80)
        charge.cancel()
        assertFalse(counted.isFile)
        charge.start(PhoneChargePower(true, 100.0), 80)
        now += 10 * 60_000L
        charge.leave(85) {}
        assertEquals(1, counted.readText().lines().size)
    }

    @Test
    fun aLevelTooLowForTheRestAsksForMore() {
        val road = atCharger()
        road.phone.enterLevel(5)
        assertTrue(charge.start(PhoneChargePower(true, 50.0), 80))
        var told: PhoneReplan? = null
        charge.leave(5) { told = it }
        road.settle()
        assertEquals(PhoneReplanKind.INFEASIBLE, told?.kind)
        assertTrue(told!!.stations.isEmpty())
    }

    @Test
    fun aChargeWithoutALevelAsksForItFirst() {
        val road = road(400, level = null)
        charge = road.phone.chargeOn(road, road.charging)
        val power = PhoneChargePower(false, 7.4)
        assertNull(charge.view(power, 80).percent)
        assertFalse(charge.start(power, 80))
        assertNull(charge.leaveLevel())
        road.phone.enterLevel(85)
        val reached = charge.view(power, 80)
        assertTrue(reached.isReached)
        assertEquals(90, reached.raiseTo)
        assertTrue(charge.start(power, 90))
        charge.changePower(PhoneChargePower(true, 50.0))
        assertEquals(7.4, charge.view(power, 0).powerKw)
        charge.changePower(PhoneChargePower(false, 3.7))
        assertEquals(3.7, charge.view(power, 0).powerKw)
        charge.cancel()
        assertFalse(charge.isRunning)
        assertEquals(85, road.phone.level().percent)
    }

    @Test
    fun aCarThatLeavesWithItsChargeOpenKeepsAnEstimateToConfirm() {
        val road = atCharger()
        road.phone.enterLevel(20)
        charge.start(PhoneChargePower(true, 150.0), 80)
        repeat(10) {
            now += 59_000
            road.stand(1)
        }
        val charged = assertNotNull(charge.view(PhoneChargePower(true, 150.0), 80).percent)
        road.driveAway(10)
        assertFalse(charge.isRunning)
        val left = road.phone.level()
        assertEquals(charged.toDouble(), assertNotNull(left.percent).toDouble(), 2.0)
        assertTrue(assertNotNull(left.uncertaintyPoints) >= 2, "Never told as a level read")
        assertNull(charge.question, "Not on the move")
        now += 4 * 60_000L
        val far = road.stops[0].latitude + 0.05
        road.phone.moved(far, 2.0, 0.0, 5.0, now)
        val question = assertNotNull(charge.question)
        assertFalse(question.isAfterCharge)
        charge.yes(question)
        assertNull(charge.question)
        assertNull(road.phone.level().uncertaintyPoints)
        assertEquals(question.percent, road.phone.level().percent)
    }

    @Test
    fun aStopAtAPlannedChargerNobodyFollowedAsksForTheLevel() {
        val road = atCharger()
        road.stand(6 * 60)
        road.driveAway(4)
        now += 4 * 60_000L
        road.phone.moved(road.stops[0].latitude + 0.05, 2.0, 0.0, 5.0, now)
        val question = assertNotNull(charge.question)
        assertTrue(question.isAfterCharge)
        now += 11 * 60_000L
        road.phone.moved(road.stops[0].latitude + 0.05, 2.0, 0.0, 5.0, now)
        assertNull(road.phone.arrival(300.0, 12_000.0, 10.0)?.takeIf { it.kind == PhoneArrivalKind.OK })
        road.phone.enterLevel(77)
        assertNull(charge.question)
        assertEquals(77, road.phone.level().percent)
    }

    @Test
    fun aQuestionLeftWithoutAnswerKeepsTheLevelToConfirm() {
        val road = atCharger()
        road.stand(6 * 60)
        road.driveAway(4)
        val before = assertNotNull(road.phone.level().percent)
        repeat(11 * 60) {
            now += 1_000
            road.phone.moved(road.stops[0].latitude + 100 / (KM * 1000), 2.0, 0.0, 5.0, now)
        }
        assertEquals(LevelState.OLD_TO_CONFIRM, road.phone.level().state)
        assertTrue(before - assertNotNull(road.phone.level().percent) in 0..2)
        assertNotNull(road.phone.arrival(30.0, 1_200.0, 10.0), "as if it had not charged")
        val question = assertNotNull(charge.question)
        assertTrue(question.isAfterCharge)
        charge.no(question)
        assertEquals(LevelState.ESTIMATED, road.phone.level().state)
    }

    @Test
    fun aChargeOutlivesTheAppAndEndsWithItsCar() {
        val road = atCharger()
        road.phone.enterLevel(20)
        val power = PhoneChargePower(true, 50.0)
        charge.start(power, 80)
        charge.changePower(PhoneChargePower(true, 100.0))
        charge.changeTarget(90)
        now += 8 * 60_000L
        val phone = VoltPhone(folder) { now }
        val again = Road(400).apply { this.phone = phone }
        val back = phone.chargeOn(again, phone.chargingOn(again))
        assertTrue(back.isRunning)
        assertEquals(90, back.view(power, 0).targetPercent)
        assertEquals(charge.view(power, 0).percent, back.view(power, 0).percent)
        val level = assertNotNull(back.leaveLevel())
        assertEquals(20, level.percent, "Nothing says that it went on while the app was closed")
        assertTrue(assertNotNull(level.highest) > 30)
        phone.addTyped("mine", "Zoe", Powertrain.ELECTRIC, FuelType.SP95, PhoneFigures().apply { set(PhoneField.USABLE_KWH, 41.0) })
        phone.select("mine")
        assertFalse(back.isRunning)
        assertNull(back.question)
        assertNull(phone.level().percent)
        phone.select("e208")
        assertEquals(20, phone.level().percent)
    }

    @Test
    fun aGuidanceStoppedDuringItsChargeComesBackWithIt() {
        val disk = Disk()
        val road = killedGuidance(disk)
        charge = road.phone.chargeOn(road, road.charging)
        assertTrue(charge.start(PhoneChargePower(true, 50.0), 90))
        road.phone.setNavigating(false)
        val again = reopened(disk, 400, 0)
        val back = again.first.phone.chargeOn(again.first, again.first.charging)
        val card = assertNotNull(again.second.card)
        assertEquals(90, card.chargeTargetPercent)
        assertTrue(card.chargeStartedAtMs > 0)
        // The same trip starts again elsewhere, hours later: the car drives.
        again.second.resume()
        again.first.settle()
        back.cancel()
        assertEquals(0L, again.second.card?.chargeStartedAtMs ?: 0L)
    }

    @Test
    fun aChargeFromBeforeTheTripIsClosedWhenItStarts() {
        val road = road(400)
        charge = road.phone.chargeOn(road, road.charging)
        road.trips = Trips(road, Disk(), fix(0))
        road.resume = road.phone.resumeOn(road, road.charging, road.trips)
        charge.start(PhoneChargePower(false, 7.4), 80)
        road.settle()
        road.phone.setNavigating(true)
        assertFalse(charge.isRunning, "Nothing says that the car is still there")
        road.phone.setNavigating(false)
        charge.start(PhoneChargePower(false, 7.4), 80)
        now += 1_000
        road.phone.moved(45.0, 2.0, 0.0, 5.0, now)
        road.phone.setNavigating(true)
        assertTrue(charge.isRunning, "It is still plugged in")
    }

    /** The app started again in the same phone, its car at [atKm] on the way to [km]. */
    private fun reopened(disk: Disk, km: Int, atKm: Int, here: PhoneFix? = fix(atKm)): Pair<Road, PhoneResume> {
        val road = Road(km, atKm)
        road.phone = VoltPhone(folder) { now }
        road.charging = road.phone.chargingOn(road)
        road.charging.chargersLoaded(chargers())
        road.trips = Trips(road, disk, here)
        road.resume = road.phone.resumeOn(road, road.charging, road.trips)
        road.resume.startup()
        return road to road.resume
    }

    /** A guidance under way, killed with the app. */
    private fun killedGuidance(disk: Disk, level: Int = 80, km: Int = 400): Road = road(km, level).apply {
        trips = Trips(this, disk, fix(0))
        resume = phone.resumeOn(this, charging, trips)
        settle()
        phone.setNavigating(true)
        now += 61_000
        resume.follow(km.toDouble(), km * 40.0)
    }

    private fun road(km: Int, level: Int? = 80, loaded: Boolean = true) = Road(km).apply {
        phone = VoltPhone(folder) { now }
        charging = phone.chargingOn(this)
        phone.add(PhoneCatalog("""{"version":1,"entries":[],"sources":[]}""").search("e-208").first(), "e208")
        level?.let(phone::enterLevel)
        if (loaded) charging.chargersLoaded(chargers())
        build()
    }

    @AfterTest
    fun leaveNothingBehind() {
        VoltVehicle.use(null)
        VoltVehicle.useLegacyEnergyModel()
        VoltVehicle.routeLengthKm = null
        VoltVehicle.setNavigating(false)
    }

    // The charge at the destination

    /** Home is the departure: the car drives back there. */
    private fun fromHome(km: Int, level: Int): Pair<Road, PhoneStay> {
        val places = PhonePlaces(folder)
        assertTrue(places.set(ShortcutKind.HOME, "Maison", 45.0, 2.0))
        val road = road(km, level)
        val stay = road.phone.stayOn(road, road.charging, places)
        road.settle()
        return road to stay
    }

    @Test
    fun aChargerAtTheDestinationSparesAChargeOnTheWay() {
        val (road, stay) = fromHome(160, 70)
        val unsaid = assertNotNull(stay.view)
        assertEquals(PhoneOnSite.UNSAID, unsaid.onSite)
        assertTrue(unsaid.drivesBack)
        assertEquals(PhoneWayBack.TO_CHECK, unsaid.wayBack)
        stay.set(PhoneOnSite.NO, 0.0, 0.0, true)
        road.settle()
        val without = road.charging.plan
        assertEquals(PhoneOnSite.NO, stay.view?.onSite)
        assertNull(stay.view?.leavingPercent)
        stay.set(PhoneOnSite.YES, 7.4, 10.0, true)
        road.settle()
        val with = road.charging.plan
        val said = assertNotNull(stay.view)
        assertFalse(said.asks)
        assertEquals(10.0, said.hours)
        assertEquals(PhoneWayBack.COVERED, said.wayBack)
        assertTrue(assertNotNull(said.leavingPercent) in 60..80, "Never counted on more than 80 %")
        assertTrue(with.reservePercent < without.reservePercent, "${with.reservePercent} / ${without.reservePercent}")
    }

    @Test
    fun whatWasSaidOfADestinationIsKeptButNotTheTimeSpentThere() {
        val (road, stay) = fromHome(200, 85)
        stay.set(PhoneOnSite.YES, 11.0, 3.0, false)
        road.settle()
        now += 2 * 86_400_000L
        val again = fromHome(200, 85).second
        val said = assertNotNull(again.view)
        assertEquals(PhoneOnSite.YES, said.onSite)
        assertEquals(11.0, said.kw)
        assertEquals(0.0, said.hours, "That was another visit")
        assertFalse(said.drivesBack)
        assertEquals(PhoneWayBack.NONE, said.wayBack)
        assertEquals(PhoneOnSite.UNSAID, fromHome(160, 85).second.view?.onSite, "Said of another place")
    }

    @Test
    fun theUsualChargeAtWorkIsSaidOnce() {
        val places = PhonePlaces(folder)
        places.set(ShortcutKind.WORK, "Bureau", 45.0 + 120 / KM, 2.0)
        places.setCharge(ShortcutKind.WORK, 7.4)
        val stay = fromHome(120, 80).second
        assertEquals(PhoneOnSite.YES, stay.view?.onSite)
        assertEquals(7.4, stay.view?.kw)
        assertTrue(stay.chargesAt(45.0 + 120 / KM, 2.0, 0.2))
        assertFalse(stay.chargesAt(45.0, 2.0, 0.2), "Nothing was said of Home")
        places.clear(ShortcutKind.WORK)
        assertEquals(0.0, places.chargeKw(ShortcutKind.WORK))
    }

    // A charge added while driving

    private class Adder : PhoneStopAdder {
        val asked = ArrayList<Pair<PhoneStop, Int>>()
        var takes = true
        var state = PhoneAdding.NONE

        override fun addWhileDriving(stop: PhoneStop, place: Int): Boolean {
            asked += stop to place
            state = if (takes) PhoneAdding.BUILDING else PhoneAdding.FAILED
            return takes
        }

        override fun addFuelWhileDriving(stop: PhoneRefuelStop, place: Int) = error("No tank here")

        override fun adding() = state
    }

    private class Voice : PhoneSpeaker {
        val said = ArrayList<String>()

        override fun isOn() = true

        override fun isSpeaking() = false

        override fun metersToTurn() = 5_000.0

        override fun speak(text: String) {
            said += text
        }
    }

    private lateinit var enRoute: PhoneEnRoute
    private val adder = Adder()
    private val voice = Voice()
    private val notices = ArrayList<PhoneAddNotice>()

    /** A trip of 200 km left with enough, whose driver then reads [level] on the dashboard. */
    private fun shortOf(level: Int): Road = road(200, 100).apply {
        settle()
        assertEquals(PhonePlanState.READY, charging.plan.state)
        assertEquals(emptyList(), stops)
        phone.setNavigating(true)
        enRoute = phone.enRouteOn(this, charging, adder, voice)
        enRoute.words = { if (it.station == null) "none" else "in ${it.km}" }
        enRoute.onNotice = { notices += it }
        drive(1, from = 0.0)
        assertNull(enRoute.proposal)
        phone.enterLevel(level)
    }

    /** At 90 km/h, a position every five seconds. */
    private fun Road.drive(minutes: Int, from: Double): Double {
        var at = from
        repeat(minutes * 12) {
            now += 5_000
            at += 0.125
            enRoute.follow(km - at, (km - at) * 40, at / km * 100, 25.0)
            settle()
        }
        return at
    }

    @Test
    fun aChargeIsProposedOnceTheArrivalStaysShort() {
        val road = shortOf(35)
        val at = road.drive(5, from = 0.125 * 12)
        val asked = assertNotNull(enRoute.proposal)
        val station = assertNotNull(asked.station)
        assertTrue(asked.isRisk && !asked.isAtStop)
        assertTrue(asked.km + at <= 200 && asked.chargeS > 0 && asked.arrivalPercent > asked.percentWithout)
        assertEquals(1, voice.said.size, "${voice.said}")
        enRoute.add(assertNotNull(enRoute.proposal))
        assertNull(enRoute.proposal)
        assertTrue(enRoute.isAdding)
        assertEquals(listOf(station.id to 0), adder.asked.map { (stop, place) -> stop.station.id to place })
        road.drive(1, at)
        assertEquals(listOf(PhoneAddNotice.ADDING), notices, "The present route goes on meanwhile")
        road.addStop(adder.asked.single().first)
        road.build()
        road.settle()
        adder.state = PhoneAdding.ADDED
        road.drive(5, at)
        assertEquals(listOf(PhoneAddNotice.ADDING, PhoneAddNotice.ADDED), notices)
        assertEquals(1, road.charging.chargesAhead())
        assertTrue(road.charging.chargeAheadS() > 0)
        assertNull(enRoute.proposal, "The car reaches the stop")
    }

    @Test
    fun goingOnIsRespectedUntilItGetsWorse() {
        val road = shortOf(35)
        val at = road.drive(5, from = 1.5)
        enRoute.goOn()
        val then = road.drive(5, at)
        assertNull(enRoute.proposal)
        road.phone.enterLevel(20)
        road.drive(3, then)
        assertNotNull(enRoute.proposal)
    }

    @Test
    fun aChargerThatCannotBeAddedIsNotProposedAgain() {
        val road = shortOf(60)
        adder.takes = false
        val at = road.drive(5, from = 1.5)
        val first = assertNotNull(enRoute.proposal?.station).id
        enRoute.add(assertNotNull(enRoute.proposal))
        assertFalse(enRoute.isAdding)
        assertEquals(listOf(PhoneAddNotice.ADDING, PhoneAddNotice.NOT_ADDED), notices)
        road.drive(2, at)
        assertTrue(assertNotNull(enRoute.proposal?.station).id != first)
        road.phone.setNavigating(false)
        assertNull(enRoute.proposal)
    }

    @Test
    fun nothingIsProposedWithEnoughBattery() {
        val road = shortOf(95)
        road.drive(5, from = 1.5)
        assertNull(enRoute.proposal)
        assertEquals(emptyList(), voice.said)
    }

    @Test
    fun theNearestChargersComeByDistanceWithWhatTheCarGetsThere() {
        val road = road(60, level = 30)
        road.settle()
        val nearest = road.phone.nearestOn(road, road.charging, road.phone.refuelOn(road))
        assertEquals(listOf(PhoneNearestKind.CHARGER), nearest.kinds)
        val north = PhoneFix(45.06, 2.0, 5.0, 1_000, 0.0, 25.0)
        assertTrue(north.isUsable)
        assertNull(north.staleMinutes)
        var found: List<PhoneNear>? = null
        nearest.look(PhoneNearestKind.CHARGER, north) { error("A newer request replaced this one") }
        nearest.look(PhoneNearestKind.CHARGER, north) { found = it }
        road.settle()
        val (slow, fast) = assertNotNull(found)
        assertEquals("Borne lente", slow.name)
        assertTrue(slow.isBehind && !fast.isBehind)
        assertEquals("Borne 40", fast.name)
        assertEquals(150, assertNotNull(fast.charge).stationKw)
        assertEquals(PhoneReach.NONE, fast.charge.reach)
        assertTrue(assertNotNull(fast.charge.arrivalPercent) in 5..29)
        assertNull(fast.pump)

        road.phone.enterLevel(1)
        nearest.look(PhoneNearestKind.CHARGER, north) { found = it }
        road.settle()
        val far = assertNotNull(found).first { it.name == "Borne 40" }
        assertEquals(PhoneReach.CANNOT_REACH, assertNotNull(far.charge).reach)
        assertNull(far.charge.arrivalPercent)
    }

    @Test
    fun withoutChargersNorAUsablePositionNothingIsOffered() {
        val road = road(60, loaded = false)
        val nearest = road.phone.nearestOn(road, road.charging, road.phone.refuelOn(road))
        var answers = 0
        nearest.look(PhoneNearestKind.CHARGER, PhoneFix(45.0, 2.0, -1.0, 0, -1.0, -1.0)) {
            answers++
            assertNull(it)
        }
        road.settle()
        assertEquals(1, answers)
        assertFalse(PhoneFix(45.0, 2.0, 5.0, 600_000, -1.0, 0.0).isUsable)
        assertFalse(PhoneFix(45.0, 2.0, 5_000.0, 0, -1.0, 0.0).isUsable)
        assertEquals(1, PhoneFix(45.0, 2.0, 5.0, 60_000, -1.0, 0.0).staleMinutes)
    }

    @Test
    fun theNearestChargersWaitForTheFileBeingRead() {
        val road = road(60, loaded = false)
        val nearest = road.phone.nearestOn(road, road.charging, road.phone.refuelOn(road))
        val north = PhoneFix(45.06, 2.0, 5.0, 1_000, 0.0, 25.0)
        val answers = ArrayList<List<PhoneNear>?>()
        road.charging.chargersLoading()
        nearest.look(PhoneNearestKind.CHARGER, north) { error("A newer request replaced this one") }
        nearest.look(PhoneNearestKind.CHARGER, north) { answers += it }
        road.settle()
        assertEquals(0, answers.size)
        road.charging.chargersLoaded(chargers())
        road.settle()
        assertEquals("Borne lente", assertNotNull(answers.single()).first().name)

        // A file that cannot be read: the search of the map takes over.
        road.charging.chargersLoading()
        nearest.look(PhoneNearestKind.CHARGER, north) { answers += it }
        road.charging.chargersLoaded(null)
        road.settle()
        assertEquals(2, answers.size)
        assertNull(answers.last())
    }

    @Test
    fun anInterruptedTripIsOfferedThenGoesThroughTheSameChargers() {
        val disk = Disk()
        val before = killedGuidance(disk)
        val chargers = before.stops.map { it.title }
        assertTrue(chargers.isNotEmpty())
        now += 60_000

        val (road, resume) = reopened(disk, 400, 0)
        val card = assertNotNull(resume.card)
        assertEquals(400.0, card.remainingKm)
        assertEquals((400 * 40 + before.charging.chargeAheadS()).roundToLong(), card.remainingS)
        assertEquals(chargers.size, card.charges)
        assertEquals(80, card.batteryPercent)
        assertTrue(card.isEstimated, "Typed two minutes of driving ago: the estimate carries on from it")
        assertTrue(road.builds.isEmpty(), "Nothing comes back before the driver asks")

        assertTrue(resume.resume())
        assertNull(resume.card)
        road.settle()
        assertEquals(PhonePlanState.READY, road.charging.plan.state)
        assertEquals(chargers, road.stops.map { it.title })
        assertEquals(1, road.builds.size, "The kept stops are checked, not planned again")
        assertTrue(road.charging.chargeAheadS() > 0)
        assertFalse(road.phone.isNavigating)

        // Killed again before « Démarrer »: still there.
        assertNotNull(reopened(disk, 400, 0).second.card)
    }

    /** VoltNav closed since the level was typed: near its end, it is asked again instead of announced. */
    @Test
    fun aTypedLevelAboutToExpireIsAskedAgainWithTheTrip() {
        val disk = Disk()
        killedGuidance(disk)
        now += 25 * 60_000L
        assertNull(assertNotNull(reopened(disk, 400, 0).second.card).batteryPercent)
    }

    @Test
    fun aResumedTripFromFurtherOnLeavesThePassedChargers() {
        val disk = Disk()
        val before = killedGuidance(disk)
        val first = before.stops[0]
        before.stops[0] = PhonePoint(first.latitude, first.longitude, first.title, first.kind, 0, passed = true)
        before.trips.here = fix(200)
        now += 61_000
        before.resume.follow(200.0, 8_000.0)
        val left = before.stops.drop(1).map { it.title }
        disk.stops = null

        val (road, resume) = reopened(disk, 400, 200)
        assertEquals(left.size, assertNotNull(resume.card).charges)
        road.phone.enterLevel(60)
        resume.resume()
        assertEquals(left, road.stops.map { it.title }, "Without the points of the map, the trip itself comes back")
        road.settle()
        assertEquals(PhonePlanState.READY, road.charging.plan.state)
        assertTrue(road.stops.none { it.title == first.title })
    }

    @Test
    fun theChoicesOfTheDriverComeBackWithTheTrip() {
        val disk = Disk()
        val before = road(400)
        before.trips = Trips(before, disk, fix(0))
        before.resume = before.phone.resumeOn(before, before.charging, before.trips)
        before.settle()
        val gone = before.charging.plan.stops.first().station.id
        before.charging.remove(gone)
        before.settle()
        before.phone.setNavigating(true)
        File(folder, "volt_driver_choices.txt").delete()

        val (road, resume) = reopened(disk, 400, 0)
        resume.resume()
        road.phone.enterLevel(70)
        road.settle()
        assertEquals(PhonePlanState.READY, road.charging.plan.state)
        assertTrue(road.charging.plan.stops.none { it.station.id == gone })
    }

    @Test
    fun aTripGivenUpFinishedOrStoppedNeverComesBack() {
        val given = Disk()
        killedGuidance(given)
        val (road, resume) = reopened(given, 400, 0)
        resume.abandon()
        assertNull(resume.card)
        assertTrue(road.stops.isEmpty() && given.stops == null)
        assertNull(reopened(given, 400, 0).second.card)

        val finished = Disk()
        killedGuidance(finished).run {
            this.resume.arrived()
            phone.setNavigating(false)
        }
        assertNull(reopened(finished, 400, 0).second.card)

        val stopped = Disk()
        killedGuidance(stopped).run {
            phone.setNavigating(false)
            trips.deleteSavedRoute()
        }
        assertNull(reopened(stopped, 400, 0).second.card)
    }

    @Test
    fun anOldTripIsForgottenAndAStopAtAChargerIsAPause() {
        val disk = Disk()
        val before = killedGuidance(disk)
        val charger = before.stops.first()
        before.trips.here = PhoneFix(charger.latitude, charger.longitude, 5.0, 0, -1.0, 0.0)
        now += 61_000
        before.resume.follow(300.0, 12_000.0)
        before.phone.setNavigating(false)
        assertNotNull(reopened(disk, 400, 0).second.card)
        now += 25 * 3_600_000L
        assertNull(reopened(disk, 400, 0).second.card)
        assertNull(disk.stops)
    }

    @Test
    fun theResumedRouteStartsFromTheCarOnceItsPositionIsKnown() {
        val disk = Disk()
        killedGuidance(disk)
        val (road, resume) = reopened(disk, 400, 0, here = null)
        resume.resume()
        road.trips.isFromCar = false
        road.settle()
        resume.moved()
        assertEquals(0, road.trips.starts)
        road.trips.here = fix(0, ageMs = 60_000)
        resume.moved()
        assertEquals(0, road.trips.starts, "A position a minute old is the last known place")
        road.trips.here = fix(0)
        resume.moved()
        assertEquals(1, road.trips.starts)
        road.settle()
        resume.moved()
        road.trips.isFromCar = false
        resume.moved()
        assertEquals(1, road.trips.starts, "Then the start is the driver's own choice")
        assertEquals(PhonePlanState.READY, road.charging.plan.state)
    }

    @Test
    fun aResumedTripWithoutARouteStaysKept() {
        val disk = Disk()
        killedGuidance(disk)
        val (road, resume) = reopened(disk, 400, 0)
        assertFalse(resume.routeFailed(), "Another route says nothing of the kept trip")
        resume.resume()
        assertTrue(resume.routeFailed())
        resume.planningClosed()
        assertNotNull(reopened(disk, 400, 0).second.card)

        val (_, again) = reopened(disk, 400, 0)
        again.resume()
        road.settle()
        again.planningClosed()
        assertNull(reopened(disk, 400, 0).second.card)
    }

    @Test
    fun aRouteElsewhereEndsTheKeptTrip() {
        val disk = Disk()
        killedGuidance(disk)
        val (road, resume) = reopened(disk, 60, 0)
        assertNotNull(resume.card)
        road.build()
        road.settle()
        assertNull(resume.card)
        assertNull(reopened(Disk(), 60, 0).second.card)
    }

    @Test
    fun aShortTripNeedsNoCharge() {
        val road = road(60)
        road.settle()
        val plan = road.charging.plan
        assertEquals(PhonePlanState.READY, plan.state)
        assertTrue(plan.canStart)
        assertTrue(plan.stops.isEmpty())
        assertEquals(road.phone.trip()?.arrival?.percent, plan.arrivalPercent)
        assertEquals(1, road.builds.size)
    }

    @Test
    fun aLongTripGoesThroughItsChargersAndKeepsItsReserve() {
        val road = road(400)
        assertFalse(road.charging.plan.canStart && road.charging.plan.state != PhonePlanState.NONE)
        road.settle()
        val plan = road.charging.plan
        assertEquals(PhonePlanState.READY, plan.state)
        assertTrue(plan.stops.size in 1..4, "${plan.stops.size}")
        assertEquals(plan.stops.map { it.station.name }, road.builds.last())
        assertTrue(assertNotNull(plan.arrivalPercent) >= plan.reservePercent - 1)
        assertTrue(plan.chargeS > 600)
        val reached = plan.stops.map { assertNotNull(it.reachS) }
        assertEquals(reached.sorted(), reached)
        assertTrue(reached.first() > plan.stops.first().km * 20, "The first charge is reached after the drive to it")
        assertTrue(plan.stops.all { it.departurePercent > it.arrivalPercent && it.arrivalPercent >= 5 })
        assertEquals(plan.stops.sortedBy { it.km }, plan.stops)
        assertTrue(plan.stops.all { it.euros > 0 && it.report.kind == PhoneReportKind.UNKNOWN })
        assertEquals(plan.stops.size, road.charging.chargesAhead())
        // The level is not enough for the whole route: with charges ahead, no alarm and no figure.
        road.phone.setNavigating(true)
        assertEquals(PhoneArrivalKind.CHARGES_PLANNED, road.phone.arrival(400.0, 16000.0, 0.0)?.kind)
        assertEquals(PhonePlanState.NONE, road.charging.plan.state)
        assertTrue(road.charging.plan.canStart)
        assertEquals(plan.chargeS, road.charging.chargeAheadS(), 1.0)
    }

    @Test
    fun theLevelIsAskedAndAFullBatteryOnlySupposedForThisTrip() {
        val road = road(200, level = null)
        road.settle()
        assertEquals(PhonePlanState.ASKS_LEVEL, road.charging.plan.state)
        assertFalse(road.charging.plan.canStart)
        road.charging.assumeFull()
        road.settle()
        val plan = road.charging.plan
        assertEquals(PhonePlanState.READY, plan.state)
        assertTrue(plan.assumesFull)
        assertEquals(100, plan.departurePercent)
        assertNull(road.phone.level().percent)
        road.phone.routeBuilt(null)
        road.build()
        road.settle()
        assertEquals(PhonePlanState.ASKS_LEVEL, road.charging.plan.state)
    }

    @Test
    fun theTripWaitsForTheChargersThenPlansByItself() {
        val road = road(400, loaded = false)
        road.settle()
        assertEquals(PhonePlanState.LOADING_CHARGERS, road.charging.plan.state)
        assertFalse(road.charging.plan.canStart)
        road.charging.chargersLoaded(null)
        road.settle()
        assertEquals(PhonePlanState.NO_CHARGERS, road.charging.plan.state)
        road.charging.chargersLoaded(chargers())
        road.settle()
        assertEquals(PhonePlanState.READY, road.charging.plan.state)
    }

    @Test
    fun aBetterLevelTakesTheChargesOff() {
        val road = road(200, level = 40)
        road.settle()
        assertTrue(road.charging.plan.stops.isNotEmpty())
        road.phone.enterLevel(100)
        road.settle()
        val plan = road.charging.plan
        assertEquals(PhonePlanState.READY, plan.state)
        assertTrue(plan.stops.isEmpty())
        assertTrue(road.stops.isEmpty())
        assertNotNull(plan.arrivalPercent)
    }

    @Test
    fun aRemovedChargerDoesNotComeBack() {
        val road = road(400)
        road.settle()
        val gone = road.charging.plan.stops.first().station.id
        road.charging.remove(gone)
        road.settle()
        val plan = road.charging.plan
        assertEquals(PhonePlanState.READY, plan.state)
        assertTrue(plan.stops.none { it.station.id == gone })
        road.phone.enterLevel(70)
        road.settle()
        assertTrue(road.charging.plan.stops.none { it.station.id == gone })
    }

    @Test
    fun aReplacedChargerStays() {
        val road = road(400)
        road.settle()
        val old = road.charging.plan.stops.first().station.id
        var offered = emptyList<PhoneReplacement>()
        road.charging.replacements(old) { offered = it }
        road.settle()
        val chosen = offered.first()
        assertTrue(road.charging.replace(chosen))
        road.settle()
        assertEquals(PhonePlanState.READY, road.charging.plan.state)
        val stop = assertNotNull(road.charging.plan.stops.firstOrNull { it.station.id == chosen.station.id })
        assertTrue(stop.isDrivers)
        assertTrue(road.charging.plan.stops.none { it.station.id == old })
    }

    @Test
    fun aChargerTheRouterCannotReachIsLeftOut() {
        val road = road(200, level = 60)
        road.settle()
        val first = road.charging.plan.stops.map { it.station.name!! }
        road.phone.routeBuilt(null)
        road.stops.clear()
        road.refused = setOf(first.first())
        road.build()
        road.settle()
        val plan = road.charging.plan
        assertEquals(PhonePlanState.READY, plan.state)
        assertTrue(plan.stops.isNotEmpty())
        assertTrue(plan.stops.none { it.station.name in road.refused })
    }

    @Test
    fun aRouteThatNeverComesIsToldAndTheTripShownWithoutCharges() {
        val road = road(400)
        road.refused = (40..440 step 40).map { "Borne $it" }.toSet()
        road.settle()
        assertEquals(PhonePlanState.UNREACHABLE.ordinal <= road.charging.plan.state.ordinal, true)
        assertTrue(road.charging.plan.canStart)
        assertTrue(road.stops.isEmpty())
        assertFalse(road.failed)
    }

    @Test
    fun aMissingMapNeverLeavesTheTripWaiting() {
        val road = road(200, level = 60)
        road.settle()
        road.refused = setOf(road.charging.plan.stops.first().station.name!!)
        road.needsMaps = true
        road.phone.routeBuilt(null)
        road.stops.clear()
        road.build()
        road.settle()
        assertEquals(PhonePlanState.READY, road.charging.plan.state)
    }

    @Test
    fun theDriversOwnStopIsNeverTakenOff() {
        val road = road(400)
        road.putStop("Chez Paul", 45.0 + 100 / KM, 2.0)
        road.settle()
        assertEquals(PhonePlanState.READY, road.charging.plan.state)
        assertTrue(road.stops.any { it.title == "Chez Paul" })
        road.phone.enterLevel(50)
        road.settle()
        assertTrue(road.stops.any { it.title == "Chez Paul" })
        assertEquals(road.stops.size - 1, road.charging.chargesAhead())
    }

    @Test
    fun otherRoadsMakeAnotherPlanAndAnotherTripForgetsTheFirst() {
        val road = road(400)
        road.settle()
        val before = road.builds.size
        road.roads = "no motorway"
        road.build()
        road.settle()
        assertTrue(road.builds.size > before)
        assertEquals(PhonePlanState.READY, road.charging.plan.state)
        road.phone.routeBuilt(null)
        assertEquals(PhonePlanState.NONE, road.charging.plan.state)
    }

    @Test
    fun aLateAnswerForAnotherTripIsDropped() {
        val road = road(400)
        repeat(2) { tasks.removeFirst()() } // The route, then the plan: its answer waits.
        road.putStop("Chez Paul", 45.0 + 100 / KM, 2.0)
        road.settle()
        assertTrue(road.stops.none { it.title.startsWith(PhoneCharging.MARK) })
        road.build()
        road.settle()
        assertEquals(PhonePlanState.READY, road.charging.plan.state)
    }

    @Test
    fun aDieselIsNotPlanned() {
        val road = road(400)
        road.phone.addTyped(
            "diesel", "308", fr.hexoria.volt.ev.garage.Powertrain.DIESEL, fr.hexoria.volt.ev.garage.FuelType.SP95,
            PhoneFigures(),
        )
        road.phone.select("diesel")
        road.settle()
        assertEquals(PhonePlanState.NONE, road.charging.plan.state)
        assertTrue(road.charging.plan.canStart)
    }

    @Test
    fun theOtherRoutesAreComparedWithTheirCharges() {
        val road = road(200, level = 60)
        assertTrue(road.charging.routes.routes.isEmpty())
        road.settle()
        assertTrue(road.charging.routes.isSearching)
        assertTrue(road.charging.plan.stops.isNotEmpty())
        val built = road.builds.size
        road.offer(Way(230, 34, tollKm = 200, road = "A 1"), Way(210, 60, road = "D 7"))
        road.settle()
        val routes = road.charging.routes
        assertFalse(routes.isSearching)
        assertFalse(routes.foundNone)
        assertEquals(built, road.builds.size)
        val (shown, toll, slow) = routes.routes
        assertEquals(listOf("A", "B", "C"), routes.routes.map { it.letter })
        assertTrue(shown.isShown && shown.isChecked && shown.change == null)
        assertEquals(road.charging.plan.stops.size, shown.charges)
        assertEquals(road.charging.plan.arrivalPercent, shown.arrivalPercent)
        assertEquals(200.0 * 40 + shown.chargeS, shown.totalS, 1.0)
        assertEquals(PhoneRouteToll.TOLLED, toll.toll)
        assertEquals(listOf("A 1"), toll.roads)
        assertFalse(toll.isChecked)
        assertEquals(230, toll.km)
        assertEquals(30, assertNotNull(toll.change).km)
        assertTrue(assertNotNull(assertNotNull(slow.change).minutes) > 50)
        assertTrue(routes.routes.all { assertNotNull(it.euros) > 0 && it.hasChargesToPlan })
    }

    @Test
    fun theChosenRouteIsPlannedAndNeverReplacedByItself() {
        val road = road(200, level = 60)
        road.settle()
        road.offer(Way(220, 50, road = "D 7"))
        road.settle()
        val routes = road.charging.routes
        var switched = 0
        routes.onSwitch = { switched++ }
        assertTrue(routes.choose(routes.routes.last()))
        road.settle()
        assertEquals(PhonePlanState.READY, road.charging.plan.state)
        assertEquals(1, road.active)
        val shown = routes.routes.single { it.isShown }
        assertEquals("B", shown.letter)
        assertTrue(shown.isChecked)
        assertFalse(routes.isChoiceRefused)
        assertEquals(road.charging.plan.stops.size, road.charging.chargesAhead())
        // The figures of the first route, built before, stay the checked ones.
        assertTrue(routes.routes.first().isChecked)
        assertEquals(0, switched)
        assertFalse(routes.choose(PhoneRoutesOfAnotherTrip.any(this)))
    }

    /** A route of another preparation than the one on screen. */
    private object PhoneRoutesOfAnotherTrip {
        fun any(test: PhoneChargingTest): PhoneRoute {
            val road = test.road(150, level = 90)
            road.settle()
            road.offer(Way(180))
            road.settle()
            return road.charging.routes.routes.last()
        }
    }

    @Test
    fun aRouteWithoutChargeIsShownInPlaceOfALongerTripWithOne() {
        val road = road(200, level = 60)
        road.settle()
        var switched = 0
        road.charging.routes.onSwitch = { switched++ }
        road.offer(Way(120, 66, road = "D 7"))
        road.settle()
        assertEquals(1, switched)
        assertEquals(1, road.active)
        assertEquals(PhonePlanState.READY, road.charging.plan.state)
        assertTrue(road.charging.plan.stops.isEmpty())
        assertTrue(road.stops.isEmpty())
        assertTrue(road.charging.routes.routes.last().isShown)
    }

    @Test
    fun aStopOfTheDriverLeavesASingleRoute() {
        val road = road(200, level = 60)
        road.putStop("Chez Paul", 45.0 + 100 / KM, 2.0)
        road.settle()
        road.offer(Way(210))
        road.settle()
        assertTrue(road.charging.routes.routes.isEmpty())
        assertEquals(PhonePlanState.READY, road.charging.plan.state)
    }

    @Test
    fun aSearchWithoutAnotherRouteIsToldForThisTripOnly() {
        val road = road(200)
        road.settle()
        road.offer()
        assertTrue(road.charging.routes.foundNone)
        assertFalse(road.charging.routes.isSearching)
        road.phone.routeBuilt(null)
        assertFalse(road.charging.routes.foundNone)
    }

    @Test
    fun aDieselComparesItsRoutesWithoutChargesAndSkipsAUselessToll() {
        val road = road(200)
        road.phone.addTyped(
            "diesel", "308", fr.hexoria.volt.ev.garage.Powertrain.DIESEL, fr.hexoria.volt.ev.garage.FuelType.DIESEL,
            PhoneFigures(),
        )
        road.phone.select("diesel")
        road.phone.routeBuilt(null)
        road.ways = listOf(Way(200, 40, tollKm = 150, road = "A 1"))
        road.build()
        road.settle()
        var switched = 0
        road.charging.routes.onSwitch = { switched++ }
        road.offer(Way(190, 43, road = "N 1"), Way(210, 60, road = "D 7"))
        road.settle()
        assertEquals(1, switched)
        assertEquals(1, road.active)
        val routes = road.charging.routes
        assertTrue(routes.routes.all { !it.hasChargesToPlan && it.arrivalPercent == null && it.euros == null })
        assertTrue(routes.choose(routes.routes.last()))
        road.settle()
        assertEquals(2, road.active)
        assertEquals(1, switched)
    }

    @Test
    fun thePlacePageOnlySaysWhatTheDataSays() {
        val charging = road(60).charging
        val here = assertNotNull(charging.charger(45.0 + 40 / KM, 2.0038))
        assertTrue(here.isAtPlace)
        assertEquals("Borne 40", here.station.name)
        assertEquals(150.0, here.station.powerKw)
        assertEquals(true, here.fitsVehicle)
        assertEquals(PhoneHoursKind.ALWAYS, here.hours.kind)
        val slow = assertNotNull(charging.charger(45.05, 2.0))
        assertEquals(PhoneHoursKind.UNKNOWN, slow.hours.kind)
        assertNull(charging.charger(44.0, 2.0))
    }

    @Test
    fun theFilesOfTheAndroidAppAreRead() {
        val assets = "../../../app/src/main/assets/volt"
        if (!File("$assets/irve_stations.pack").isFile) return
        val chargers = PhoneChargers("$assets/irve_stations.pack", "$assets/charge_tariffs.tsv.gz")
        assertTrue(chargers.count > 10_000)
        assertNotNull(chargers.date)
        assertTrue(chargers.tariffs.size > 100)
    }

    private companion object {
        const val KM = 111.2
    }
}

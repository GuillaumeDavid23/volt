package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.VoltVehicle
import java.io.File
import java.util.zip.GZIPOutputStream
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

    /** The map and the router: every answer comes later, as in the app. */
    private inner class Road(val km: Int) : PhoneMap {
        val stops = ArrayList<PhonePoint>()
        val builds = ArrayList<List<String>>()
        var refused = emptySet<String>()
        var needsMaps = false
        var roads = "all"
        var failed = false
        lateinit var phone: VoltPhone
        lateinit var charging: PhoneCharging

        override fun points() = listOf(PhonePoint(45.0, 2.0, "", PhonePointKind.START, 0, false)) +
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
                    phone.routeBuilt(route(km))
                    charging.routeBuilt()
                }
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

    private fun route(km: Int) = DoubleArray((km + 1) * 5) { i ->
        val at = (i / 5).toDouble()
        when (i % 5) {
            0 -> 45.0 + at / KM
            1 -> 2.0
            2 -> at * 1000
            3 -> at * 40
            else -> 50.0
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

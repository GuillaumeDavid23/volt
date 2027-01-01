package fr.hexoria.volt.ev.energy.campaign

import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.ChargeWatch
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The energy campaign: whole trips of cars that use what road tests measured ([ReferenceCar]), against the shipped
 * engine. The five promises checked at every reading are in [problems]; docs/volt/ENERGY_CAMPAIGN.md tells the rest.
 */
class EnergyCampaignTest {
    @After
    fun tearDown() = SimulatedTrip.over()

    private class Car(val name: String, val real: ReferenceCar, val profile: VehicleProfile, val health: Double? = null)

    private val kona = Car("Kona 48", ReferenceCar.KONA_48, VehicleProfile.HYUNDAI_KONA_SX2_48)
    private val e208 = Car("e-208", ReferenceCar.E208, VehicleProfile.PEUGEOT_E208_2020)
    private val cars = listOf(
        kona,
        e208,
        Car(
            "e-208, health 80 % given",
            ReferenceCar.E208.with(usableKwh = 36.0),
            VehicleProfile.PEUGEOT_E208_2020,
            80.0,
        ),
        Car("Kona 48, 20 % more", ReferenceCar.KONA_48.with(excess = 0.2), VehicleProfile.HYUNDAI_KONA_SX2_48),
        Car("Kona 48, 20 % less", ReferenceCar.KONA_48.with(excess = -0.2), VehicleProfile.HYUNDAI_KONA_SX2_48),
    )

    private val found = ArrayList<String>()

    private fun play(name: String, car: Car, story: SimulatedTrip.() -> Unit): SimulatedTrip {
        SimulatedTrip.over()
        return SimulatedTrip(car.real, car.profile, car.health).apply(story).also { trip ->
            val wrong = problems(trip, car)
            println("${if (wrong.isEmpty()) "ok  " else "FAIL"} ${car.name}, $name: ${summary(trip)}")
            wrong.forEach { found += "${car.name}, $name: $it" }
        }
    }

    private fun summary(t: SimulatedTrip): String {
        val level = t.seen.mapNotNull { r -> r.level?.let { it.socPercent - r.truth } }
        val arrival = t.seen.mapNotNull { r -> r.arrival?.let { it.percent - r.truthAtEnd } }
        fun span(v: List<Double>) = if (v.isEmpty()) "none" else "%+.1f..%+.1f".format(v.min(), v.max())
        val warned = t.seen.firstOrNull {
            it.verdict == ChargeWatch.Verdict.PROPOSE
        }?.let { "%.0f %%".format(it.truth) }
        val prudent = t.seen.mapNotNull { r -> r.arrival?.let { it.prudentPercent - r.truthAtEnd } }
        return "${t.seen.size} readings, level ${span(
            level,
        )}, arrival ${span(arrival)}, prudent ${span(prudent)}, warned at ${warned ?: "never"}, " +
            "ends at %.0f %%".format(t.truth)
    }

    private fun problems(t: SimulatedTrip, car: Car) = followed(t) + promised(t, car)

    private fun followed(t: SimulatedTrip): List<String> = listOfNotNull(
        // 1. A level followed by GPS or read on the car is never lost, and neither is the arrival.
        t.seen.firstOrNull { it.gps && (it.level == null || it.arrival == null) }
            ?.let { "no level any more at %.0f km, %.0f %% left".format(it.drivenKm, it.truth) },
        // 2. The level is within the error it announces (the reading itself is rounded).
        t.seen.firstOrNull { r ->
            r.level?.let { it.socPercent - r.truth > (it.uncertaintyPoints ?: LEVEL_POINTS) + ROUNDING } == true
        }?.let { "says %.0f %% for %.0f %% at %.0f km".format(it.level!!.socPercent, it.truth, it.drivenKm) },
        // 3. The arrival never gets better than the truth at once without a reason: a level, a charge, another route.
        t.seen.filter { it.arrival != null }.zipWithNext().firstOrNull { (a, b) ->
            !b.news && b.arrival!!.percent - a.arrival!!.percent > JUMP_POINTS && b.arrival.percent > b.truthAtEnd
        }?.let { (a, b) ->
            "arrival climbs from %.0f to %.0f %% at %.0f km".format(
                a.arrival!!.percent,
                b.arrival!!.percent,
                b.drivenKm,
            )
        },
    )

    private fun promised(t: SimulatedTrip, car: Car): List<String> = listOfNotNull(
        // 4. The prudent arrival, the one that warns, is not above what really happens.
        t.seen.firstOrNull {
            it.arrival != null &&
                it.arrival.prudentPercent > it.truthAtEnd + PRUDENT_POINTS + READ_POINTS
        }
            ?.let {
                "prudent arrival %.0f %% for %.0f %% at %.0f km".format(
                    it.arrival!!.prudentPercent,
                    it.truthAtEnd,
                    it.drivenKm,
                )
            },
        // 5. The arrival shown is not further above than what two road tests of one car may differ by, on what is left
        // to use, plus what this driver uses more than them,
        // plus the error the level announces.
        t.seen.firstOrNull { r ->
            val left = r.truth - r.truthAtEnd
            r.arrival != null &&
                r.arrival.percent > r.truthAtEnd + left * (TESTS_DIFFER + maxOf(car.real.excess, 0.0)) +
                (r.level?.uncertaintyPoints ?: LEVEL_POINTS) + ROUNDING
        }?.let { "shows %.0f %% for %.0f %% at %.0f km".format(it.arrival!!.percent, it.truthAtEnd, it.drivenKm) },
    )

    private fun over() = assertTrue(found.joinToString("\n", "${found.size} wrong\n"), found.isEmpty())

    /** A motorway route this car ends with [atEnd] % from [start] %, the first tenth at the slowest speed measured. */
    private fun route(car: Car, start: Double, atEnd: Double, kmh: Double = 115.0): Array<RouteSegment> {
        val perKm = 0.1 * car.real.points(1.0, 90.0) + 0.9 * car.real.points(1.0, kmh)
        val km = (start - atEnd) / perKm
        return arrayOf(RouteSegment(km * 0.1, 90.0), RouteSegment(km * 0.9, kmh))
    }

    private val starts = listOf(100.0, 90.0, 80.0, 50.0, 30.0, 20.0, 15.0, 10.0)

    /** Never warned for nothing, always warned in time. */
    private fun warnings(t: SimulatedTrip, name: String, start: Double, short: Boolean) {
        val first = t.seen.firstOrNull { it.verdict == ChargeWatch.Verdict.PROPOSE }
        if (short && first == null) found += "$name: runs out without a warning"
        if (short && first != null && first.truth < minOf(start / 2, WARN_BEFORE)) {
            found += "$name: warned at %.0f %% only".format(first.truth)
        }
    }

    @Test
    fun everyStartWithATypedLevel() = everyStart("typed") { type(it) }

    @Test
    fun everyStartWithAnAdapter() = everyStart("adapter") { plug(it) }

    private fun everyStart(source: String, begin: SimulatedTrip.(Double) -> Unit) {
        for (car in cars) {
            for (start in starts) {
                for (short in listOf(false, true)) {
                    val atEnd = if (short) -SHORT_BY else minOf(start / 3, 6.0)
                    val name = "$source ${start.toInt()} %${if (short) ", too far" else ""}"
                    val trip = play(name, car) {
                        begin(start)
                        follow(*route(car, start, atEnd))
                        drive()
                    }
                    warnings(trip, "${car.name}, $name", start, short)
                }
            }
        }
        over()
    }

    @Test
    fun theAdapterIsLostAndComesBack() {
        for (car in cars) {
            play("adapter lost for good at 70 %", car) {
                plug(90.0)
                follow(*route(car, 90.0, 5.0))
                drive(40.0)
                unplug()
                drive()
            }
            play("adapter lost for 60 km, then back", car) {
                plug(90.0)
                follow(*route(car, 90.0, 5.0))
                drive(40.0)
                unplug()
                drive(60.0)
                plug()
                drive()
            }
            play("adapter cut every 10 km", car) {
                plug(80.0)
                follow(*route(car, 80.0, 5.0))
                repeat(8) {
                    drive(10.0)
                    unplug()
                    drive(10.0)
                    plug()
                }
                drive()
            }
        }
        over()
    }

    @Test
    fun theAdapterIsCutForMinutes() {
        for (car in cars) {
            for (minutes in listOf(1, 5, 20)) {
                play("adapter cut $minutes min", car) {
                    plug(90.0)
                    follow(*route(car, 90.0, 5.0))
                    drive(40.0)
                    unplug()
                    drive(minutes / 60.0 * 115)
                    plug()
                    drive()
                }
            }
        }
        over()
    }

    /** Three minutes without a position are a tunnel: the level goes on, a little less sure. */
    @Test
    fun aTunnelDoesNotLoseTheLevel() {
        for (car in cars) {
            play("tunnel of 3 min", car) {
                type(90.0)
                follow(*route(car, 90.0, 5.0))
                drive(30.0)
                blind(3)
                drive()
            }
        }
        over()
    }

    @Test
    fun detoursAndMissedExits() {
        for (car in cars) {
            play("missed exit, 12 km more", car) {
                type(100.0)
                val first = route(car, 100.0, 15.0)
                follow(*first)
                drive(80.0)
                val left = first.sumOf { it.lengthKm } - 80
                follow(RouteSegment(12.0, 90.0), RouteSegment(left, 115.0))
                drive()
            }
            play("route worked out again ten times", car) {
                type(100.0)
                var left = route(car, 100.0, 5.0).sumOf { it.lengthKm }
                repeat(10) {
                    follow(RouteSegment(left, 110.0))
                    drive(10.0)
                    left -= 10
                }
                drive()
            }
        }
        over()
    }

    @Test
    fun theAppIsKilledAndComesBack() {
        for (car in cars) {
            for (km in listOf(20.0, 80.0, 130.0)) {
                play("killed after ${km.toInt()} km, back 3 min later", car) {
                    type(100.0)
                    follow(*route(car, 100.0, 5.0))
                    drive(km)
                    killed(3)
                    drive()
                }
            }
        }
        over()
    }

    @Test
    fun theDriverCorrectsTheLevel() {
        for (car in cars) {
            play("level typed again every 50 km", car) {
                type(100.0)
                follow(*route(car, 100.0, 5.0))
                repeat(3) {
                    drive(50.0)
                    type()
                }
                drive()
            }
        }
        over()
    }

    @Test
    fun chargesOnTheWay() {
        for (car in cars) {
            for ((name, levels) in listOf(
                "one charge, leaves with less" to listOf(90.0),
                "one charge, leaves with more" to listOf(100.0),
                "three charges" to listOf(80.0, 80.0, 60.0),
            )) {
                for (adapter in listOf(false, true)) {
                    play("$name${if (adapter) ", adapter" else ""}", car) {
                        val start = if (levels.first() == 100.0) 60.0 else 100.0
                        if (adapter) plug(start) else type(start)
                        follow(*route(car, start, 10.0))
                        drive()
                        for (level in levels) {
                            charge(level, 25)
                            follow(*route(car, level, 10.0))
                            drive()
                        }
                    }
                }
            }
        }
        over()
    }

    /** A stop added, removed or replaced: what the trip showed of the consumption is not forgotten. */
    @Test
    fun theStopsChangeOnTheWay() {
        for (car in cars) {
            for (adapter in listOf(false, true)) {
                val with = if (adapter) ", adapter" else ""
                play("stops changed three times$with", car) {
                    if (adapter) plug(100.0) else type(100.0)
                    val all = route(car, 100.0, 12.0)
                    follow(*all)
                    drive(60.0)
                    var left = all.sumOf { it.lengthKm } - 60
                    for (detour in listOf(5.0, -3.0, 0.0)) {
                        left += detour
                        changeStops(RouteSegment(left, 110.0))
                        drive(15.0)
                        left -= 15
                    }
                    drive()
                }
                play("charged, then a stop added on leaving$with", car) {
                    if (adapter) plug(100.0) else type(100.0)
                    follow(*route(car, 100.0, 12.0))
                    drive()
                    charge(85.0, 25)
                    val next = route(car, 85.0, 12.0)
                    follow(*next)
                    drive(3.0)
                    changeStops(RouteSegment(next.sumOf { it.lengthKm } + 2, 110.0))
                    drive()
                }
            }
        }
        over()
    }

    /** Ten minutes of town before the motorway: what they cost says little of the rest. */
    @Test
    fun aSlowStart() {
        for (car in cars) {
            for (adapter in listOf(false, true)) {
                play("slow start${if (adapter) ", adapter" else ""}", car) {
                    if (adapter) plug(80.0) else type(80.0)
                    follow(RouteSegment(4.0, 25.0), RouteSegment(4.0, 50.0), *route(car, 72.0, 8.0))
                    drive()
                }
            }
        }
        over()
    }

    /** The level typed at the start was 20 points too high: once corrected, a charge is asked for within minutes. */
    @Test
    fun aCorrectedLevelAsksForACharge() {
        for (car in cars) {
            val trip = SimulatedTrip(car.real, car.profile, car.health).apply {
                type(90.0, real = 70.0)
                follow(*route(car, 90.0, 12.0))
                drive(30.0)
                type()
                drive()
            }
            val told = trip.seen.firstOrNull { it.drivenKm > 30.0 && it.verdict == ChargeWatch.Verdict.PROPOSE }
            assertTrue("${car.name}: ${told?.drivenKm}", told != null && told.drivenKm < 36.0)
            SimulatedTrip.over()
        }
    }

    @Test
    fun hillsAndTown() {
        for (car in listOf(kona, e208)) {
            play("600 m up then down", car) {
                type(80.0)
                follow(
                    RouteSegment(15.0, 45.0),
                    RouteSegment(40.0, 90.0, elevationDeltaM = 600.0),
                    RouteSegment(40.0, 90.0, elevationDeltaM = -600.0),
                    RouteSegment(15.0, 45.0),
                )
                drive()
            }
        }
        over()
    }

    /** Twenty minutes without a position: nobody knows the level any more, and that is what must be said. */
    @Test
    fun aLevelNobodyFollowsIsSaidUnknown() {
        val trip = play("no position for 20 min", kona) {
            type(90.0)
            follow(*route(kona, 90.0, 5.0))
            drive(30.0)
            blind(20)
        }
        val last = trip.seen.last()
        assertTrue("$last", last.level == null && last.arrival == null)
        assertTrue(trip.seen.filter { it.level?.origin == DataOrigin.MEASURED }.isEmpty())
        over()
    }

    private companion object {
        const val LEVEL_POINTS = 2.0
        const val ROUNDING = 1.0

        /** What an arrival may move by between two looks ten seconds apart. */
        const val JUMP_POINTS = 3.0
        const val PRUDENT_POINTS = 2.0

        /** The adapter reads half points: the level itself may be this much too high. */
        const val READ_POINTS = 0.25

        /** As ReferenceConsumptionTest: published tests of one car are up to this far from the engine. */
        const val TESTS_DIFFER = 0.12

        /** The car misses its destination by this much. */
        const val SHORT_BY = 8.0

        /** A warning is of use while there is this much left to reach a charger, or half of what the car left with. */
        const val WARN_BEFORE = 15.0
    }
}

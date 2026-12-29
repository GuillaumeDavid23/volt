package fr.hexoria.volt.ev.energy.campaign

import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Signed error, in points of battery, of the level followed without an adapter and of the arrival announced on leaving
 * a charger. Above the truth is the dangerous side. The truth is published road tests ([ReferenceCar]), never the
 * plan of VoltNav.
 *
 * NORMAL conditions, set before the first run: dry road, 5 to 25 °C, wind up to 25 km/h ahead or behind, up to 4 m of
 * climb or descent per km, 80 to 120 km/h as the route expects, at most 100 km between two levels typed right, health
 * of the battery known. There the error stays within [LIMIT] points of all the road tests of the car taken together,
 * but for [theKonaAt90IsCautious].
 * Two tests of the same car differ by more than that on their own: against each of them only the prudent arrival is
 * held to the truth, and the central one to the worst figure known (docs/volt/ENERGY_CAMPAIGN.md).
 */
class AbsoluteErrorTest {
    @After
    fun tearDown() = SimulatedTrip.over()

    private class Case(val name: String, val real: ReferenceCar, val profile: VehicleProfile)

    private class Road(val name: String, val climbPerKm: Double = 0.0, val headwindKmh: Double = 0.0)

    /** @param prudent the prudent arrival, against the same truth. */
    private class Errors(val name: String, val level: Double, val arrival: Double, val prudent: Double)

    private val e208 = VehicleProfile.PEUGEOT_E208_2020
    private val kona = VehicleProfile.HYUNDAI_KONA_SX2_48

    private val e208Tests = Case("e-208", ReferenceCar.E208_ALL_TESTS, e208)
    private val konaTests = Case("Kona 48", ReferenceCar.KONA_48_ALL_TESTS, kona)
    private val eachTest = listOf(
        Case("e-208 Nyland", ReferenceCar.E208, e208),
        Case("e-208 Supertest", ReferenceCar.E208_SUPERTEST, e208),
        Case("Kona fdrive", ReferenceCar.KONA_48, kona),
        Case("Kona Caradisiac", ReferenceCar.KONA_48_CARADISIAC, kona),
    )

    private val calm = Road("calm")
    private val roads = listOf(
        calm,
        Road("wind ahead", headwindKmh = WIND_KMH),
        Road("wind behind", headwindKmh = -WIND_KMH),
        Road("uphill", climbPerKm = 4.0),
        Road("downhill", climbPerKm = -4.0),
    )

    private val country = listOf(20.0 to 80.0, 60.0 to 90.0)
    private val motorway = listOf(20.0 to 90.0, 60.0 to 115.0)

    private fun play(case: Case, road: Road, legs: List<Pair<Double, Double>>, real: ReferenceCar): Errors {
        SimulatedTrip.over()
        val trip = SimulatedTrip(real, case.profile)
        val leg = legs.map { (km, kmh) -> RouteSegment(km, kmh, road.climbPerKm * km) }
        trip.type(90.0)
        trip.follow(*(leg + leg).toTypedArray())
        trip.drive(LEG_KM)
        val end = trip.seen.last()
        trip.charge(85.0, 25)
        val from = trip.seen.size
        trip.drive()
        val left = trip.seen.drop(from).first { it.arrival != null }
        val errors = Errors(
            "${case.name}, ${road.name}, ${legs.last().second.toInt()} km/h",
            end.level!!.socPercent - end.truth,
            left.arrival!!.percent - left.truthAtEnd,
            left.arrival.prudentPercent - left.truthAtEnd,
        )
        println(
            "%-42s level %+.1f, arrival %+.1f, prudent %+.1f points".format(
                errors.name,
                errors.level,
                errors.arrival,
                errors.prudent,
            ),
        )
        return errors
    }

    private fun play(cases: List<Case>, legs: List<List<Pair<Double, Double>>> = listOf(country, motorway)) =
        cases.flatMap { c ->
            roads.flatMap { r -> legs.map { play(c, r, it, c.real.with(headwindKmh = r.headwindKmh)) } }
        }

    private fun check(errors: List<Errors>, central: ClosedFloatingPointRange<Double>) {
        val all = errors.flatMap { listOf(it.level, it.arrival) }
        println("from %+.1f to %+.1f points".format(all.min(), all.max()))
        val out = errors.filter { it.level !in central || it.arrival !in central || it.prudent > 0 }
        assertTrue(out.joinToString { "${it.name}: ${it.level}, ${it.arrival}, ${it.prudent}" }, out.isEmpty())
    }

    @Test
    fun withinTwoPointsInNormalConditions() =
        check(play(listOf(e208Tests)) + play(listOf(konaTests), listOf(motorway)), -LIMIT..LIMIT)

    /**
     * NOT within the target, on the cautious side: at 14 °C the engine heats the Kona with a resistance, its heater
     * being unknown, and the test at 90 km/h used 14 % less (docs/volt/vehicles/KONA_SX2_48.md §4).
     */
    @Test
    fun theKonaAt90IsCautious() = check(play(listOf(konaTests), listOf(country)), -WORST_KONA_90..LIMIT)

    @Test
    fun againstEachRoadTestThePrudentArrivalHolds() = check(play(eachTest), -WORST_CAUTIOUS..WORST_OPTIMISTIC)

    /** -2 °C, one road test, of the e-208 only. */
    @Test
    fun winter() = check(play(listOf(Case("e-208 at -2", ReferenceCar.E208_WINTER, e208))), -LIMIT..WORST_WINTER)

    /** Heavy rain: what was measured on other cars, added to all the tests together; calm, as they were. */
    @Test
    fun heavyRain() = check(
        listOf(e208Tests, konaTests).map {
            play(Case("${it.name} in rain", it.real, it.profile), calm, motorway, it.real.inHeavyRain())
        },
        -WORST_RAIN..WORST_RAIN,
    )

    private companion object {
        /** Guillaume's target for 6.2. */
        const val LIMIT = 2.0

        /** 25 km/h in the forecast, at 10 m, is about 17.5 at the height of a car. */
        const val WIND_KMH = 17.5
        const val LEG_KM = 80.0
        const val WORST_KONA_90 = 2.8
        const val WORST_CAUTIOUS = 5.0
        const val WORST_OPTIMISTIC = 5.5
        const val WORST_WINTER = 3.0
        const val WORST_RAIN = 2.0
    }
}

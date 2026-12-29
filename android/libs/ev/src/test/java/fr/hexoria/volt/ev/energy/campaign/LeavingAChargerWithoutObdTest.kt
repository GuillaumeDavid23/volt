package fr.hexoria.volt.ev.energy.campaign

import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Seen on the emulator at real speed: without an adapter, the arrival announced on leaving a charger was 2 to 4 points
 * above the plan, and came down on the way. The level was followed as on a flat road without wind, the route was not:
 * the wind the car had not been charged for passed for energy saved. Judged on [ReferenceCar], not on the engine.
 */
class LeavingAChargerWithoutObdTest {
    @After
    fun tearDown() = SimulatedTrip.over()

    private val found = ArrayList<String>()

    private fun climb(perKm: Double, vararg route: RouteSegment) =
        route.map { it.copy(elevationDeltaM = perKm * it.lengthKm) }.toTypedArray()

    /** How far above the truth: the level at the charger, and the arrival announced on leaving it. */
    private class Above(val level: Double, val arrival: Double)

    /** A slower way to the charger, then the motorway, at the speeds the route expects. */
    private fun play(name: String, car: ReferenceCar, profile: VehicleProfile, climbPerKm: Double): Above {
        SimulatedTrip.over()
        val trip = SimulatedTrip(car, profile)
        val before = climb(climbPerKm, RouteSegment(25.0, 80.0), RouteSegment(45.0, 105.0))
        val after = climb(climbPerKm, RouteSegment(15.0, 90.0), RouteSegment(65.0, 112.0))
        trip.type(90.0)
        trip.follow(*before, *after)
        trip.drive(70.0)
        val arrived = trip.seen.last()
        trip.charge(80.0, 25)
        val from = trip.seen.size
        trip.drive()
        val said = trip.seen.drop(from).mapNotNull { it.arrival?.percent }
        val above = Above(arrived.level!!.socPercent - arrived.truth, said.first() - trip.truth)
        println(
            "%s: level %+.1f at the charger, arrival %+.1f on leaving, said %.1f to %.1f after".format(
                name,
                above.level,
                above.arrival,
                said.min(),
                said.max(),
            ),
        )
        if (said.max() - said.min() > SETTLES) found += "$name: arrival from ${said.min()} to ${said.max()}"
        return above
    }

    /** The road tests and the engine already differ on a calm flat road: weather and climbs add little to it. */
    private fun both(name: String, climbPerKm: Double = 0.0, headwindKmh: Double = 0.0) {
        val cars = listOf(
            Triple("Kona 48", ReferenceCar.KONA_48, VehicleProfile.HYUNDAI_KONA_SX2_48),
            Triple("e-208", ReferenceCar.E208, VehicleProfile.PEUGEOT_E208_2020),
        )
        for ((of, real, profile) in cars) {
            val calm = play("$of, calm", real, profile, 0.0)
            val now = play("$of, $name", real.with(headwindKmh = headwindKmh), profile, climbPerKm)
            if (now.level - calm.level > MORE) found += "$of, $name: level at the charger"
            if (now.arrival - calm.arrival > MORE) found += "$of, $name: arrival on leaving"
        }
        assertTrue(found.joinToString("\n"), found.isEmpty())
    }

    @Test
    fun againstTheWind() = both("wind", headwindKmh = 15.0)

    @Test
    fun withTheWind() = both("wind behind", headwindKmh = -15.0)

    @Test
    fun uphill() = both("uphill", climbPerKm = 4.0)

    @Test
    fun downhill() = both("downhill", climbPerKm = -4.0)

    private companion object {
        /** The arrival announced after the charge moves by this much at most, with nothing new on the way. */
        const val SETTLES = 1.5

        /** Points above the truth that the weather or the climbs may add. */
        const val MORE = 2.2
    }
}

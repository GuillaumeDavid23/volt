package fr.hexoria.volt.ev.energy.campaign

/**
 * A car whose battery empties as published road tests say. The energy engine is judged against it, so it uses nothing
 * of that engine: no import of VoltNav's code, no parameter of [fr.hexoria.volt.ev.energy.EnergyParamsCatalog].
 *
 * Between and beyond the speeds measured, the consumption follows a + b v² (rolling, then air) through the slowest and
 * the fastest figure published, plus the [ACCESSORY_W] of electronics and air conditioning, which weigh more the slower
 * the car goes. Below the slowest figure published this is a guess: town figures judge
 * nothing. Climbs add the weight lifted, at the efficiency of a drivetrain; descents give back less.
 *
 * @param usableKwh what this battery really holds, less than the catalogue once aged.
 * @param tempC outside temperature of the road test, which the engine is told as a forecast.
 * @param excess what this driver, this load or this weather uses on top of the published figure: 0.2 is 20 % more.
 */
class ReferenceCar(
    val usableKwh: Double,
    private val massKg: Double,
    private val slow: Published,
    private val fast: Published,
    val tempC: Double,
    val excess: Double = 0.0,
) {
    /** Wind the car drives into, felt by the air part (b v²) alone. */
    var headwindKmh = 0.0
        private set

    /** Battery side consumption at a steady speed, on a flat road. */
    data class Published(val kmh: Double, val whKm: Double)

    private val square = (road(fast) - road(slow)) / (fast.kmh * fast.kmh - slow.kmh * slow.kmh)
    private val constant = road(slow) - square * slow.kmh * slow.kmh

    fun whKm(kmh: Double): Double {
        val air = kmh + headwindKmh
        return (constant + square * air * air + ACCESSORY_W / kmh) * (1 + excess)
    }

    private fun road(p: Published) = p.whKm - ACCESSORY_W / p.kmh

    fun points(km: Double, kmh: Double, climbM: Double = 0.0): Double {
        val lifted = massKg * GRAVITY * climbM / J_PER_KWH
        val slope = if (climbM > 0) lifted / UP_EFFICIENCY else lifted * DOWN_EFFICIENCY
        return (km * whKm(kmh) / WH_PER_KWH + slope) / usableKwh * PERCENT
    }

    fun with(usableKwh: Double = this.usableKwh, excess: Double = this.excess, headwindKmh: Double = 0.0) =
        ReferenceCar(usableKwh, massKg, slow, fast, tempC, excess).also { it.headwindKmh = headwindKmh }

    companion object {
        private const val ACCESSORY_W = 500.0
        private const val GRAVITY = 9.81
        private const val J_PER_KWH = 3_600_000.0
        private const val WH_PER_KWH = 1000.0
        private const val PERCENT = 100.0
        private const val UP_EFFICIENCY = 0.88
        private const val DOWN_EFFICIENCY = 0.65

        /** Bjørn Nyland, e-208 GT, May 2020, about 15 °C: 154 Wh/km at 90 km/h, 241 at 120; 45 kWh used. */
        val E208 = ReferenceCar(45.0, 1530.0, Published(90.0, 154.0), Published(120.0, 241.0), 15.0)

        /**
         * fdrive.cz, Kona 65 kWh 2023 (same body), about 12 °C, both directions: 146.5 Wh/km at 90 km/h, 218.5 at
         * 130. Usable capacity of the 48 kWh version: ev-database, car 1829.
         */
        val KONA_48 = ReferenceCar(48.4, 1690.0, Published(90.0, 146.5), Published(130.0, 218.5), 12.0)
    }
}

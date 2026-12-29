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

    /** What a heavy rain adds at 110 km/h, over the whole trip. */
    var rainWhKm = 0.0
        private set

    /** Battery side consumption at a steady speed, on a flat road. */
    data class Published(val kmh: Double, val whKm: Double)

    private val square = (road(fast) - road(slow)) / (fast.kmh * fast.kmh - slow.kmh * slow.kmh)
    private val constant = road(slow) - square * slow.kmh * slow.kmh

    fun whKm(kmh: Double): Double {
        val air = kmh + headwindKmh
        return (constant + square * air * air + ACCESSORY_W / kmh) * (1 + excess) + rainWhKm
    }

    private fun road(p: Published) = p.whKm - ACCESSORY_W / p.kmh

    fun points(km: Double, kmh: Double, climbM: Double = 0.0): Double {
        val lifted = massKg * GRAVITY * climbM / J_PER_KWH
        val slope = if (climbM > 0) lifted / UP_EFFICIENCY else lifted * DOWN_EFFICIENCY
        return (km * whKm(kmh) / WH_PER_KWH + slope) / usableKwh * PERCENT
    }

    fun with(usableKwh: Double = this.usableKwh, excess: Double = this.excess, headwindKmh: Double = 0.0) =
        ReferenceCar(usableKwh, massKg, slow, fast, tempC, excess).also { it.headwindKmh = headwindKmh }

    /** The same car in a heavy rain, at motorway speeds: nothing was measured slower. */
    fun inHeavyRain() = with().also { it.rainWhKm = HEAVY_RAIN_WH_KM }

    companion object {
        private const val ACCESSORY_W = 500.0

        /**
         * bevolt.com (Automobile Propre), same road at 110 km/h dry then in a heavy rain, air conditioning off, trip
         * computers: +41 Wh/km (Scenic), +41 (e-3008), +39 (Born).
         */
        private const val HEAVY_RAIN_WH_KM = 40.0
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

        /** bevolt.com (Automobile Propre), Supertest of the e-208 46 kWh, September 2022: 22 °C, no wind. */
        val E208_SUPERTEST = ReferenceCar(46.0, 1530.0, Published(110.0, 171.0), Published(130.0, 221.0), 22.0)

        /** fdrive.cz, e-208 GT, winter 2020-21, about -2 °C, both directions, trip computer (240 at 110 km/h). */
        val E208_WINTER = ReferenceCar(46.3, 1530.0, Published(90.0, 204.0), Published(130.0, 296.0), -2.0)

        /** caradisiac.com, Kona 48 kWh of 2023, 16 °C, hardly any wind: 210 at 120 km/h, 230 at 130. */
        val KONA_48_CARADISIAC = ReferenceCar(48.4, 1690.0, Published(120.0, 210.0), Published(130.0, 230.0), 16.0)

        /**
         * Every steady-speed road test found for the car in mild weather, one line through all their figures (least
         * squares on v²): one test alone is up to 14 % away from it. e-208: Nyland (154 at 90, 241 at 120), Supertest
         * (171 at 110, 221 at 130), largus.fr 2022 (233 at 130, 10 to 30 °C).
         */
        val E208_ALL_TESTS = through(
            45.7,
            1530.0,
            18.0,
            Published(90.0, 154.0),
            Published(110.0, 171.0),
            Published(120.0, 241.0),
            Published(130.0, 221.0),
            Published(130.0, 233.0),
        )

        /** The same for the Kona: fdrive (three speeds) and Caradisiac (two). */
        val KONA_48_ALL_TESTS = through(
            48.4,
            1690.0,
            14.0,
            Published(90.0, 146.5),
            Published(110.0, 181.5),
            Published(130.0, 218.5),
            Published(120.0, 210.0),
            Published(130.0, 230.0),
        )

        private fun through(usableKwh: Double, massKg: Double, tempC: Double, vararg tests: Published): ReferenceCar {
            val v2 = tests.map { it.kmh * it.kmh }
            val wh = tests.map { it.whKm }
            val slope = v2.zip(wh).sumOf { (x, y) -> (x - v2.average()) * (y - wh.average()) } /
                v2.sumOf { (it - v2.average()) * (it - v2.average()) }
            fun line(kmh: Double) = Published(kmh, wh.average() + slope * (kmh * kmh - v2.average()))
            return ReferenceCar(usableKwh, massKg, line(90.0), line(130.0), tempC)
        }
    }
}

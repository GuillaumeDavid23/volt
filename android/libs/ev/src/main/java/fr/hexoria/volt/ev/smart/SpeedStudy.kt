package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.RouteSegment
import kotlin.math.min

/**
 * The whole trip worked out again at another speed on the motorway.
 *
 * @param kmh speed on the speedometer; null for the usual one, up to the limits.
 * @param slowedKm motorway driven slower than usual.
 */
data class SpeedOption(val kmh: Int?, val figures: RouteFigures, val slowedKm: Double, val headline: Headline? = null)

/**
 * « At 110 km/h you skip a charge and arrive 6 minutes earlier »: the same road at 120 and 110 km/h where the motorway
 * allows more, everything recomputed (time, energy, charges, cost, arrival). Other roads keep their speed.
 *
 * The router never counts a full 130: it takes [REAL_SHARE] of a limit, for the traffic and the bends
 * (libs/routing, car_model_coefs.hpp). The same share applies to the chosen speed, so 110 km/h on a road limited to
 * 130 is driven here as the router drives a road limited to 110. The minutes lost are those of the two speeds, on top
 * of the arrival announced, which already holds the measured speeds and the toll plazas.
 */
class SpeedStudy(private val work: (List<RouteSegment>, Double) -> RouteFigures) {
    /**
     * The usual speed first, then the slower ones that change something; the list holds only the usual one when the
     * route has too little motorway, or when the map did not say where it is.
     *
     * @param motorway for each segment, whether it is a motorway ([motorwayOf]); null when unknown.
     */
    fun compare(
        segments: List<RouteSegment>,
        motorway: List<Boolean>?,
        etaS: Double,
        planned: RouteFigures,
    ): List<SpeedOption> {
        val usual = SpeedOption(null, planned, 0.0)
        if (motorway == null || motorway.size != segments.size) return listOf(usual)
        val slower = SPEEDS.mapNotNull { kmh ->
            val slowed = slowed(segments, motorway, kmh)
            if (slowed.km < MIN_SLOWED_KM) return@mapNotNull null
            val figures = work(slowed.segments, etaS + slowed.laterS)
            SpeedOption(kmh, figures, slowed.km, Headline.of(figures, planned))
        }
        return listOf(usual) + slower.filter { it.figures.feasible }
    }

    internal class Slowed(val segments: List<RouteSegment>, val km: Double, val laterS: Double)

    companion object {
        val SPEEDS = listOf(120, 110)

        /** What the router drives of a limit on a motorway (121 km/h for 130). */
        const val REAL_SHARE = 0.93
        const val MIN_SLOWED_KM = 10.0
        private const val S_PER_H = 3600.0
        private const val NOISE_KMH = 1.0

        /** A slower speed worth telling: it saves time, a charge, or money. The highest one: the smallest effort. */
        fun advice(options: List<SpeedOption>): SpeedOption? = options.filter { it.kmh != null }.firstOrNull {
            when (val h = it.headline) {
                is Headline.SavesBoth, is Headline.FewerStops, is Headline.SavesTime -> true
                is Headline.SavesMoney -> h.eur >= (h.moreMinutes * MIN_EUR_PER_MIN).coerceAtLeast(MIN_SPEED_EUR)
                else -> false
            }
        }

        /** Slowing down is said for money only when it pays at least the default value of time (30 € an hour). */
        private const val MIN_EUR_PER_MIN = 0.5
        private const val MIN_SPEED_EUR = 2.0

        /** [segments] driven at [kmh] at most on the speedometer, on the motorway only. */
        internal fun slowed(segments: List<RouteSegment>, motorway: List<Boolean>, kmh: Int): Slowed {
            val real = kmh * REAL_SHARE
            var laterS = 0.0
            var km = 0.0
            val out = segments.mapIndexed { i, s ->
                if (!motorway[i] || s.speedKmh <= real + NOISE_KMH) {
                    if (laterS > 0) s.copy(startS = s.startS + laterS) else s
                } else {
                    val start = if (laterS > 0) s.startS + laterS else s.startS
                    km += s.lengthKm
                    laterS += s.lengthKm * (1 / real - 1 / s.speedKmh) * S_PER_H
                    s.copy(startS = start, speedKmh = min(s.speedKmh, real))
                }
            }
            return Slowed(out, km, laterS)
        }

        private const val STRIDE = 5
        private const val ROAD_STRIDE = 2
        private const val MOTORWAY = 1
        private const val M_PER_KM = 1000.0
        private const val MOSTLY = 0.8

        /**
         * Which [segments] are motorway for most of their length, from the arrays of the router
         * ([RoadFigures.of]); null when they do not describe the same route.
         */
        fun motorwayOf(segments: List<RouteSegment>, profile: DoubleArray?, kinds: IntArray?): List<Boolean>? {
            if (profile == null || kinds == null) return null
            val points = profile.size / STRIDE
            if (points < 2 || kinds.size != points * ROAD_STRIDE) return null
            var i = 1
            var endKm = 0.0
            return segments.map { s ->
                val startKm = endKm
                endKm += s.lengthKm
                var onKm = 0.0
                // Points and segments both run along the route: each stretch is read once, the shared ones twice.
                while (i < points) {
                    val from = profile[(i - 1) * STRIDE + 2] / M_PER_KM
                    val to = profile[i * STRIDE + 2] / M_PER_KM
                    if (kinds[i * ROAD_STRIDE] == MOTORWAY) {
                        onKm += (min(to, endKm) - maxOf(from, startKm)).coerceAtLeast(0.0)
                    }
                    if (to >= endKm) break
                    i++
                }
                onKm >= s.lengthKm * MOSTLY
            }
        }
    }
}

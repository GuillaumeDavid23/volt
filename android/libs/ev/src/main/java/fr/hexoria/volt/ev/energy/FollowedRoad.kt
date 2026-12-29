package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteSegment

/**
 * Energy of the stretches driven while nothing reads the battery, counted as the route counts them: same hour, same
 * forecast and wind, same climbs, same heat for a cold cabin.
 *
 * Counted on a flat windless road at the usual temperature of the season, the level fell slower than the route
 * expected on a windy day; the arrival took it for a frugal car and rose by 2 to 4 points after a charge.
 */
class FollowedRoad {
    private class Slope(val mPerKm: Double, val atMs: Long)

    @Volatile
    private var slope: Slope? = null

    /** The stretch of the route the car is on at [nowMs]; null without a route. */
    fun on(next: RouteSegment?, nowMs: Long) {
        slope = next?.takeIf { it.lengthKm > 0 }?.let { Slope(it.elevationDeltaM / it.lengthKm, nowMs) }
    }

    /** [step] just driven, at [nowMs], with what the route knows of the place. */
    fun placed(step: RouteSegment, env: EnergyEnvironment, nowMs: Long): RouteSegment {
        val climb = slope?.takeIf { nowMs - it.atMs in 0..SLOPE_HOLDS_MS }?.mPerKm ?: 0.0
        // 0 is the start of a route, which counts the whole warm-up of the cabin.
        val sinceS = ((nowMs - env.departureMs) / MS_PER_S).takeIf { it != 0.0 } ?: Double.NaN
        return step.copy(elevationDeltaM = climb * step.lengthKm, startS = sinceS)
    }

    @Volatile
    private var drivenAtMs = 0L

    /** When the cabin last had to be warmed; null: at the start of the guidance. */
    @Volatile
    private var coldAtMs: Long? = null

    /** The guidance starts or ends. */
    fun reset() {
        slope = null
        drivenAtMs = 0L
        coldAtMs = null
    }

    /** The car drives at [nowMs]. After a long pause the cabin is warmed again, as at the start. */
    fun drives(step: RouteSegment, nowMs: Long) {
        if (step.speedKmh < DRIVING_KMH) return
        if (cooled(nowMs)) coldAtMs = nowMs
        drivenAtMs = nowMs
    }

    private fun cooled(nowMs: Long) = drivenAtMs != 0L && nowMs - drivenAtMs >= COOLED_MS

    /** Heat the cabin still needs at [nowMs], [next] being the road from there. */
    fun warmUpLeftKwh(est: EnergyConsumptionEstimator, next: RouteSegment, nowMs: Long): Double =
        warmUpLeftKwh(est, next, nowMs, if (cooled(nowMs)) nowMs else coldAtMs ?: est.environment.departureMs)

    /** The part of it spent while driving [step]. */
    fun warmUpKwh(est: EnergyConsumptionEstimator, step: RouteSegment, nowMs: Long): Double {
        val tookMs = (step.lengthKm / step.speedKmh * MS_PER_H).toLong()
        val from = coldAtMs ?: est.environment.departureMs
        return warmUpLeftKwh(est, step, nowMs - tookMs, from) - warmUpLeftKwh(est, step, nowMs, from)
    }

    companion object {
        /** A parked car has lost most of its heat by then: a rounded order of magnitude, as [WARM_UP_MS]. */
        private const val COOLED_MS = 30 * 60_000L
        private const val DRIVING_KMH = 10.0

        /** The cabin warm-up is spread evenly over this start of a trip: an order of magnitude, a few kW of heating. */
        private const val WARM_UP_MS = 10 * 60_000.0

        /** The guidance looks at the route every few seconds; a route no longer looked at says nothing of the place. */
        private const val SLOPE_HOLDS_MS = 30_000L
        private const val MS_PER_S = 1000.0
        private const val MS_PER_H = 3_600_000.0

        /**
         * Heat the cabin still needs in guidance: the warm-up the preparation counted at the start of the route.
         * Dropped when guidance started, it made the arrival a point better there than in the preparation, which
         * counts it itself ([EnergyEnvironment.cabinCold]).
         */
        private fun warmUpLeftKwh(
            est: EnergyConsumptionEstimator,
            next: RouteSegment,
            nowMs: Long,
            fromMs: Long,
        ): Double {
            val env = est.environment
            if (est.physics == null || env.cabinCold) return 0.0
            val left = 1 - (nowMs - fromMs).coerceAtLeast(0L) / WARM_UP_MS
            if (left <= 0) return 0.0
            val start = next.copy(startS = 0.0)
            return left * (est.withEnvironment(env.copy(cabinCold = true)).segmentKwh(start) - est.segmentKwh(start))
        }
    }
}

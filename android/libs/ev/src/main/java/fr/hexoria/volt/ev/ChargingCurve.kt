package fr.hexoria.volt.ev

import kotlin.math.max
import kotlin.math.min

/**
 * Max DC power the car accepts as a function of SoC, linear between points.
 *
 * @param points (socPercent, kW) pairs, sorted by SoC, covering 0..100.
 */
class ChargingCurve(val points: List<Pair<Double, Double>>) {
    init {
        require(points.size >= 2) { "Need at least two points" }
        require(points.zipWithNext().all { (a, b) -> a.first < b.first }) { "Points must be sorted by SoC" }
        require(points.first().first <= 0.0 && points.last().first >= 100.0) { "Curve must cover 0..100 %" }
    }

    /** Highest power on the curve: what the car can take at best, whatever the station. */
    val peakKw: Double = points.maxOf { it.second }

    fun powerKw(socPercent: Double): Double {
        val soc = socPercent.coerceIn(0.0, 100.0)
        val upper = points.indexOfFirst { it.first >= soc }
        if (upper <= 0) return points.first().second
        val (s0, p0) = points[upper - 1]
        val (s1, p1) = points[upper]
        return p0 + (p1 - p0) * (soc - s0) / (s1 - s0)
    }

    /**
     * Charging time in seconds from [fromSoc] to [toSoc], limited by the station power.
     * Integrated in 0.5 % steps: precise enough for planning and cheap.
     */
    fun chargeTimeS(fromSoc: Double, toSoc: Double, usableCapacityKwh: Double, stationMaxKw: Double): Double {
        if (toSoc <= fromSoc) return 0.0
        var seconds = 0.0
        var soc = fromSoc
        while (soc < toSoc) {
            val next = min(soc + STEP, toSoc)
            val kw = max(min(powerKw((soc + next) / 2), stationMaxKw), MIN_POWER_KW)
            val kwh = (next - soc) / 100.0 * usableCapacityKwh
            seconds += kwh / kw * 3600.0
            soc = next
        }
        return seconds
    }

    override fun equals(other: Any?): Boolean = other is ChargingCurve && other.points == points

    override fun hashCode(): Int = points.hashCode()

    private companion object {
        const val STEP = 0.5
        const val MIN_POWER_KW = 0.5
    }
}

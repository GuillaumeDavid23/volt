package fr.hexoria.volt.ev.energy

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * What one trip said about a vehicle's displayed level, against the energy measured apart (voltage × current).
 *
 * @param hiddenPoints the furthest the level strayed from the energy used, points; positive: it fell too slowly.
 * @param kwhPerPoint energy behind one displayed point over the trip.
 * @param stepPoints usual size of a level change, and [changeEveryS] the usual time between two.
 */
data class GaugeTrip(
    val hiddenPoints: Double,
    val kwhPerPoint: Double,
    val stepPoints: Double,
    val changeEveryS: Double,
)

/**
 * How far the displayed level of ONE vehicle strays from the energy really used after a rest. Every maker filters its
 * gauge its own way: what was seen on one car says nothing about another, so an unknown car starts with a plain doubt
 * of [UNKNOWN_POINTS] that its level falls too slowly, and its own trips replace it. That it falls too fast is never
 * supposed, only learned: it would put a real extra consumption down to the gauge and hide it from the driver. Without
 * a meter nothing is ever learned here.
 */
data class GaugeBehaviour(val trips: List<GaugeTrip> = emptyList()) {
    /** Energy used the level may not show yet (1 sigma, points): the car's trips, the doubt as [PRIOR_TRIPS] more. */
    val lagPoints: Double get() = sigma(UNKNOWN_POINTS) { it.coerceAtLeast(0.0) }.coerceIn(MIN_POINTS, MAX_POINTS)

    /** The other way, energy the level shows as used too early: only what this car's own trips said, 0 before them. */
    val leadPoints: Double get() = sigma(0.0) { it.coerceAtMost(0.0) }.coerceAtMost(MAX_POINTS)

    private fun sigma(doubt: Double, part: (Double) -> Double): Double {
        val own = trips.sumOf { trip -> part(trip.hiddenPoints).let { it * it } }
        return sqrt((own + doubt * doubt * PRIOR_TRIPS) / (trips.size + PRIOR_TRIPS))
    }

    /** [trip] added when it is plausible, else unchanged. */
    fun plus(trip: GaugeTrip): GaugeBehaviour =
        if (abs(trip.hiddenPoints) <= MAX_POINTS) GaugeBehaviour((trips + trip).takeLast(MAX_TRIPS)) else this

    companion object {
        /** A displayed level nobody checked: about a point. */
        const val UNKNOWN_POINTS = 1.0
        const val PRIOR_TRIPS = 2
        const val MIN_POINTS = 0.2

        /** Beyond this the level and the meter do not speak of the same trip. */
        const val MAX_POINTS = 3.0
        const val MAX_TRIPS = 20

        /** What the level hides after a rest fades over about this many points driven. */
        const val DECAY_POINTS = 3.25
    }
}

/**
 * Compares, over one trip, the level read on the car with the energy counted by voltage × current. [finish] gives
 * nothing when the trip was too short, the level rose (a charge, a long descent) or the meter missed a part: a gauge
 * is judged on complete evidence or not at all.
 */
class GaugeWatch {
    private class Reading(val atMs: Long, val soc: Double, val meterKwh: Double)

    private val changes = ArrayList<Reading>()
    private var lowest = Double.MAX_VALUE
    private var usable = true
    private var last: ObservedEnergy? = null

    /** A level MEASURED on the car at [atMs], with the meter at that moment. */
    @Synchronized
    fun observe(soc: Double, atMs: Long, meter: ObservedEnergy?) {
        if (meter == null || !soc.isFinite() || !meter.netKwh.isFinite()) return
        last = meter
        val previous = changes.lastOrNull()
        if (previous != null && (soc == previous.soc || atMs <= previous.atMs)) return
        lowest = minOf(lowest, soc)
        if (soc > lowest + InTripEnergy.CHARGE_POINTS || changes.size >= MAX_READINGS) usable = false
        if (usable) changes += Reading(atMs, soc, meter.netKwh)
    }

    /** The trip ended: what it said, or null; the next trip starts afresh. */
    @Synchronized
    fun finish(): GaugeTrip? {
        val trip = if (usable) judge() else null
        changes.clear()
        lowest = Double.MAX_VALUE
        usable = true
        last = null
        return trip
    }

    private fun judge(): GaugeTrip? {
        val meter = last ?: return null
        if (changes.size < MIN_READINGS) return null
        val step = median(changes.zipWithNext { a, b -> abs(b.soc - a.soc) })
        // The first reading of a coarse gauge falls anywhere inside a step; its changes are exact.
        val seen = if (step >= InTripEnergy.FINE_STEP_POINTS) changes.drop(1) else changes
        val first = seen.first()
        val end = seen.last()
        val drop = first.soc - end.soc
        val kwh = end.meterKwh - first.meterKwh
        val precise = meter.coverage >= MIN_COVERAGE && (meter.sigmaKwh ?: 0.0) <= MAX_SIGMA_SHARE * kwh
        if (drop < MIN_DROP_POINTS || kwh <= 0 || !precise) return null
        val perPoint = kwh / drop
        val hidden = seen.map { (it.meterKwh - first.meterKwh) / perPoint - (first.soc - it.soc) }.maxBy { abs(it) }
        val everyS = median(seen.zipWithNext { a, b -> (b.atMs - a.atMs) / MS_PER_S })
        return GaugeTrip(hidden, perPoint, step, everyS)
    }

    private fun median(values: List<Double>) = values.sorted()[values.size / 2]

    private companion object {
        /** Twice what a gauge may hide: below, its lag and a real change of consumption look alike. */
        const val MIN_DROP_POINTS = 8.0
        const val MIN_COVERAGE = 0.95
        const val MAX_SIGMA_SHARE = 0.05
        const val MIN_READINGS = 3
        const val MAX_READINGS = 5_000
        const val MS_PER_S = 1000.0
    }
}

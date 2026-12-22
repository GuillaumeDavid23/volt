package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.range.FuelSample
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * What is in the tank of one vehicle: the last level somebody confirmed (typed, read on the car, or a full tank),
 * less what the model says was burnt since. Immutable; the app keeps [encode] with the vehicle.
 *
 * @param liters level when it was confirmed, at [atMs], with its [provenance].
 * @param usedLiters burnt since by the model, learned part included; [km] driven since.
 * @param full what happened since the last full tank, null before the first one.
 */
data class FuelTank(
    val liters: Double? = null,
    val provenance: Provenance = Provenance.UNKNOWN,
    val atMs: Long = 0,
    val usedLiters: Double = 0.0,
    val km: Double = 0.0,
    val full: SinceFull? = null,
) {
    /** [modelLiters] without anything learned: what the pump is compared with. */
    data class SinceFull(val odometerKm: Double?, val km: Double, val modelLiters: Double, val addedLiters: Double)

    /** Level now: the confirmed one until the car moves, an estimate after that. Null when nobody ever gave one. */
    fun level(): Sourced<Double>? {
        val confirmed = liters ?: return null
        if (km < STILL_KM) return Sourced(confirmed, provenance, asOfMs = atMs)
        return Sourced(max(0.0, confirmed - usedLiters), Provenance.ESTIMATED, asOfMs = atMs)
    }

    fun drove(km: Double, liters: Double, modelLiters: Double): FuelTank = copy(
        usedLiters = usedLiters + liters,
        km = this.km + km,
        full = full?.let { it.copy(km = it.km + km, modelLiters = it.modelLiters + modelLiters) },
    )

    /** A level the driver typed or the car gave. An estimate or a simulation confirms nothing. */
    fun confirmed(level: Double, from: Provenance, nowMs: Long): FuelTank {
        if (level < 0 || (from != Provenance.MANUAL && from != Provenance.MEASURED)) return this
        return copy(liters = level, provenance = from, atMs = nowMs, usedLiters = 0.0, km = 0.0)
    }

    /**
     * [added] litres at the pump. [toFull] with the [odometerKm] of both full tanks also gives the real consumption in
     * between, returned as a sample to learn from. Only when VoltNav saw nearly all of that driving: litres burnt
     * without the app would otherwise pass for a thirsty car.
     */
    fun filled(
        added: Double,
        toFull: Boolean,
        capacity: Double?,
        odometerKm: Double?,
        nowMs: Long,
    ): Pair<FuelTank, FuelSample?> {
        if (added <= 0) return this to null
        val total = level()?.let { it.value + added }
        val pumped = full?.let { it.copy(addedLiters = it.addedLiters + added) }
        if (!toFull) {
            val next = copy(
                liters = total?.let { min(it, capacity ?: it) },
                provenance = level()?.provenance ?: Provenance.UNKNOWN,
                atMs = nowMs,
                usedLiters = 0.0,
                km = 0.0,
                full = pumped,
            )
            return next to null
        }
        val next = FuelTank(
            liters = capacity ?: total,
            provenance = if (capacity != null) Provenance.MANUAL else Provenance.ESTIMATED,
            atMs = nowMs,
            full = SinceFull(odometerKm, 0.0, 0.0, 0.0),
        )
        return next to pumped?.let { sample(it, odometerKm) }
    }

    private fun sample(since: SinceFull, odometerKm: Double?): FuelSample? {
        val real = (odometerKm ?: return null) - (since.odometerKm ?: return null)
        val seen = since.km / real
        if (real <= 0 || seen !in MIN_SEEN..MAX_SEEN) return null
        return FuelSample(real, since.addedLiters, since.modelLiters / seen)
    }

    fun encode(): String = listOf(
        liters,
        provenance.name,
        atMs,
        usedLiters,
        km,
        full?.odometerKm,
        full?.km,
        full?.modelLiters,
        full?.addedLiters,
    ).joinToString(";") {
        when (it) {
            null -> ""
            is Double -> String.format(Locale.ROOT, "%.4f", it)
            else -> it.toString()
        }
    }

    companion object {
        /** Under this the car has not really moved. */
        const val STILL_KM = 1.0

        /** Share of the odometer distance VoltNav must have seen to learn from a full tank. */
        const val MIN_SEEN = 0.9
        const val MAX_SEEN = 1.1
        private const val FIELDS = 9

        fun decode(text: String?): FuelTank {
            val f = text?.split(';')?.takeIf { it.size == FIELDS } ?: return FuelTank()
            val n = f.map { it.toDoubleOrNull() }
            val km = n[6]
            val model = n[7]
            val added = n[8]
            return FuelTank(
                liters = n[0],
                provenance = Provenance.entries.firstOrNull { it.name == f[1] } ?: Provenance.UNKNOWN,
                atMs = f[2].toLongOrNull() ?: 0,
                usedLiters = n[3] ?: 0.0,
                km = n[4] ?: 0.0,
                full = if (km == null || model == null || added == null) null else SinceFull(n[5], km, model, added),
            )
        }
    }
}

/**
 * Turns GPS fixes into stretches of about 1 km at their real mean speed, stops included: the fuel model already
 * counts the slowdowns such a mean stands for, so it must not see every acceleration again.
 */
class DrivenStretches(private val onStretch: (km: Double, speedKmh: Double) -> Unit) {
    private var lastMs: Long? = null
    private var km = 0.0
    private var hours = 0.0

    fun onFix(speedMps: Double, timeMs: Long) {
        val dt = timeMs - (lastMs ?: timeMs)
        lastMs = timeMs
        if (!speedMps.isFinite() || speedMps < 0 || dt !in 1..MAX_GAP_MS) return
        km += speedMps * dt / MM_PER_KM
        hours += dt / MS_PER_H
        if (km >= STRETCH_KM) flush()
    }

    /** The trip ended: what is left counts too, unless the car hardly moved. */
    fun flush() {
        if (km > MIN_KM) onStretch(km, km / hours)
        km = 0.0
        hours = 0.0
    }

    private companion object {
        const val STRETCH_KM = 1.0
        const val MIN_KM = 0.05
        const val MAX_GAP_MS = 10_000L
        const val MM_PER_KM = 1e6
        const val MS_PER_H = 3_600_000.0
    }
}

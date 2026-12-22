package fr.hexoria.volt.ev.energy

import kotlin.math.abs

/**
 * What a guidance screen was last given: the engine's own pair and the steadied one really shown, from one reading.
 *
 * @param socPercent the level it was worked out from.
 */
data class ShownArrival(
    val atMs: Long,
    val rawCentralPercent: Double,
    val rawPrudentPercent: Double,
    val centralPercent: Double,
    val prudentPercent: Double,
    val socPercent: Double,
)

/**
 * Keeps the arrival shown in guidance from flickering (Alpha 4.5.3): a new central or prudent figure replaces the
 * shown one only when it moved by at least [DEADBAND_POINTS]. The figures are shown to the point, and the evidence
 * read while driving (an OBD2 level to the hundredth, the route ahead cut in 1 km segments) makes them wander by a few
 * tenths: without it « 23 % » and « 24 % » would alternate on a value near 23.5, and the low-battery state with it.
 * A real change (a point or more) passes at once; a new route or a new trip starts again from the next figure.
 */
class SteadyArrival {
    private var central = Double.NaN
    private var prudent = Double.NaN

    /** The figures to show for a new [newCentral] / [newPrudent] pair. */
    @Synchronized
    fun steady(newCentral: Double, newPrudent: Double): Pair<Double, Double> {
        if (!newCentral.isFinite() || !newPrudent.isFinite()) return newCentral to newPrudent
        if (!central.isFinite() || abs(newCentral - central) >= DEADBAND_POINTS) central = newCentral
        if (!prudent.isFinite() || abs(newPrudent - prudent) >= DEADBAND_POINTS) prudent = newPrudent
        // The prudent figure is never above the central one, whatever each held.
        return central to minOf(prudent, central)
    }

    @Synchronized
    fun reset() {
        central = Double.NaN
        prudent = Double.NaN
    }

    companion object {
        /** Above the few tenths of wander, under the point the screens show. */
        const val DEADBAND_POINTS = 0.6
    }
}

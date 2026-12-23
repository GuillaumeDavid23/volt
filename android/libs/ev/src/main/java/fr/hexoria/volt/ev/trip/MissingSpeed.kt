package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.Geo

/**
 * The speed of the positions that come without one (network, some car units), from the distance between them. Only
 * what is beyond both accuracies counts, so an indoor position that jumps around is never a car driving away.
 */
class MissingSpeed {
    private data class From(val atMs: Long, val lat: Double, val lon: Double, val accuracyM: Double)

    private var from: From? = null

    /** Speed in m/s since the last useful position, null while it is not clear yet. [atMs] is monotonic. */
    fun onFix(atMs: Long, lat: Double, lon: Double, accuracyM: Double): Double? {
        val here = From(atMs, lat, lon, accuracyM)
        val before = from
        val elapsedMs = before?.let { atMs - it.atMs } ?: 0L
        if (before == null || elapsedMs <= 0) {
            from = here
            return null
        }
        val movedM = Geo.distanceKm(before.lat, before.lon, lat, lon) * M_PER_KM - before.accuracyM - accuracyM
        val speed = movedM.coerceAtLeast(0.0) * MS_PER_S / elapsedMs
        if (speed < LevelWatch.MOVING_MPS && elapsedMs < STILL_AFTER_MS) return null
        from = here
        return speed
    }

    /** A position with its own speed came: the next one without is not compared with an old one. */
    fun reset() {
        from = null
    }

    private companion object {
        const val M_PER_KM = 1000.0
        const val MS_PER_S = 1000.0

        /** Not clearly moving for this long: standing still, or too slow to tell. */
        const val STILL_AFTER_MS = 30_000L
    }
}

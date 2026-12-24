package fr.hexoria.volt.ev.nearest

/**
 * The position a « nearest » request is computed from, taken once on the main thread with the vehicle, so that a
 * later fix or a vehicle changed meanwhile cannot mix into one answer.
 *
 * @param accuracyM horizontal accuracy, null when the provider gives none.
 * @param ageMs age of the fix when the request starts.
 */
data class NearestFix(
    val lat: Double,
    val lon: Double,
    val accuracyM: Double?,
    val ageMs: Long,
    val bearingDeg: Double?,
    val speedKmh: Double?,
) {
    /** Too old or too vague to choose stops around: the map search instead. */
    val usable: Boolean get() = ageMs in 0..MAX_AGE_MS && (accuracyM == null || accuracyM <= MAX_ACCURACY_M)

    /** The heading only for a recent fix: at 90 km/h a 10 s old bearing is 250 m behind. */
    val heading: Heading?
        get() = if (ageMs <= HEADING_AGE_MS && bearingDeg != null && speedKmh != null) {
            Heading(bearingDeg, speedKmh)
        } else {
            null
        }

    /** Minutes to show next to the title when the fix is not fresh, null when it is. */
    val staleMinutes: Int?
        get() = if (ageMs > FRESH_MS) ((ageMs + MS_PER_MIN / 2) / MS_PER_MIN).toInt().coerceAtLeast(1) else null

    companion object {
        const val MAX_AGE_MS = 120_000L
        const val MAX_ACCURACY_M = 1_000.0
        const val HEADING_AGE_MS = 10_000L
        const val FRESH_MS = 30_000L
        private const val MS_PER_MIN = 60_000L
    }
}

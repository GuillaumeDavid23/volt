package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.Geo

/**
 * Whether the car left the charger while a charging session is still open, kept until the guidance uses it: the car
 * may leave while the route is still being prepared, after the app was killed during the charge. One per session
 * ([startMs]), fed with every GPS fix. Coming back to the charger cancels it: the driver may have moved without the
 * car. Pure and saved as text ([encode]).
 */
class ChargeDeparture(val startMs: Long) {
    private var lat: Double? = null
    private var lon: Double? = null
    private var seenThereMs: Long? = null
    private var fastFixes = 0
    private var firstFastMs = 0L

    /** Since when positions too poor to tell a speed are far from the charger, null when they are not. */
    var awaySinceMs: Long? = null
        private set

    /** When the car left, null while it charges. */
    var leftAtMs: Long? = null
        private set

    /** The level estimated when it left, without the charge: what was used since is counted from it. */
    var percentWhenLeft: Double? = null
        private set

    /** @param percent the current estimate, which knows nothing of the charge. */
    fun onFix(fix: LevelWatch.Fix, percent: Double?) {
        if (fix.speedMps < LevelWatch.MOVING_MPS) {
            val wasFast = fastFixes > 0
            fastFixes = 0
            onSlow(fix, wasFast, percent)
            return
        }
        if (fastFixes++ == 0) firstFastMs = fix.atMs
        if (fastFixes < LevelWatch.MOVING_FIXES || leftAtMs != null) return
        // Found driving further away: it left unseen, after the last time it was seen at the charger.
        val unseen = seenThereMs?.takeIf {
            awayKm(fix.lat, fix.lon).let { km ->
                km != null &&
                    km > LevelWatch.LEFT_WITHIN_KM
            }
        }
        left(unseen ?: firstFastMs, percent)
    }

    /**
     * A position that tells no speed: it never says that the car left, only that it may have ([awaySinceMs]), which the
     * driver is asked to settle.
     */
    fun onUnclear(atMs: Long, atLat: Double, atLon: Double) {
        if (leftAtMs != null) return
        val km = awayKm(atLat, atLon) ?: return
        awaySinceMs = if (km > LevelWatch.LEFT_WITHIN_KM) awaySinceMs ?: atMs else null
    }

    /** Seen at the charger in the last minutes, and not leaving: it can still be plugged in. */
    fun stillThere(nowMs: Long): Boolean {
        val seen = seenThereMs ?: return false
        return leftAtMs == null && awaySinceMs == null && nowMs - seen <= LevelWatch.BACK_GAP_MS
    }

    private fun left(atMs: Long, percent: Double?) {
        leftAtMs = maxOf(startMs, atMs)
        percentWhenLeft = percent
        awaySinceMs = null
    }

    private fun onSlow(fix: LevelWatch.Fix, wasFast: Boolean, percent: Double?) {
        val km = awayKm(fix.lat, fix.lon)
        if (km == null) {
            if (leftAtMs != null) return
            lat = fix.lat
            lon = fix.lon
        } else if (leftAtMs != null) {
            // Gone: a red light down the road is not the charger again.
            if (km > BACK_KM) return
        } else if (km > LevelWatch.SAME_PLACE_KM) {
            // It drove, and stands elsewhere: a red light before enough fast positions came.
            if (wasFast) left(firstFastMs, percent)
            return
        }
        seenThereMs = fix.atMs
        awaySinceMs = null
        leftAtMs = null
        percentWhenLeft = null
    }

    private fun awayKm(atLat: Double, atLon: Double): Double? {
        val fromLat = lat ?: return null
        val fromLon = lon ?: return null
        return Geo.distanceKm(fromLat, fromLon, atLat, atLon)
    }

    /** Where the car was plugged in, null before the first position there and once the car has, or may have, left. */
    fun spot(): Pair<Double, Double>? {
        if (leftAtMs != null || awaySinceMs != null) return null
        return lat?.let { a -> lon?.let { a to it } }
    }

    /** Points used on the road since the car left, from the [percent] estimated now. */
    fun usedSince(percent: Double?): Double {
        val before = percentWhenLeft ?: return 0.0
        return (before - (percent ?: before)).coerceAtLeast(0.0)
    }

    /** The last time at the charger is saved to the minute before: the text changes, and is written, once a minute. */
    fun encode(): String {
        val seenMs = seenThereMs?.let { maxOf(startMs, it - it % SEEN_EVERY_MS) }
        // The fast positions count until the departure is certain: killed in between, it is not forgotten.
        val leaving = leftAtMs == null && fastFixes > 0
        val fast = listOf(fastFixes.takeIf { leaving }, firstFastMs.takeIf { leaving }, awaySinceMs)
        return (listOf(startMs, lat, lon, leftAtMs, percentWhenLeft, seenMs) + fast)
            .joinToString(";") { "${it ?: ""}" }
    }

    companion object {
        private const val FIELDS = 9

        /** Saved before the fast positions were. */
        private const val OLD_FIELDS = 6

        /** Back at the charger itself, not merely in its street. */
        private const val BACK_KM = 0.1
        private const val FAST = 6
        private const val SEEN_EVERY_MS = 60_000L

        /** The departure saved for the session started at [startMs]; another session's says nothing about it. */
        fun decode(text: String?, startMs: Long): ChargeDeparture {
            val departure = ChargeDeparture(startMs)
            val f = text?.split(";")
                ?.takeIf { (it.size == FIELDS || it.size == OLD_FIELDS) && it[0].toLongOrNull() == startMs }
                ?: return departure
            departure.lat = f[1].toDoubleOrNull()
            departure.lon = f[2].toDoubleOrNull()
            departure.leftAtMs = f[3].toLongOrNull()
            departure.percentWhenLeft = f[4].toDoubleOrNull()
            departure.seenThereMs = f[5].toLongOrNull()
            departure.fastFixes = f.getOrNull(FAST)?.toIntOrNull() ?: 0
            departure.firstFastMs = f.getOrNull(FAST + 1)?.toLongOrNull() ?: 0L
            departure.awaySinceMs = f.getOrNull(FAST + 2)?.toLongOrNull()
            return departure
        }
    }
}

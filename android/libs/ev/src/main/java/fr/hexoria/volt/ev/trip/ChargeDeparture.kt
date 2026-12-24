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

    /** When the car left, null while it charges. */
    var leftAtMs: Long? = null
        private set

    /** The level estimated when it left, without the charge: what was used since is counted from it. */
    var percentWhenLeft: Double? = null
        private set

    /** @param percent the current estimate, which knows nothing of the charge. */
    fun onFix(fix: LevelWatch.Fix, percent: Double?) {
        if (fix.speedMps < LevelWatch.MOVING_MPS) {
            fastFixes = 0
            onSlow(fix)
            return
        }
        if (fastFixes++ == 0) firstFastMs = fix.atMs
        if (fastFixes < LevelWatch.MOVING_FIXES || leftAtMs != null) return
        // Found driving further away: it left unseen, after the last time it was seen at the charger.
        val unseen = seenThereMs?.takeIf { awayKm(fix).let { km -> km != null && km > LevelWatch.LEFT_WITHIN_KM } }
        leftAtMs = maxOf(startMs, unseen ?: firstFastMs)
        percentWhenLeft = percent
    }

    private fun onSlow(fix: LevelWatch.Fix) {
        val km = awayKm(fix)
        if (km == null) {
            if (leftAtMs != null) return
            lat = fix.lat
            lon = fix.lon
        } else if (km > LevelWatch.SAME_PLACE_KM) {
            return
        }
        seenThereMs = fix.atMs
        leftAtMs = null
        percentWhenLeft = null
    }

    private fun awayKm(fix: LevelWatch.Fix): Double? {
        val fromLat = lat ?: return null
        val fromLon = lon ?: return null
        return Geo.distanceKm(fromLat, fromLon, fix.lat, fix.lon)
    }

    /** Points used on the road since the car left, from the [percent] estimated now. */
    fun usedSince(percent: Double?): Double {
        val before = percentWhenLeft ?: return 0.0
        return (before - (percent ?: before)).coerceAtLeast(0.0)
    }

    /** The last time at the charger is saved to the minute before: the text changes, and is written, once a minute. */
    fun encode(): String {
        val seenMs = seenThereMs?.let { maxOf(startMs, it - it % SEEN_EVERY_MS) }
        return listOf(startMs, lat, lon, leftAtMs, percentWhenLeft, seenMs).joinToString(";") { "${it ?: ""}" }
    }

    companion object {
        private const val FIELDS = 6
        private const val SEEN_EVERY_MS = 60_000L

        /** The departure saved for the session started at [startMs]; another session's says nothing about it. */
        fun decode(text: String?, startMs: Long): ChargeDeparture {
            val departure = ChargeDeparture(startMs)
            val f =
                text?.split(";")?.takeIf { it.size == FIELDS && it[0].toLongOrNull() == startMs } ?: return departure
            departure.lat = f[1].toDoubleOrNull()
            departure.lon = f[2].toDoubleOrNull()
            departure.leftAtMs = f[3].toLongOrNull()
            departure.percentWhenLeft = f[4].toDoubleOrNull()
            departure.seenThereMs = f[5].toLongOrNull()
            return departure
        }
    }
}

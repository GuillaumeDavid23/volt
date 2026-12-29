package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.Geo
import fr.hexoria.volt.ev.SocEstimator
import java.util.Locale

/**
 * Without OBD2, notices when the battery level is worth a question: once after a real stop, never at a red light nor
 * in a jam. Fed with every GPS fix, whether guiding or not; the fixes missing while the app was closed are a stop when
 * the car is still where it was. Pure and saved as text ([encode]), so a night with the app killed is a stop too.
 */
class LevelWatch {
    /** What to ask, see [fr.hexoria.volt.ev.ask.DriverQuestion]. */
    sealed interface Ask {
        /** The level should not have changed much: « toujours à 58 % ? ». */
        data class Confirm(val percent: Double) : Ask

        /** The car stood where it can charge. */
        data class AfterCharge(val beforePercent: Double) : Ask
    }

    /** Where the car stands: how likely a charge there is. */
    enum class Place {
        ORDINARY,

        /** A public station within a few steps. */
        NEAR_STATION,

        /** A charging stop of the route. */
        PLANNED_CHARGE,

        /** Home or work, where the driver said the car charges. */
        USUAL_CHARGE,
    }

    data class Fix(val atMs: Long, val lat: Double, val lon: Double, val speedMps: Double)

    private data class Stop(val sinceMs: Long, val lat: Double, val lon: Double)

    private var stop: Stop? = null
    private var lastFixMs = 0L
    private var fastFixes = 0
    private var askedFor: Long? = null

    /** Since when the car stands still, null while it drives. */
    val stoppedSinceMs: Long? get() = stop?.sinceMs

    /** The same stop, for the level: known before the fix that ends it. */
    val stood: SocEstimator.Stood? get() = stop?.let {
        SocEstimator.Stood(SocEstimator.Position(it.lat, it.lon), it.sinceMs)
    }

    /**
     * One GPS fix. Returns a question at the moment the driver is back: the car leaves, or the app sees it again
     * after [BACK_GAP_MS] without a fix.
     *
     * @param level the last known level, even too old to be used.
     * @param place looked up only at the end of a stop.
     */
    fun onFix(fix: Fix, level: BatteryState?, place: () -> Place): Ask? {
        val gap = fix.atMs - lastFixMs
        lastFixMs = fix.atMs
        val here = stop
        if (fix.speedMps < MOVING_MPS) {
            fastFixes = 0
            if (here == null) {
                stop = Stop(fix.atMs, fix.lat, fix.lon)
                return null
            }
            if (Geo.distanceKm(here.lat, here.lon, fix.lat, fix.lon) > SAME_PLACE_KM) {
                // It drove unseen: that level says nothing any more, the usual question asks for it.
                stop = Stop(fix.atMs, fix.lat, fix.lon)
                return null
            }
            return if (gap >= BACK_GAP_MS) ask(here, fix, level, place) else null
        }
        if (++fastFixes < MOVING_FIXES || here == null) return null
        stop = null
        val near = Geo.distanceKm(here.lat, here.lon, fix.lat, fix.lon) <= LEFT_WITHIN_KM
        return if (near) ask(here, fix, level, place) else null
    }

    private fun ask(stop: Stop, fix: Fix, level: BatteryState?, place: () -> Place): Ask? {
        val duration = fix.atMs - stop.sinceMs
        if (askedFor == stop.sinceMs || duration < SHORTEST_CHARGE_MS || level == null) return null
        if (known(level, stop)) return null
        val ask = when {
            duration >= chargeMs(place()) -> Ask.AfterCharge(level.socPercent)
            duration >= CONFIRM_AFTER_MS && doubtful(level, fix.atMs) -> Ask.Confirm(level.socPercent)
            else -> return null
        }
        askedFor = stop.sinceMs
        return ask
    }

    /** Read on the car, or given by the driver since the car stopped: nothing to ask. */
    private fun known(level: BatteryState, stop: Stop): Boolean {
        val given = level.origin != DataOrigin.ESTIMATED && level.sourceTimeMs >= stop.sinceMs
        return given || level.origin == DataOrigin.SIMULATED
    }

    private fun doubtful(level: BatteryState, nowMs: Long) =
        (level.uncertaintyPoints ?: 0.0) >= DOUBT_POINTS || level.toConfirm || !level.usableAt(nowMs)

    private fun chargeMs(place: Place): Long = when (place) {
        Place.PLANNED_CHARGE -> SHORTEST_CHARGE_MS
        Place.NEAR_STATION -> STATION_CHARGE_MS
        Place.USUAL_CHARGE -> USUAL_CHARGE_MS
        Place.ORDINARY -> Long.MAX_VALUE
    }

    /** Another vehicle: its stop is not this one's. */
    fun reset() {
        stop = null
        fastFixes = 0
        askedFor = null
    }

    fun encode(): String {
        val s = stop ?: return ""
        return String.format(Locale.ROOT, "%d;%.5f;%.5f;%d", s.sinceMs, s.lat, s.lon, askedFor ?: 0L)
    }

    companion object {
        /** About 15 km/h, as [fr.hexoria.volt.ev.DrivingDetector]. */
        const val MOVING_MPS = 4.2
        const val MOVING_FIXES = 3

        /** A few minutes plugged in at a stop planned for it are a charge; next to any station, a longer stop is. */
        const val SHORTEST_CHARGE_MS = 5 * 60_000L
        const val STATION_CHARGE_MS = 15 * 60_000L
        const val USUAL_CHARGE_MS = 60 * 60_000L

        /** A coffee break: long enough to look at the dashboard when leaving. */
        const val CONFIRM_AFTER_MS = 20 * 60_000L

        /** Under this the estimate is as good as the dashboard's rounding: nothing to confirm. */
        const val DOUBT_POINTS = 3.0
        const val BACK_GAP_MS = 5 * 60_000L

        /** Car park, GPS drift indoors. */
        const val SAME_PLACE_KM = 0.3

        /** Three fast fixes after leaving; further, the car already drove unseen. */
        const val LEFT_WITHIN_KM = 1.0
        private const val FIELDS = 4

        fun decode(text: String?): LevelWatch {
            val watch = LevelWatch()
            val f = text?.split(";")?.takeIf { it.size == FIELDS } ?: return watch
            val since = f[0].toLongOrNull() ?: return watch
            val lat = f[1].toDoubleOrNull() ?: return watch
            val lon = f[2].toDoubleOrNull() ?: return watch
            watch.stop = Stop(since, lat, lon)
            watch.lastFixMs = since
            watch.askedFor = f[3].toLongOrNull()?.takeIf { it > 0 }
            return watch
        }
    }
}

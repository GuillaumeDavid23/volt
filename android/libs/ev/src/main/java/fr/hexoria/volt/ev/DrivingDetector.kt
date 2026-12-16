package fr.hexoria.volt.ev

/**
 * Tells from GPS speed whether the car is moving, with or without navigation, so a typed battery level is shortened
 * while driving. Moving after [MOVING_FIXES] fixes above [MOVING_MPS]; parked again after [STOP_MS] without one.
 * Fixes without speed are ignored. Only sees what the phone's location sees (app open or navigating).
 */
class DrivingDetector {
    private var fastFixes = 0
    private var lastFastMs: Long? = null

    /** Current verdict. */
    var driving = false
        private set

    /** Feeds one fix; returns true when [driving] changed. */
    fun onFix(speedMps: Double, timeMs: Long): Boolean {
        if (!speedMps.isFinite() || speedMps < 0) return false
        val before = driving
        if (speedMps >= MOVING_MPS) {
            fastFixes++
            lastFastMs = timeMs
            if (fastFixes >= MOVING_FIXES) driving = true
        } else {
            fastFixes = 0
            if (driving && stoppedLongEnough(timeMs)) driving = false
        }
        return driving != before
    }

    /** A clock that went back counts as "long ago": better parked than stuck in driving. */
    private fun stoppedLongEnough(timeMs: Long): Boolean {
        val last = lastFastMs ?: return true
        return timeMs < last || timeMs - last >= STOP_MS
    }

    companion object {
        /** About 15 km/h: walking or GPS drift stays below. */
        const val MOVING_MPS = 4.2
        const val MOVING_FIXES = 3

        /** Traffic lights and jams do not count as parked. */
        const val STOP_MS = 3 * 60_000L
    }
}

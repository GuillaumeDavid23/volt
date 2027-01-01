package fr.hexoria.volt.app

import android.location.Location
import android.util.Log
import fr.hexoria.volt.ev.SocEstimator

/**
 * Journal of the first positions after VoltNav starts: how old each is and how far from where the car was last seen,
 * never where. Tells why the level of a trip taken up was kept or asked.
 */
internal object VoltFirstPositions {
    private const val TAG = "VoltTrip"
    private const val LINES = 3
    private var written = 0

    fun note(location: Location, ageMs: Long, estimate: SocEstimator) {
        if (written >= LINES) return
        written++
        val seen = estimate.lastSeen?.at
        val far = FloatArray(1)
        if (seen != null) Location.distanceBetween(seen.lat, seen.lon, location.latitude, location.longitude, far)
        val from = if (seen == null) "no last one seen" else "${far[0].toInt()} m from the last one seen"
        val level = estimate.lastBattery
        Log.i(
            TAG,
            "position $written after the start: $ageMs ms old, $from, speed " +
                "${location.hasSpeed()}; level ${level?.socPercent} (unseen ${level?.unseenPoints})",
        )
    }
}

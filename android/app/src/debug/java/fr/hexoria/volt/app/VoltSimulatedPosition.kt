package fr.hexoria.volt.app

import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import app.organicmaps.sdk.location.LocationHelper
import kotlin.math.abs

/**
 * The position given by adb, in the debug build only: the real one is cut in this app alone. Nothing goes through the
 * mock location of Android, which would move the other apps of the phone too.
 *
 * It uses the route simulation of the engine, with no route: that one silences the real provider and says nothing.
 * The position is repeated every second, standing still once no other came for [MOVING_MS]. [ready] is false until the
 * engine can take one: the real position is silent already.
 */
internal class VoltSimulatedPosition(private val helper: LocationHelper, private val ready: () -> Boolean) {
    private val handler = Handler(Looper.getMainLooper())
    private var fix: Location? = null
    private var givenAt = 0L
    private val repeat = Runnable { deliver() }

    /** False when another simulation leads the car (AUTO_DRIVE of the DHU): never two at once. */
    fun put(place: Place): Boolean {
        val last = fix
        if (last == null && runCatching { helper.startNavigationSimulation(emptyArray()) }.isFailure) return false
        fix = Location(PROVIDER).apply {
            latitude = place.lat
            longitude = place.lon
            accuracy = ACCURACY_M
            speed = place.speedMps
            if (last != null) bearing = if (last.distanceTo(this) >= 1) last.bearingTo(this) else last.bearing
        }
        givenAt = SystemClock.elapsedRealtime()
        deliver()
        return true
    }

    /** A tunnel: no position at all, the real one neither, until the next [put]. False when it was not simulated. */
    fun silence(): Boolean {
        handler.removeCallbacks(repeat)
        return fix != null
    }

    /** Gives the real position back; false when it was not simulated. */
    fun off(): Boolean {
        if (fix == null) return false
        handler.removeCallbacks(repeat)
        fix = null
        helper.stopNavigationSimulation()
        return true
    }

    private fun deliver() {
        val now = Location(fix ?: return)
        now.time = System.currentTimeMillis()
        now.elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        if (SystemClock.elapsedRealtime() - givenAt >= MOVING_MS) now.speed = 0f
        if (ready()) helper.onLocationChanged(now) else Log.i(PROVIDER, "waiting for the engine")
        handler.removeCallbacks(repeat)
        handler.postDelayed(repeat, REPEAT_MS)
    }

    data class Place(val lat: Double, val lon: Double, val speedMps: Float)

    companion object {
        /** Also what tools/volt/play_bundle.py looks for in a bundle, where the names of classes are lost. */
        const val PROVIDER = "volt-simulated-position"
        const val REPEAT_MS = 1000L
        const val MOVING_MS = 3000L
        const val ACCURACY_M = 3f
        private const val KNOT_MPS = 0.514444f

        /** « lat,lon » and a speed in knots, as in gps.sh; null when it is not a place. */
        fun place(at: String, knots: Float): Place? {
            val (lat, lon) = at.split(',').map { it.trim().toDoubleOrNull() }.takeIf { it.size == 2 } ?: return null
            if (lat == null || lon == null) return null
            val onEarth = abs(lat) <= 90 && abs(lon) <= 180
            return if (onEarth) Place(lat, lon, knots.coerceAtLeast(0f) * KNOT_MPS) else null
        }
    }
}

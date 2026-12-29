package fr.hexoria.volt.app

import android.content.Context
import android.location.Location
import androidx.core.content.edit
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import fr.hexoria.volt.ev.trip.MealPause
import kotlin.math.roundToLong

/**
 * The time spent eating at the stop [VoltMealPause] added, counted in the arrival before leaving and on the way: the
 * router knows driving time only. Survives VoltNav being closed, as the stop itself does. Main thread.
 */
object VoltMealStay {
    /** What is left of the meal, and where; [point] is null once the car is there. */
    class Ahead(val seconds: Long, val point: RouteMarkData?)

    private data class Kept(val lat: Double, val lon: Double, val stayS: Double, val untilMs: Long)

    private var store: Context? = null
    private var kept: Kept? = null
    private var arrivedMs: Long? = null

    fun init(context: Context) {
        store = context.applicationContext
        kept = prefs()?.getString(STOP, null)?.split('|')?.mapNotNull { it.toDoubleOrNull() }
            ?.takeIf { it.size == FIELDS }?.let { Kept(it[0], it[1], it[2], it[3].toLong()) }
    }

    fun keep(pause: MealPause, nowMs: Long = System.currentTimeMillis()) {
        val k = Kept(pause.lat, pause.lon, pause.stop.stayS, nowMs + KEPT_MS)
        kept = k
        arrivedMs = null
        prefs()?.edit { putString(STOP, "${k.lat}|${k.lon}|${k.stayS}|${k.untilMs}") }
    }

    /** Seconds to add to the arrival; 0 without such a stop. */
    fun seconds(): Long = ahead()?.seconds ?: 0

    /** Null without a meal ahead: none, taken off the route, eaten, or the car drove past it. */
    fun ahead(nowMs: Long = System.currentTimeMillis()): Ahead? {
        val k = kept?.takeIf { nowMs < it.untilMs } ?: return null
        val points = Framework.nativeGetRoutePoints().orEmpty()
            .filter { VoltAutoStops.near(it.mLat, it.mLon, k.lat, k.lon) }
        points.firstOrNull { !it.mIsPassed }?.let {
            arrivedMs = null
            return Ahead(k.stayS.roundToLong(), it)
        }
        if (points.isEmpty() && arrivedMs == null) return null
        val since = arrivedMs ?: nowMs.also { arrivedMs = it }
        val left = k.stayS.roundToLong() - (nowMs - since) / MS_PER_S
        return if (left > 0 && isThere(k)) Ahead(left, null) else null.also { forget() }
    }

    private fun forget() {
        kept = null
        arrivedMs = null
        prefs()?.edit { remove(STOP) }
    }

    private fun isThere(k: Kept): Boolean {
        val car = store?.let(VoltCarPosition::last) ?: return true
        val metres = FloatArray(1)
        Location.distanceBetween(car.latitude, car.longitude, k.lat, k.lon, metres)
        return metres[0] <= THERE_M
    }

    private fun prefs() = store?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val PREFS = "volt_meal_stay"
    private const val STOP = "stop"
    private const val FIELDS = 4

    /** As long as the answer « I want to eat » is kept. */
    private const val KEPT_MS = 12 * 3_600_000L
    private const val THERE_M = 300f
    private const val MS_PER_S = 1000L
}

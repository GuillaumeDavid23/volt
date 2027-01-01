package fr.hexoria.volt.app

import android.content.Context
import android.widget.Toast
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.smart.VoltArriveBy
import fr.hexoria.volt.ev.trip.PlannedDeparture

/**
 * When the trip being prepared starts: now, or the day and time the driver chose. The arrival, the forecasts, the hours
 * of chargers and stations, the tolls and, in the engine, the streets closed at certain hours follow it. What is only
 * known live (traffic, faulty chargers) is left out of a later departure. Changed on the main thread, read on any.
 */
object VoltDeparture {
    @Volatile
    private var chosenMs: Long? = null

    /** Part of the trip's request: a route worked out for another departure is another choice of routes. */
    @Volatile
    internal var key: String = ""
        private set

    /** `Framework.nativeSetVoltDeparture`, replaced by JVM tests. */
    internal var tellEngine: (Long) -> Unit = Framework::nativeSetVoltDeparture

    /** The time chosen, null for now and once it went by. */
    @JvmStatic
    val plannedMs: Long? get() = chosenMs?.takeIf { it > System.currentTimeMillis() }

    @JvmStatic
    val isPlanned: Boolean get() = plannedMs != null

    /** The chosen time while it is ahead, the real one otherwise. */
    @JvmStatic
    fun atMs(): Long = plannedMs ?: System.currentTimeMillis()

    /** How long until then, 0 for a departure now. */
    fun leadS(): Double = (atMs() - System.currentTimeMillis()).coerceAtLeast(0L) / MS_PER_S

    /** [ms] null for now. The route is built and planned again. */
    @JvmStatic
    fun set(ms: Long?) {
        VoltArriveBy.forget()
        move(ms)
    }

    /** As [set], for an arrival the driver asked for. */
    internal fun move(ms: Long?) {
        if (ms == chosenMs) return
        restore(ms)
        RoutingController.get().onRoutingOptionsChanged()
    }

    /** A saved trip opened again with its departure, before its route is asked for. */
    internal fun restore(ms: Long?) {
        keep(ms)
        key = ms?.toString().orEmpty()
    }

    private fun keep(ms: Long?) {
        chosenMs = ms
        tellEngine(ms?.div(MS_PER_S.toLong()) ?: 0L)
    }

    /** Guidance: the trip starts now, on the route already there. Its request stays the same one. */
    internal fun onStarted() {
        if (chosenMs != null) keep(null)
    }

    /** The preparation is over: the next trip leaves now. */
    internal fun forget() {
        VoltArriveBy.forget()
        if (chosenMs != null) keep(null)
        key = ""
    }

    /**
     * « Démarrer » long before the chosen time: a street open tomorrow may be closed now, so the trip is worked out
     * again for now first. True when the start has to wait for it.
     */
    internal fun startsTooEarly(context: Context): Boolean {
        if (leadS() * MS_PER_S <= PlannedDeparture.SAME_TRIP_MS) return false
        set(null)
        Toast.makeText(context, R.string.volt_departure_start_now, Toast.LENGTH_LONG).show()
        return true
    }

    private const val MS_PER_S = 1000.0
}

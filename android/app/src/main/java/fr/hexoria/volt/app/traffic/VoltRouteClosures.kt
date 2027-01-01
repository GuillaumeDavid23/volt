package fr.hexoria.volt.app.traffic

import android.content.Context
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.app.VoltArrivalShift

/**
 * Says that the route on screen goes around a reported closure ([TrafficCenter.avoidedClosuresText]): always while it
 * is prepared, for a moment while driving, where it must not hide what lies ahead. A route ending beside the
 * destination ([VoltArrivalShift]) is told on the same line of the preparation. Main thread only.
 */
object VoltRouteClosures {
    private const val SHOWN_DRIVING_MS = 60_000L

    /** Closures already told in this navigation, and when the last ones were first shown. */
    private val told = mutableSetOf<String>()
    private var sinceMs = 0L

    @JvmStatic
    fun bind(anchor: View, show: Boolean) {
        val line = anchor.rootView.findViewById<TextView>(R.id.volt_route_closure) ?: return
        val ctx = anchor.context
        val text = listOfNotNull(VoltArrivalShift.text(ctx), TrafficCenter.avoidedClosuresText(ctx))
            .takeIf { show && it.isNotEmpty() }?.joinToString("\n")
        line.isVisible = text != null
        if (text != null && line.text.toString() != text) line.text = text
    }

    /** The line of the guidance panel, null most of the time; an event ahead goes before it. */
    @JvmStatic
    fun whileDriving(context: Context): String? {
        val ids = Framework.nativeGetVoltAvoidedClosures()?.toList().orEmpty()
        if (ids.isEmpty()) return null
        val now = SystemClock.elapsedRealtime()
        if (told.addAll(ids)) sinceMs = now
        return if (now - sinceMs < SHOWN_DRIVING_MS) TrafficCenter.avoidedClosuresText(context) else null
    }

    /** The navigation is over: the next one tells them again. */
    @JvmStatic
    fun reset() = told.clear()
}

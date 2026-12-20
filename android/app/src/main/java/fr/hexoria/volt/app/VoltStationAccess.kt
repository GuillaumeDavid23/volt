package fr.hexoria.volt.app

import android.os.SystemClock
import android.util.Log
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.ev.StationAccess
import fr.hexoria.volt.ev.StationOnRoute

/**
 * Planner D1, real access: the stations by a fast road are sent to the router (a router and a thread of their own,
 * route building never waits) when the plan starts, and their measured detours replace the estimates just before the
 * planner runs. Without an answer in time, the estimates and the side rule stay.
 */
internal object VoltStationAccess {
    class Ticket(val id: Long, val asked: List<StationOnRoute>, val sinceMs: Long)

    /** Main thread, on the active route the corridor comes from. Null when nothing is worth asking. */
    fun ask(along: List<StationOnRoute>): Ticket? {
        val asked = StationAccess.candidates(along)
        if (asked.isEmpty()) return null
        val id = Framework.nativeVoltRequestStationAccess(StationAccess.encode(asked), StationAccess.BUDGET_S)
        return if (id == 0L) null else Ticket(id, asked, SystemClock.elapsedRealtime())
    }

    /** Planner thread: [along] with the measured detours of [ticket], or unchanged. */
    fun applied(along: List<StationOnRoute>, ticket: Ticket?): List<StationOnRoute> {
        ticket ?: return along
        val flat = Framework.nativeVoltTakeStationAccess(ticket.id, StationAccess.BUDGET_S + WAIT_MARGIN_S)
        val results = StationAccess.decode(ticket.asked, flat)
        val counts = results.values.groupingBy { it.status }.eachCount()
        // The cost of the check, for the planner validation (time added before the plan).
        Log.i(TAG, "access: ${ticket.asked.size} asked, $counts, ${SystemClock.elapsedRealtime() - ticket.sinceMs} ms")
        return StationAccess.apply(along, results)
    }

    private const val WAIT_MARGIN_S = 1.0
    private const val TAG = "VoltNav"
}

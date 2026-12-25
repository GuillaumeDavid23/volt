package fr.hexoria.volt.app

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.ev.StationAccess
import fr.hexoria.volt.ev.StationOnRoute
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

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
        return askThese(asked)
    }

    /** Planner thread: [along] with the measured detours of [ticket] and the router's answer for each one asked. */
    fun applied(along: List<StationOnRoute>, ticket: Ticket?, label: String = "access"): List<StationOnRoute> {
        ticket ?: return along
        val flat = Framework.nativeVoltTakeStationAccess(ticket.id, StationAccess.BUDGET_S + WAIT_MARGIN_S)
        val results = StationAccess.decode(ticket.asked, flat)
        val counts = results.values.groupingBy { it.status }.eachCount()
        // The cost of the check, for the planner validation (time added before the plan).
        Log.i(TAG, "$label: ${ticket.asked.size} asked, $counts, ${SystemClock.elapsedRealtime() - ticket.sinceMs} ms")
        return StationAccess.apply(along, results, ticket.asked.map { it.station.id }.toSet())
    }

    /**
     * Planner thread: asks again, on the main thread where the router is reached, the stops of a plan whose access is
     * still unknown, so the stops actually chosen get their check before the alternatives. Null when nothing to ask.
     */
    fun askAgain(stops: List<StationOnRoute>): Ticket? = askFromWorker(StationAccess.toAskAgain(stops))

    /** Planner thread: the router's answer for [stations], asked on the main thread. Null when nothing to ask. */
    fun askFromWorker(stations: List<StationOnRoute>): Ticket? {
        if (stations.isEmpty()) return null
        val ticket = AtomicReference<Ticket?>()
        val asked = CountDownLatch(1)
        val started = AtomicBoolean(false)
        main.post {
            try {
                // Given up by the planner: no request whose answer nobody would take.
                if (started.compareAndSet(false, true)) ticket.set(askThese(stations))
            } finally {
                asked.countDown()
            }
        }
        if (asked.await(MAIN_WAIT_S, TimeUnit.SECONDS)) return ticket.get()
        if (started.compareAndSet(false, true)) return null
        // The request is being made on the main thread: it takes no time, and its answer must be taken.
        asked.await()
        return ticket.get()
    }

    private fun askThese(asked: List<StationOnRoute>): Ticket? {
        val id = Framework.nativeVoltRequestStationAccess(StationAccess.encode(asked), StationAccess.BUDGET_S)
        return if (id == 0L) null else Ticket(id, asked, SystemClock.elapsedRealtime())
    }

    private val main = Handler(Looper.getMainLooper())
    private const val MAIN_WAIT_S = 2L

    private const val WAIT_MARGIN_S = 1.0
    private const val TAG = "VoltNav"
}

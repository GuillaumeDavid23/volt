package fr.hexoria.volt.app

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RouteMarkType
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.ask.DriverNotice
import fr.hexoria.volt.ev.ask.DriverQuestions

/**
 * Adds the stops the driver accepted, one after the other, without leaving the guidance: a charger or a fuel station.
 * The present route goes on until the one through the stop is ready, and stays when there is none. Main thread.
 */
internal object VoltStopAdder {
    /** @param mark made just before the route is asked. */
    class Stop(val id: String, val lat: Double, val lon: Double, val mark: () -> MapObject)

    private var waiting: List<Stop> = emptyList()
    private var asked = 0
    private var sinceMs = 0L
    private var saidLong = false
    private var onDone: (failedId: String?, addedCount: Int) -> Unit = { _, _ -> }

    val busy: Boolean get() = waiting.isNotEmpty()

    /** @param onDone null once all are added, else the one that could not be: those before it stay, and are counted. */
    fun add(context: Context, stops: List<Stop>, onDone: (failedId: String?, addedCount: Int) -> Unit) {
        if (busy || stops.isEmpty()) return
        waiting = stops
        asked = stops.size
        this.onDone = onDone
        DriverQuestions.board.tell(DriverNotice.ADDING_STOP)
        addNext(context)
    }

    fun cancel() {
        waiting = emptyList()
    }

    /** Called on every guidance update. */
    fun tick(context: Context, now: Long) {
        if (!busy) return
        when (Framework.nativeVoltStopStatus()) {
            STOP_ADDED -> {
                Log.i(TAG, "Stop added while driving")
                waiting = waiting.drop(1)
                if (busy) addNext(context) else done(context, null)
            }

            // Still computed: a failure told now could be followed by the stop appearing on the route.
            STOP_BUILDING -> if (!saidLong && now - sinceMs > LONG_MS) {
                saidLong = true
                Toast.makeText(context, R.string.volt_a6_stop_adding, Toast.LENGTH_LONG).show()
                DriverQuestions.board.tell(DriverNotice.ADDING_STOP)
            }

            else -> done(context, waiting.first().id)
        }
    }

    private fun addNext(context: Context) {
        val stop = waiting.first()
        sinceMs = SystemClock.elapsedRealtime()
        saidLong = false
        val mark = stop.mark()
        val place = place(stop.lat, stop.lon)
        val asked = Framework.nativeVoltAddStopWhileFollowing(mark.title, mark.subtitle, mark.lat, mark.lon, place)
        if (!asked) done(context, stop.id)
    }

    /** Place of a new stop among the intermediate points still ahead, by distance along the present route. */
    private fun place(lat: Double, lon: Double): Int {
        val route = Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) } ?: return 0
        val remaining = Framework.nativeGetRouteFollowingInfo()?.let(VoltNavBattery::remainingKm) ?: return 0
        val km = route.kmAhead(lat, lon, remaining) ?: return 0
        return Framework.nativeGetRoutePoints()
            .filter { it.mPointType == RouteMarkType.Intermediate && !it.mIsPassed }
            .count { p -> route.kmAhead(p.mLat, p.mLon, remaining)?.let { it < km } == true }
    }

    private fun done(context: Context, failedId: String?) {
        val added = asked - waiting.size
        waiting = emptyList()
        if (failedId != null) Log.w(TAG, "Stop not added after $added of $asked: the present route goes on")
        // A partial result is said as such: the stops already added stay, and the arrival shown is recomputed on them.
        val (text, notice) = when {
            failedId == null -> context.getString(R.string.volt_a6_stop_added) to DriverNotice.STOP_ADDED

            added > 0 ->
                context.getString(R.string.volt_a6_stops_partly_added, added, asked) to DriverNotice.STOP_PARTLY_ADDED

            else -> context.getString(R.string.volt_a6_stop_not_added) to DriverNotice.STOP_NOT_ADDED
        }
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        DriverQuestions.board.tell(notice)
        onDone(failedId, added)
    }

    private const val TAG = "VoltStopAdder"

    /** The longest routes take the router over a minute: past this, the driver is told once that it goes on. */
    private const val LONG_MS = 150_000L

    // RoutingManager::VoltStopStatus.
    private const val STOP_BUILDING = 1
    private const val STOP_ADDED = 2
}

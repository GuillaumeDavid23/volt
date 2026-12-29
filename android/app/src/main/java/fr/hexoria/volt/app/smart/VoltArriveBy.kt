package fr.hexoria.volt.app.smart

import android.os.Handler
import android.os.Looper
import android.util.Log
import fr.hexoria.volt.app.VoltDeparture
import fr.hexoria.volt.ev.smart.ArriveBy

/** « Arriver avant… » on the trip being prepared: moves its departure until the planned trip is there in time. */
object VoltArriveBy {
    private const val TAG = "VoltSmart"

    private var search: ArriveBy? = null
    private var checked: Pair<Long, Double>? = null

    /** The arrival asked for, null when the driver chose a departure. */
    val targetMs: Long? get() = search?.targetMs

    /** The arrival of the trip that cannot be there in time, null otherwise. */
    var lateMs: Long? = null
        private set

    /** The next trip shown sets the departure. */
    fun set(targetMs: Long) {
        forget()
        search = ArriveBy(targetMs)
    }

    fun forget() {
        search = null
        checked = null
        lateMs = null
    }

    /** The trip shown is ready and lasts [totalS]. */
    fun onTrip(totalS: Double) {
        val s = search ?: return
        val now = System.currentTimeMillis()
        val depart = VoltDeparture.atMs()
        val key = (VoltDeparture.plannedMs ?: 0L) to totalS
        if (key == checked) return
        checked = key
        val step = s.next(depart, totalS, now)
        Log.i(TAG, "Arrive by: $step")
        lateMs = (step as? ArriveBy.Step.TooLate)?.arriveMs
        if (step is ArriveBy.Step.Leave) {
            // Not from inside the refresh that found it.
            Handler(Looper.getMainLooper()).post { if (search === s) VoltDeparture.move(step.departMs) }
        }
    }
}

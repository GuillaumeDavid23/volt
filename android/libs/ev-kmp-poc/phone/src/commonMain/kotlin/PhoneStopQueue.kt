package fr.hexoria.volt.phone

enum class PhoneAdding { NONE, BUILDING, ADDED, FAILED }

/** What adding a stop without leaving the guidance asks of the router. Main thread. */
interface PhoneStopAdder {
    /** [place] among the stops still ahead. The present route is followed until the new one is ready. */
    fun addWhileDriving(stop: PhoneStop, place: Int): Boolean

    /** The same for a fuel station. */
    fun addFuelWhileDriving(stop: PhoneRefuelStop, place: Int): Boolean

    /** What became of the last stop asked. */
    fun adding(): PhoneAdding
}

/** What becomes of the stops the driver accepted, and a way back that was covered and may no longer be. */
enum class PhoneAddNotice { ADDING, ADDED, PARTLY_ADDED, NOT_ADDED, RETURN_TO_CHECK }

/** The stops accepted while driving, one after the other, as VoltStopAdder of Android. Main thread only. */
internal class PhoneStopQueue(
    private val phone: VoltPhone,
    private val map: PhoneMap,
    private val adder: PhoneStopAdder,
    private val clock: () -> Long,
) {
    /** [add] is given the place among the stops still ahead, and answers whether the router took it. */
    class Stop(val id: String, val latitude: Double, val longitude: Double, val add: (Int) -> Boolean)

    private var waiting: List<Stop> = emptyList()
    private var asked = 0
    private var done: ((failedId: String?, added: Int) -> Unit)? = null
    private var remainingKm = 0.0
    private var sinceMs = 0L
    private var saidLong = false

    val isBusy: Boolean get() = waiting.isNotEmpty()
    var onNotice: ((PhoneAddNotice) -> Unit)? = null

    /** [done]: the stop that could not be added, if any, and how many were before it. */
    fun add(stops: List<Stop>, done: (failedId: String?, added: Int) -> Unit) {
        if (isBusy || stops.isEmpty()) return
        waiting = stops
        asked = stops.size
        this.done = done
        onNotice?.invoke(PhoneAddNotice.ADDING)
        addNext()
    }

    private fun addNext() {
        val stop = waiting.first()
        sinceMs = clock()
        saidLong = false
        if (!stop.add(place(stop))) finish(stop.id)
    }

    /** Place of a new stop among those still ahead, by distance along the present route. */
    private fun place(stop: Stop): Int {
        val route = phone.route ?: return 0
        val km = route.kmAhead(stop.latitude, stop.longitude, remainingKm) ?: return 0
        return map.points().filter { it.kind == PhonePointKind.STOP && !it.passed }
            .count { p -> route.kmAhead(p.latitude, p.longitude, remainingKm)?.let { it < km } == true }
    }

    fun follow(remainingKm: Double) {
        this.remainingKm = remainingKm
        if (!isBusy) return
        when (adder.adding()) {
            PhoneAdding.ADDED -> {
                waiting = waiting.drop(1)
                if (isBusy) addNext() else finish(null)
            }

            // Still computed: a failure told now could be followed by the stop appearing on the route.
            PhoneAdding.BUILDING -> if (!saidLong && clock() - sinceMs > LONG_MS) {
                saidLong = true
                onNotice?.invoke(PhoneAddNotice.ADDING)
            }

            else -> finish(waiting.first().id)
        }
    }

    private fun finish(failedId: String?) {
        val count = asked - waiting.size
        val done = done
        clear()
        done?.invoke(failedId, count)
        phone.tripChanges()
        onNotice?.invoke(
            when {
                failedId == null -> PhoneAddNotice.ADDED
                count > 0 -> PhoneAddNotice.PARTLY_ADDED
                else -> PhoneAddNotice.NOT_ADDED
            },
        )
    }

    fun clear() {
        waiting = emptyList()
        done = null
    }

    private companion object {
        /** The longest routes take the router over a minute: past this, the driver is told once that it goes on. */
        const val LONG_MS = 150_000L
    }
}

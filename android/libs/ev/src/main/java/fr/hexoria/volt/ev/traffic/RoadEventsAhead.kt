package fr.hexoria.volt.ev.traffic

/** An event still ahead of the vehicle, [aheadM] metres along the route. The rest: see [RoadEventOnRoute]. */
data class RoadEventAhead @JvmOverloads constructor(
    val event: RoadEvent,
    val shown: RoadEventShown,
    val aheadM: Double,
    val sameWay: Boolean? = null,
    val lengthM: Double? = null,
)

/**
 * The events ahead on the route followed, for every screen (phone, Android Auto, CarPlay). Whoever reads the national
 * file publishes them, and an empty list when guidance ends. Main thread only.
 */
object RoadEventsBoard {
    @JvmStatic
    var current: List<RoadEventAhead> = emptyList()
        private set

    /** One for every car screen: a car that connects again does not start over. */
    @JvmField
    val alert = RoadEventAlert()

    @JvmStatic
    fun publish(events: List<RoadEventAhead>) {
        current = events
    }
}

object RoadEventsAhead {
    /**
     * @param passedM distance driven since the start of the route.
     * @param arrivalS expected arrival: an event planned to start later does not concern this trip. Null if unknown.
     */
    fun select(
        onRoute: List<RoadEventOnRoute>,
        passedM: Double,
        nowS: Long,
        validUntilS: Long,
        arrivalS: Long?,
    ): List<RoadEventAhead> = onRoute.mapNotNull { found ->
        val aheadM = found.routeM - passedM
        val shown = RoadEventRules.shown(found.event, nowS, validUntilS)
        val start = found.event.startS
        when {
            aheadM < 0 || shown == RoadEventShown.HIDDEN -> null
            start != null && start > maxOf(nowS, arrivalS ?: Long.MAX_VALUE) -> null
            else -> RoadEventAhead(found.event, shown, aheadM, found.sameWay, found.lengthM)
        }
    }.sortedBy { it.aheadM }
}

/**
 * Which event may cover the map of a car screen for a moment: a confirmed one that can stop the driver, close enough
 * to matter, once, and not reported for the other direction. Everything else is only listed.
 */
class RoadEventAlert {
    /** Id to the time shown, and whether it was a closure then. */
    private val told = HashMap<String, Pair<Long, Boolean>>()

    /** The event to show now, null without any. It counts as shown. */
    fun next(ahead: List<RoadEventAhead>, nowS: Long): RoadEventAhead? {
        told.values.removeAll { nowS - it.first >= FORGOTTEN_S }
        val next = ahead.firstOrNull { it.isAlert() && isNew(it.event) } ?: return null
        told[next.event.id] = nowS to next.event.closed
        return next
    }

    private fun RoadEventAhead.isAlert() =
        shown == RoadEventShown.CONFIRMED && sameWay != false && aheadM <= ALERT_AHEAD_M &&
            (event.closed || event.category in BLOCKING)

    private fun isNew(event: RoadEvent): Boolean {
        val last = told[event.id] ?: return true
        return event.closed && !last.second
    }

    private companion object {
        const val ALERT_AHEAD_M = 10_000.0
        const val FORGOTTEN_S = 3_600L
        val BLOCKING = setOf("accident", "obstruction", "queue")
    }
}

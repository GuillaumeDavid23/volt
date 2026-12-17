package fr.hexoria.volt.ev.traffic

/**
 * Licence rules that apply when traffic events are shown or kept, whatever the provider. Pure functions, so the
 * phone, Android Auto, a future iOS app and the relay server apply them the same way.
 */
object TrafficPresentation {
    /**
     * Who to credit for [event]: « Information fournie par <producer> » for Bison Futé Action B / C data
     * (art. 5: the producer, not the platform), the source attribution otherwise. Never worded as an endorsement.
     */
    fun attribution(event: TrafficEvent): String {
        val producer = event.producer
        return if (event.source.terms.producerAttribution && producer != null) {
            "Information fournie par $producer"
        } else {
            event.source.attribution
        }
    }

    /**
     * Last update to show next to an event: the event's own version time, else the feed publication time.
     * Both licences require it "dans la mesure où la technologie le permet": always shown in VoltNav.
     */
    fun updatedAtMs(event: TrafficEvent, feed: FeedTimes?): Long? = event.versionMs ?: feed?.referenceMs

    /**
     * Display order along a route: safety-related events first (Action C, art. 6, applied to every source since
     * it costs nothing), then by position. [positionM] gives each event's place along the route.
     */
    fun <T> order(items: List<T>, event: (T) -> TrafficEvent, positionM: (T) -> Double): List<T> =
        items.sortedWith(compareBy<T>({ if (event(it).safety != null) 0 else 1 }, { positionM(it) }))

    /**
     * Whether [event] may still be shown or stored at [nowMs]. Under Action B / C the right of use ends with the
     * event: an ended event, or one missing from [latestIds] (the provider's newest snapshot, null when it could
     * not be read), is dropped and must be purged from any cache. Open data follows the same rule in VoltNav:
     * no history is kept, so predictive traffic needs a separate authorisation first.
     */
    fun mayKeep(event: TrafficEvent, nowMs: Long, latestIds: Set<String>?): Boolean {
        if (event.endMs != null && event.endMs <= nowMs) return false
        if (latestIds != null && event.id !in latestIds) return false
        return true
    }
}

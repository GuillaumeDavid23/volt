package fr.hexoria.volt.ev.traffic

/**
 * How much of the route ahead an energy or arrival estimate knows too little about, because traffic is reported there.
 * Computed beside the estimate, which stays as it is: the official feed gives events, never a speed nor a travel time,
 * so no delay and no consumption is derived from it. Kept with the predictions, it will tell whether their errors come
 * from traffic.
 *
 * @param events that slow the traffic, on this side of the road or on a side the feed does not give.
 * @param km covered by those whose two ends are known, overlaps counted once.
 * @param withoutLength events reported at a single place: they touch the route on an unknown length.
 */
data class TrafficExposure(val events: Int, val km: Double, val withoutLength: Int) {
    companion object {
        private val SLOWING = setOf(
            RoadEventMark.CLOSURE,
            RoadEventMark.ACCIDENT,
            RoadEventMark.CONGESTION,
            RoadEventMark.ROADWORKS,
            RoadEventMark.LANES,
        )
        private const val M_PER_KM = 1000.0

        /** Only what is happening now and confirmed; planned, stale or doubtful events prove nothing. */
        fun of(ahead: List<RoadEventAhead>): TrafficExposure {
            val slowing = ahead.filter {
                it.shown == RoadEventShown.CONFIRMED && it.sameWay != false && RoadEventMark.of(it.event) in SLOWING
            }
            var end = 0.0
            var meters = 0.0
            for (e in slowing.sortedBy { it.aheadM }) {
                val to = e.aheadM + (e.lengthM ?: continue)
                meters += (to - maxOf(end, e.aheadM)).coerceAtLeast(0.0)
                end = maxOf(end, to)
            }
            return TrafficExposure(slowing.size, meters / M_PER_KM, slowing.count { it.lengthM == null })
        }
    }
}

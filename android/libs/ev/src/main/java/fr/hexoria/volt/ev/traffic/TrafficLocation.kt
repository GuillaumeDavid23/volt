package fr.hexoria.volt.ev.traffic

/** Which carriageway an event affects, relative to the order of [TrafficLocation.points]. */
enum class EventDirection {
    /** Traffic travelling from the first point towards the last point. */
    ALONG,

    /** Both carriageways. */
    BOTH,

    /** Unknown or inconsistent: applied to both directions with LOW confidence. */
    UNKNOWN,
}

/**
 * Where an event is. [points] has one element for a point event and two (from, to) for a linear one.
 * [roadRef] is normalised (`A16`, `N25`, `D8`) or null when the provider gives none.
 * [headingDeg] is the travel heading of the affected traffic when the provider gives a cardinal
 * direction for a point (0 = north, clockwise), null otherwise.
 */
data class TrafficLocation(
    val points: List<GeoPoint>,
    val roadRef: String?,
    val direction: EventDirection,
    val headingDeg: Double? = null,
) {
    init {
        require(points.size in 1..2) { "A location has one or two points, got ${points.size}" }
    }

    val isLinear: Boolean get() = points.size == 2
}

package fr.hexoria.volt.ev.traffic

/**
 * Provider-independent traffic model. Every provider (Bison Futé, a future commercial feed, a VoltNav
 * community feed) is converted to these types; nothing downstream knows where the data came from except
 * through [TrafficSource], which the UI must show (licence attribution).
 */
data class GeoPoint(val lat: Double, val lon: Double) {
    init {
        require(lat in -90.0..90.0 && lon in -180.0..180.0) { "Invalid coordinates: $lat, $lon" }
    }
}

/** What happens on the road. Only [CLOSURE] can block an edge; everything else is informative or slows. */
enum class TrafficEventType {
    /** Road or carriageway closed to all traffic. */
    CLOSURE,

    /** Some lanes closed, alternate one-way traffic, contraflow, narrow lanes. */
    LANE_RESTRICTION,

    /** Road works (planned or short-term), without a stated closure. */
    ROADWORKS,
    ACCIDENT,

    /** Vehicle, object, animal or environmental obstruction. */
    OBSTRUCTION,

    /** Queue or slow traffic reported as an event (not a measured speed). */
    CONGESTION,

    /** Temporary speed limit. */
    SPEED_RESTRICTION,
    WEATHER,
    OTHER,
}

/** How sure the provider is that the event happens. Maps DATEX II `probabilityOfOccurrence`. */
enum class EventCertainty { CERTAIN, PROBABLE, RISK_OF }

/** Which carriageway an event affects, relative to the order of [TrafficLocation.points]. */
enum class EventDirection {
    /** Traffic travelling from the first point towards the last point. */
    ALONG,

    /** Both carriageways. */
    BOTH,

    /** Unknown: a matcher must not guess, it applies the event to both directions with lower confidence. */
    UNKNOWN,
}

/**
 * Where an event is. [points] has one element for a point event and two (from, to) for a linear one.
 * [roadRef] is normalised (`A16`, `N25`, `D8`) or null when the provider gives none.
 */
data class TrafficLocation(val points: List<GeoPoint>, val roadRef: String?, val direction: EventDirection) {
    init {
        require(points.size in 1..2) { "A location has one or two points, got ${points.size}" }
    }

    val isLinear: Boolean get() = points.size == 2
}

/** A provider, its licence and the attribution to display. Displaying [attribution] is mandatory. */
data class TrafficSource(val providerId: String, val attribution: String, val licence: String)

/**
 * One traffic event.
 *
 * @param startMs start of validity, null if the provider gives none.
 * @param endMs end of validity, null when open-ended (common in DATEX II: the event ends when it
 *   disappears from the next snapshot).
 * @param versionMs when the provider last updated the event; used for display ("info du 16/12 9h03").
 */
data class TrafficEvent(
    val id: String,
    val type: TrafficEventType,
    val certainty: EventCertainty,
    val location: TrafficLocation,
    val startMs: Long?,
    val endMs: Long?,
    val versionMs: Long?,
    val description: String?,
    val source: TrafficSource,
) {
    fun isActiveAt(nowMs: Long): Boolean = (startMs == null || startMs <= nowMs) && (endMs == null || nowMs < endMs)
}

/**
 * A measured average speed at a counting station. [location] is null when the provider's site table
 * has no coordinates (case of most DIR Nord stations in December 2026): such a value cannot be
 * map-matched and must be ignored by routing.
 */
data class SpeedObservation(
    val siteId: String,
    val speedKmh: Double,
    val flowVehPerHour: Int?,
    val measuredAtMs: Long,
    val location: GeoPoint?,
    val source: TrafficSource,
)

/** Result of one successful download of one provider. */
data class TrafficSnapshot(
    val source: TrafficSource,
    val fetchedAtMs: Long,
    val publishedAtMs: Long?,
    val events: List<TrafficEvent> = emptyList(),
    val speeds: List<SpeedObservation> = emptyList(),
)

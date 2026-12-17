package fr.hexoria.volt.ev.traffic

import java.util.Calendar
import java.util.TimeZone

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

/**
 * How sure the provider is that the event happens. Maps DATEX II `probabilityOfOccurrence`.
 * [UNKNOWN] (field absent or unrecognised) is treated like [PROBABLE]: never enough to close a road.
 */
enum class EventCertainty { CERTAIN, PROBABLE, RISK_OF, UNKNOWN }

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

/**
 * A provider, its licence and the attribution to display. Displaying [attribution] is mandatory; when an event
 * names its own producer ([TrafficEvent.producer]), the producer is shown instead (see [TrafficPresentation]).
 */
data class TrafficSource(
    val providerId: String,
    val attribution: String,
    val licence: String,
    val terms: LicenceTerms = LicenceTerms.OPEN,
)

/**
 * What a licence allows once data is downloaded. Bison Futé licences "Action B" (real-time traffic, règlement
 * (UE) 2015/962) and "Action C" (safety-related traffic information, règlement (UE) 886/2013) grant the right
 * to use an event only for its lifetime: from its first broadcast to its end or a change of state. Nothing may
 * be kept afterwards, so no history is built from them. See docs/volt/reviews/traffic-licences-action-bc.md.
 */
data class LicenceTerms(
    /** Events may be kept after they ended or were replaced (history, predictive traffic). */
    val keepAfterEventEnd: Boolean,
    /** Safety events must be shown before any other traffic information, free of charge (Action C, art. 6). */
    val safetyFirst: Boolean,
    /** Every presentation names the producer: « Information fournie par … » (Action B and C, art. 5). */
    val producerAttribution: Boolean,
) {
    companion object {
        /** Licence Ouverte 2.0: attribution and date only. History is allowed, but VoltNav does not build one. */
        val OPEN = LicenceTerms(keepAfterEventEnd = true, safetyFirst = false, producerAttribution = false)
        val BISON_FUTE_ACTION_B =
            LicenceTerms(keepAfterEventEnd = false, safetyFirst = false, producerAttribution = true)
        val BISON_FUTE_ACTION_C =
            LicenceTerms(keepAfterEventEnd = false, safetyFirst = true, producerAttribution = true)
    }
}

/**
 * The seven events of the European safety-related minimum traffic information (règlement (UE) 886/2013,
 * décret 2015-474). Shown before any other traffic information, whatever the licence.
 */
enum class SafetyCategory {
    SLIPPERY_ROAD,
    OBSTACLE_ON_ROAD,
    UNSECURED_ACCIDENT_AREA,
    SHORT_TERM_ROADWORKS,
    REDUCED_VISIBILITY,
    WRONG_WAY_DRIVER,
    UNMANAGED_BLOCKAGE,
}

/** Answer to "does this event apply at that time?". */
enum class Validity {
    ACTIVE,
    INACTIVE,

    /** Inside the overall period, but an internal schedule could not be interpreted. */
    UNCERTAIN,
}

/**
 * Recurring schedule inside the overall validity, in local time of [timeZoneId] (DATEX II
 * `validPeriod` / `exceptionPeriod`).
 */
sealed interface ValiditySchedule {
    /** No internal period: active during the whole overall period. */
    data object Continuous : ValiditySchedule

    /**
     * Active on [days] (Calendar.MONDAY..SUNDAY, null = every day) between [startMinute] and [endMinute]
     * (minutes after local midnight; end < start means the window crosses midnight).
     */
    data class Recurring(
        val days: Set<Int>?,
        val startMinute: Int,
        val endMinute: Int,
        val timeZoneId: String = PARIS,
    ) : ValiditySchedule

    /** A schedule exists but only as free text ("Uniquement de jour", "week-end et jours fériés"). */
    data class Uninterpretable(val description: String) : ValiditySchedule

    companion object {
        const val PARIS = "Europe/Paris"
    }
}

/**
 * One traffic event.
 *
 * @param startMs start of validity, null if the provider gives none.
 * @param endMs end of validity, null when open-ended (common in DATEX II: the event ends when it
 *   disappears from the next snapshot).
 * @param observedMs when the situation was last observed on the road; used for congestion freshness.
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
    val observedMs: Long? = null,
    val schedule: ValiditySchedule = ValiditySchedule.Continuous,
    /** Who produced this event (DATEX II `sourceIdentification`, e.g. "DIR Nord"), null if not given. */
    val producer: String? = null,
    /** Safety-related category, null for other information. */
    val safety: SafetyCategory? = null,
    /** Official diversion announced by the authority (DATEX II `ReroutingManagement`), as published text. */
    val officialDiversion: String? = null,
) {
    /** Validity at [timeMs], typically the estimated time the vehicle reaches the event. */
    fun validityAt(timeMs: Long): Validity {
        val inOverall = (startMs == null || startMs <= timeMs) && (endMs == null || timeMs < endMs)
        if (!inOverall) return Validity.INACTIVE
        return when (val s = schedule) {
            ValiditySchedule.Continuous -> Validity.ACTIVE
            is ValiditySchedule.Uninterpretable -> Validity.UNCERTAIN
            is ValiditySchedule.Recurring -> if (s.covers(timeMs)) Validity.ACTIVE else Validity.INACTIVE
        }
    }

    /** True unless the event is certainly not in force at [timeMs]. */
    fun isActiveAt(timeMs: Long): Boolean = validityAt(timeMs) != Validity.INACTIVE
}

private fun ValiditySchedule.Recurring.covers(timeMs: Long): Boolean {
    val cal = Calendar.getInstance(TimeZone.getTimeZone(timeZoneId))
    cal.timeInMillis = timeMs
    val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    val crossesMidnight = endMinute < startMinute
    val inWindow = if (crossesMidnight) {
        minute >= startMinute || minute < endMinute
    } else {
        minute in
            startMinute until endMinute
    }
    if (!inWindow || days == null) return inWindow
    // After midnight in a window that started the day before, the applicable day is the previous one.
    if (crossesMidnight && minute < endMinute) cal.add(Calendar.DAY_OF_MONTH, -1)
    return cal.get(Calendar.DAY_OF_WEEK) in days
}

/** A measured average speed at a counting station. Stations without a known location are ignored. */
data class SpeedObservation(
    val siteId: String,
    val speedKmh: Double,
    val flowVehPerHour: Int?,
    val measuredAtMs: Long,
    val location: GeoPoint?,
    val source: TrafficSource,
)

/**
 * The four times of one downloaded file, kept apart on purpose:
 * - [publishedAtMs]: publication time written by the producer inside the file (null if absent);
 * - [changedAtMs]: when the content we hold was downloaded with a different content than before;
 * - [checkedAtMs]: last successful HTTP check (200 with identical content, or 304).
 *
 * Freshness uses [referenceMs] only: a server that still answers but no longer renews its content
 * keeps getting older. [checkedAtMs] is for diagnostics, never for freshness.
 */
data class FeedTimes(val publishedAtMs: Long?, val changedAtMs: Long, val checkedAtMs: Long) {
    /** Producer's publication time, never later than our own download of that content. */
    val referenceMs: Long get() = publishedAtMs?.coerceAtMost(changedAtMs) ?: changedAtMs
}

/**
 * Result of one refresh of one provider. Events and speeds have their own [FeedTimes] because their
 * freshness is judged separately: dead speeds must not age fresh events, and the other way round.
 */
data class TrafficSnapshot(
    val source: TrafficSource,
    val eventsFeed: FeedTimes?,
    val speedsFeed: FeedTimes?,
    val events: List<TrafficEvent> = emptyList(),
    val speeds: List<SpeedObservation> = emptyList(),
)

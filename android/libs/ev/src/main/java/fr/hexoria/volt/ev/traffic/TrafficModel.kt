package fr.hexoria.volt.ev.traffic

import java.util.Calendar
import java.util.TimeZone

/*
 * Provider-independent traffic model. Every provider (Bison Futé, a future commercial feed, a VoltNav
 * community feed) is converted to these types; nothing downstream knows where the data came from except
 * through [TrafficSource], which the UI must show (licence attribution).
 */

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

/** A provider, its licence and the attribution to display. Displaying [attribution] is mandatory. */
data class TrafficSource(val providerId: String, val attribution: String, val licence: String)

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
) {
    /**
     * Validity at [timeMs], typically the estimated time the vehicle reaches the event. An open-ended event the
     * provider has not updated for [MAX_OPEN_ENDED_SILENCE_MS] is taken as outdated (a 2024 closure still in the
     * Bison Futé feed in 12/2026): never shown nor used.
     */
    fun validityAt(timeMs: Long): Validity {
        val inOverall = (startMs == null || startMs <= timeMs) && (endMs == null || timeMs < endMs)
        if (!inOverall || isOutdatedAt(timeMs)) return Validity.INACTIVE
        return when (val s = schedule) {
            ValiditySchedule.Continuous -> Validity.ACTIVE
            is ValiditySchedule.Uninterpretable -> Validity.UNCERTAIN
            is ValiditySchedule.Recurring -> if (s.covers(timeMs)) Validity.ACTIVE else Validity.INACTIVE
        }
    }

    /** True unless the event is certainly not in force at [timeMs]. */
    fun isActiveAt(timeMs: Long): Boolean = validityAt(timeMs) != Validity.INACTIVE

    /** Open-ended and silent for too long: its end was most likely never published. */
    fun isOutdatedAt(timeMs: Long): Boolean {
        if (endMs != null) return false
        val lastNews = versionMs ?: startMs ?: return false
        return timeMs - lastNews > MAX_OPEN_ENDED_SILENCE_MS
    }

    companion object {
        /** 60 days: long works are re-published by the DIR well before that. */
        const val MAX_OPEN_ENDED_SILENCE_MS = 60L * 24 * 3600 * 1000
    }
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

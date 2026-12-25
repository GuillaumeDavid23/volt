package fr.hexoria.volt.ev.notification

import fr.hexoria.volt.ev.trip.TripTimes

/**
 * Next maneuver, independent of the Organic Maps enums so it can be tested on the JVM.
 * Built from `CarDirection.name()` with [fromCarDirection].
 */
enum class Maneuver {
    NONE,
    STRAIGHT,
    TURN_RIGHT,
    SHARP_RIGHT,
    SLIGHT_RIGHT,
    TURN_LEFT,
    SHARP_LEFT,
    SLIGHT_LEFT,
    U_TURN_LEFT,
    U_TURN_RIGHT,
    ENTER_ROUNDABOUT,
    LEAVE_ROUNDABOUT,
    STAY_ON_ROUNDABOUT,
    EXIT_LEFT,
    EXIT_RIGHT,
    ARRIVE,
    ;

    companion object {
        private val BY_CAR_DIRECTION = mapOf(
            "NoTurn" to NONE,
            "GoStraight" to STRAIGHT,
            "StartAtEndOfStreet" to STRAIGHT,
            "TurnRight" to TURN_RIGHT,
            "TurnSharpRight" to SHARP_RIGHT,
            "TurnSlightRight" to SLIGHT_RIGHT,
            "TurnLeft" to TURN_LEFT,
            "TurnSharpLeft" to SHARP_LEFT,
            "TurnSlightLeft" to SLIGHT_LEFT,
            "UTurnLeft" to U_TURN_LEFT,
            "UTurnRight" to U_TURN_RIGHT,
            "EnterRoundAbout" to ENTER_ROUNDABOUT,
            "LeaveRoundAbout" to LEAVE_ROUNDABOUT,
            "StayOnRoundAbout" to STAY_ON_ROUNDABOUT,
            "ExitHighwayToLeft" to EXIT_LEFT,
            "ExitHighwayToRight" to EXIT_RIGHT,
            "ReachedYourDestination" to ARRIVE,
        )

        /** Unknown names (a future upstream value) give [NONE]: the notification then shows no maneuver text. */
        fun fromCarDirection(name: String): Maneuver = BY_CAR_DIRECTION[name] ?: NONE
    }
}

/**
 * What the router knows at one instant. Every nullable field means "not available":
 * the notification leaves the matching line out instead of showing a placeholder.
 *
 * @param distanceToManeuver already formatted by the platform (units, locale), e.g. "300 m".
 * @param remainingSeconds router estimate; zero or negative means unknown.
 * @param completionPercent 0..100 along the route, from the router.
 * @param chargeSeconds planned charging time still ahead: arrival and time left include it (TripTimes).
 * @param destination destination name, null when unnamed.
 * @param energyLines battery and next charging stop, already worded with their provenance by the platform.
 */
data class NavigationSnapshot(
    val distanceToManeuver: String?,
    val maneuver: Maneuver,
    val roundaboutExit: Int = 0,
    val nextStreet: String?,
    val currentStreet: String? = null,
    val thenManeuver: Maneuver = Maneuver.NONE,
    val thenStreet: String? = null,
    val remainingDistance: String?,
    val remainingSeconds: Int?,
    val completionPercent: Double?,
    val nowMs: Long,
    val chargeSeconds: Long = 0,
    val destination: String? = null,
    val energyLines: List<String> = emptyList(),
)

/** Localized pieces, provided by the Android layer from resources. */
interface NavigationNotificationLabels {
    /** Short instruction, e.g. "Turn right", "Take exit 2"; null when there is nothing useful to say. */
    fun maneuver(maneuver: Maneuver, roundaboutExit: Int): String?

    /** "Arrival 18:42": [clock] is already formatted with the user's 12/24 h setting. */
    fun arrival(clock: String): String

    /** "1 h 05", "12 min". */
    fun duration(seconds: Int): String

    /** Wall-clock time of [epochMs], with the user's 12/24 h setting. */
    fun clock(epochMs: Long): String

    /** "On Main Street", used when the next street has no name. */
    fun onStreet(street: String): String

    /** "Then turn left onto Main Street" style line for the expanded view. */
    fun then(instruction: String, street: String?): String

    /** Title used before the router has produced anything. */
    val navigating: String
}

/**
 * Content of the navigation notification, in display order. Equality is used to skip identical updates.
 *
 * @param title next maneuver and its distance: the most important line.
 * @param text road name the maneuver leads to.
 * @param summary arrival time, time left and distance left, only the parts that are known.
 * @param thenLine maneuver after the next one, for the expanded view.
 * @param chip very short text for the status-bar chip of Android 16 Live Updates.
 * @param progressPercent route completion, null when unknown.
 * @param progressPoints positions (0..100) to mark on the progress bar, e.g. planned charging stops.
 * @param details expanded-view lines after [thenLine]: destination with its arrival, battery, next charging stop.
 */
data class NavigationNotificationContent(
    val title: String,
    val text: String?,
    val summary: String?,
    val thenLine: String?,
    val chip: String?,
    val progressPercent: Int?,
    val progressPoints: List<Int> = emptyList(),
    val details: List<String> = emptyList(),
) {
    /** Text of the expanded view: road, following turn and details, each on its line. */
    val expandedText: String get() = listOfNotNull(text, thenLine).plus(details).joinToString("\n")
}

object NavigationNotificationFormatter {
    private const val SEPARATOR = " · "
    private const val MAX_PERCENT = 100

    /** Used before the first route-following update, e.g. when the foreground service starts. */
    fun initial(labels: NavigationNotificationLabels) = NavigationNotificationContent(
        title = labels.navigating,
        text = null,
        summary = null,
        thenLine = null,
        chip = null,
        progressPercent = null,
    )

    /** Nothing current to say (position lost, off the route): no distance, arrival nor progress, all outdated. */
    fun interrupted(title: String, text: String) = NavigationNotificationContent(
        title = title,
        text = text,
        summary = null,
        thenLine = null,
        chip = null,
        progressPercent = null,
    )

    fun format(
        snapshot: NavigationSnapshot,
        labels: NavigationNotificationLabels,
        progressPoints: List<Int> = emptyList(),
    ): NavigationNotificationContent {
        val distance = snapshot.distanceToManeuver.clean()
        val instruction = labels.maneuver(snapshot.maneuver, snapshot.roundaboutExit).clean()
        val title = listOfNotNull(distance, instruction).joinToString(SEPARATOR).ifEmpty { labels.navigating }

        val next = snapshot.nextStreet.clean()
        val current = snapshot.currentStreet.clean()
        val text = next ?: current?.let(labels::onStreet)

        val times = snapshot.remainingSeconds?.takeIf { it > 0 }?.let {
            TripTimes.remaining(snapshot.nowMs, it.toLong(), listOf(snapshot.chargeSeconds))
        }
        val arrival = times?.let { labels.arrival(labels.clock(it.arrivalMs)) }
        val summary = listOfNotNull(
            arrival,
            times?.let { labels.duration(it.totalSeconds.toInt()) },
            snapshot.remainingDistance.clean(),
        ).joinToString(SEPARATOR).ifEmpty { null }
        // The destination's own line, so the arrival is never mistaken for the next charging stop's.
        val destinationLine = snapshot.destination.clean()?.let { name ->
            listOfNotNull(name, arrival).joinToString(SEPARATOR)
        }

        val thenLine = labels.maneuver(snapshot.thenManeuver, 0).clean()
            ?.takeIf { snapshot.thenManeuver != Maneuver.NONE && snapshot.thenManeuver != Maneuver.STRAIGHT }
            ?.let { labels.then(it, snapshot.thenStreet.clean()) }

        return NavigationNotificationContent(
            title = title,
            text = text,
            summary = summary,
            thenLine = thenLine,
            chip = distance,
            progressPercent = snapshot.completionPercent
                ?.takeIf { it.isFinite() && it >= 0.0 }
                ?.toInt()
                ?.coerceAtMost(MAX_PERCENT),
            progressPoints = progressPoints.filter { it in 0..MAX_PERCENT }.distinct().sorted(),
            details = listOfNotNull(destinationLine) + snapshot.energyLines.mapNotNull { it.clean() },
        )
    }

    private fun String?.clean(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
}

/**
 * Decides whether an update must reach the NotificationManager.
 *
 * Location callbacks arrive about once per second during navigation. Identical content is never re-posted, and
 * changes are limited to one post per [minIntervalMs], except when the maneuver itself changes (new title) or the
 * caller forces it (user pressed an action). This keeps the system UI, the watch and Android Auto from redrawing for
 * nothing and saves battery.
 */
class NotificationUpdateGate(private val minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS) {
    private var lastContent: Any? = null
    private var lastUrgentKey: Any? = null
    private var lastPostMs: Long = 0L
    private var posted = false

    /**
     * @param urgentKey part of the content that bypasses the interval when it changes (the maneuver).
     * @return true if the caller must post now; the gate then records [content] as shown.
     */
    fun shouldPost(content: Any, urgentKey: Any?, nowMs: Long, force: Boolean = false): Boolean {
        val post = when {
            force || !posted -> true
            content == lastContent -> false
            urgentKey != lastUrgentKey -> true
            else -> nowMs - lastPostMs >= minIntervalMs || nowMs < lastPostMs
        }
        if (post) {
            lastContent = content
            lastUrgentKey = urgentKey
            lastPostMs = nowMs
            posted = true
        }
        return post
    }

    fun reset() {
        posted = false
        lastContent = null
        lastUrgentKey = null
    }

    companion object {
        const val DEFAULT_MIN_INTERVAL_MS = 1000L
    }
}

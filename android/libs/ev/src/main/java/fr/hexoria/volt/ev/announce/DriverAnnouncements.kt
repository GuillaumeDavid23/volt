package fr.hexoria.volt.ev.announce

/**
 * Urgency of a spoken announcement that is not a maneuver instruction. Maneuver instructions rank above both: the
 * voice engine never cuts nor delays them for an announcement submitted here.
 */
enum class AnnouncementUrgency {
    /** Spoken only in a calm moment, well before the next maneuver. */
    SECONDARY,

    /** Spoken at the first moment that does not overlap an urgent maneuver instruction. */
    URGENT,
}

/**
 * One announcement for the driver from a feature other than turn-by-turn guidance (driving alerts today).
 *
 * @param id stable id of the subject (alert kind, charging stop…): the engine never queues the same subject twice.
 * @param validForMs how long it stays worth saying; after that it is dropped unspoken.
 */
data class DriverAnnouncement(
    val id: String,
    val text: String,
    val urgency: AnnouncementUrgency,
    val validForMs: Long = DEFAULT_VALIDITY_MS,
) {
    companion object {
        const val DEFAULT_VALIDITY_MS = 30_000L
    }
}

enum class AnnouncementResult {
    /** Accepted: the engine will speak it at the right moment, or drop it once outdated. */
    QUEUED,

    /** Not now (maneuver close, voice busy): submit again later while it is still worth saying. */
    RETRY_LATER,

    /** Will never be spoken (voice muted, duplicate, invalid). */
    DROPPED,
}

/**
 * The voice engine, seen from features. It owns the audio and the maneuver instructions, so it alone decides when an
 * announcement may start, from the time left before the next maneuver, the speed, the urgency and the real playback
 * state. Implemented over the speech queue of VoltNav voice (PR #6: `VoltNavVoice.announce`).
 */
fun interface DriverAnnouncer {
    /** Must be called on the main thread. [speedMps] is null when unknown. */
    fun submit(announcement: DriverAnnouncement, speedMps: Double?): AnnouncementResult
}

/**
 * Entry point for features. Without a registered announcer, features stay silent: they never speak through another
 * path, in particular never through `TtsPlayer.speak`, which cuts the current maneuver instruction.
 */
object DriverAnnouncements {
    @Volatile
    private var announcer: DriverAnnouncer? = null

    @JvmStatic
    val available: Boolean get() = announcer != null

    @JvmStatic
    fun register(newAnnouncer: DriverAnnouncer?) {
        announcer = newAnnouncer
    }

    @JvmStatic
    fun submit(announcement: DriverAnnouncement, speedMps: Double?): AnnouncementResult =
        announcer?.submit(announcement, speedMps) ?: AnnouncementResult.DROPPED
}

/**
 * One announcement a feature wants said, kept until the engine accepts it or it is outdated, so a "not now" from the
 * engine (maneuver close, voice busy) does not lose an important alert. Not thread-safe: main thread.
 */
class PendingAnnouncement {
    private var pending: DriverAnnouncement? = null
    private var expiresAtMs = 0L

    val id: String? get() = pending?.id

    /** Replaces whatever was pending: the newest alert is the one worth saying. */
    fun set(announcement: DriverAnnouncement, nowMs: Long) {
        pending = announcement
        expiresAtMs = nowMs + announcement.validForMs
    }

    fun clear() {
        pending = null
    }

    /** Submits the pending announcement, if still valid; keeps it only when the engine asked to retry. */
    fun flush(nowMs: Long, speedMps: Double?, announcer: (DriverAnnouncement, Double?) -> AnnouncementResult) {
        val announcement = pending ?: return
        if (nowMs >= expiresAtMs) {
            pending = null
            return
        }
        // The engine gets what validity is left, so a retried announcement is never said later than planned.
        val left = announcement.copy(validForMs = expiresAtMs - nowMs)
        if (announcer(left, speedMps) != AnnouncementResult.RETRY_LATER) pending = null
    }
}

package fr.hexoria.volt.ev.voice

/** Where the car is relative to the next manoeuvre, when navigating. Null fields are unknown. */
data class ManeuverProximity(val distanceToTurnM: Double?, val speedMps: Double?)

enum class AnnouncementVerdict { QUEUED, TOO_CLOSE_TO_MANEUVER, VOICE_BUSY, DUPLICATE, MUTED }

/**
 * Decides whether a secondary announcement may be said now. It replaces a fixed distance guard: at speed the
 * margin before the next manoeuvre is a time, at walking pace or when the speed is unknown it is a distance.
 * Urgent announcements ([SpeechQueue.URGENT_PRIORITY]) are always queued; the queue orders them.
 */
object SecondaryAnnouncementPolicy {
    /** Seconds left before the manoeuvre under which a secondary message would overlap its instruction. */
    const val MIN_SECONDS_BEFORE_MANEUVER = 20.0
    const val MIN_METERS_BEFORE_MANEUVER = 150.0
    const val MIN_METERS_WITHOUT_SPEED = 500.0
    private const val MOVING_MPS = 2.0

    fun verdict(kind: AnnouncementKind, proximity: ManeuverProximity?, voiceBusy: Boolean): AnnouncementVerdict {
        if (kind.priority >= SpeechQueue.URGENT_PRIORITY) return AnnouncementVerdict.QUEUED
        if (voiceBusy) return AnnouncementVerdict.VOICE_BUSY
        val d = proximity?.distanceToTurnM ?: return AnnouncementVerdict.QUEUED
        val v = proximity.speedMps
        val enoughRoom = if (v != null && v >= MOVING_MPS) {
            d >= MIN_METERS_BEFORE_MANEUVER && d / v >= MIN_SECONDS_BEFORE_MANEUVER
        } else {
            d >= MIN_METERS_WITHOUT_SPEED
        }
        return if (enoughRoom) AnnouncementVerdict.QUEUED else AnnouncementVerdict.TOO_CLOSE_TO_MANEUVER
    }
}

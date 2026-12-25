package fr.hexoria.volt.ev.voice

/** Where the car is relative to the next manoeuvre, when navigating. Null fields are unknown. */
data class ManeuverProximity(val distanceToTurnM: Double?, val speedMps: Double?)

/**
 * What the speaker is doing when a secondary announcement asks to start.
 * @param msSinceLastSpeech time since the last announcement ended, null if none yet.
 */
data class AudioContext(val voiceBusy: Boolean, val msSinceLastSpeech: Long? = null, val musicActive: Boolean = false)

enum class AnnouncementVerdict {
    QUEUED,

    /** Retry later: the next manoeuvre is too close. */
    TOO_CLOSE_TO_MANEUVER,

    /** Retry later: a voice is speaking or has just spoken. */
    VOICE_BUSY,

    /** Same subject already queued, or said too recently. */
    DUPLICATE,

    /** Information only, not worth lowering the music: show it, do not say it. */
    MUSIC_PLAYING,

    MUTED,
}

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

    /** Quiet time after any announcement before a secondary one, so messages are never back to back. */
    const val MIN_GAP_MS = 8_000L
    private const val MOVING_MPS = 2.0

    /** Pure information, worth saying only when nothing else plays. */
    private val INFO_ONLY =
        setOf(AnnouncementKind.EV_ARRIVAL_BATTERY, AnnouncementKind.NOTICE, AnnouncementKind.RECALCULATING)

    fun verdict(kind: AnnouncementKind, proximity: ManeuverProximity?, audio: AudioContext): AnnouncementVerdict {
        if (kind.priority >= SpeechQueue.URGENT_PRIORITY) return AnnouncementVerdict.QUEUED
        if (audio.voiceBusy) return AnnouncementVerdict.VOICE_BUSY
        if (audio.msSinceLastSpeech != null && audio.msSinceLastSpeech < MIN_GAP_MS) {
            return AnnouncementVerdict.VOICE_BUSY
        }
        if (audio.musicActive && kind in INFO_ONLY) return AnnouncementVerdict.MUSIC_PLAYING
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

/** Never says the same subject twice within [cooldownMs] (e.g. a charging stop on every location update). */
class RepeatGuard(private val cooldownMs: Long = DEFAULT_COOLDOWN_MS, private val maxEntries: Int = 200) {
    private val lastSaid = LinkedHashMap<String, Long>()

    fun isRepeat(id: String, nowMs: Long): Boolean = lastSaid[id]?.let { nowMs - it < cooldownMs } == true

    fun record(id: String, nowMs: Long) {
        lastSaid.remove(id)
        lastSaid[id] = nowMs
        while (lastSaid.size > maxEntries) lastSaid.remove(lastSaid.keys.first())
    }

    companion object {
        const val DEFAULT_COOLDOWN_MS = 5 * 60_000L
    }
}

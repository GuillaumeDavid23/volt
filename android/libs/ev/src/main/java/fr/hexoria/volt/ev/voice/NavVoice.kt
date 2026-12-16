package fr.hexoria.volt.ev.voice

/** How navigation instructions are voiced (Settings > Voix de navigation). */
enum class NavVoiceMode { SYSTEM, NATURAL, CUSTOM }

/**
 * Stored voice choice. [inNavigation] is the experimental switch, off by default: while it is off,
 * navigation keeps the unchanged Organic Maps path (system default engine). [enginePackage] null means
 * the system default engine, [voiceName] null the engine's default French voice.
 */
data class NavVoiceChoice(
    val mode: NavVoiceMode = NavVoiceMode.SYSTEM,
    val enginePackage: String? = null,
    val voiceName: String? = null,
    val rate: Float = 1f,
    val level: AssistanceLevel = AssistanceLevel.FULL,
    val inNavigation: Boolean = false,
) {
    /** Engine actually asked for: the system voice mode ignores a stale engine choice. */
    val engine: String? get() = if (mode == NavVoiceMode.SYSTEM) null else enginePackage
    val voice: String? get() = if (mode == NavVoiceMode.SYSTEM) null else voiceName

    companion object {
        /** Builds a choice from stored strings, tolerating unknown or out of range values; navigation stays off. */
        fun parse(mode: String?, enginePackage: String?, voiceName: String?, rate: Float, level: String?) =
            NavVoiceChoice(
                mode = NavVoiceMode.entries.firstOrNull { it.name == mode } ?: NavVoiceMode.SYSTEM,
                enginePackage = enginePackage?.takeIf { it.isNotBlank() },
                voiceName = voiceName?.takeIf { it.isNotBlank() },
                rate = if (rate.isFinite()) rate.coerceIn(VoiceSettings.MIN_RATE, VoiceSettings.MAX_RATE) else 1f,
                level = AssistanceLevel.entries.firstOrNull { it.name == level } ?: AssistanceLevel.FULL,
            )
    }
}

/** An engine installed on the phone, with the French voices it reported. */
data class InstalledEngine(
    val packageName: String,
    val label: String,
    val offlineFrenchVoices: Int,
    val networkFrenchVoices: Int,
)

/**
 * Picks the "Voix naturelle recommandée". The order is provisional: it follows Guillaume's test priority
 * (Marmalade, then the Piper and Kokoro voices of HayaiTTS and SherpaTTS, then Google and Samsung) and
 * must be revised after the listening tests on the phone. Only engines with an offline French voice
 * qualify, so the recommendation never needs the network while driving.
 */
object NaturalVoiceRecommender {
    val PREFERENCE = listOf(
        ExternalTtsEngines.MARMALADE,
        ExternalTtsEngines.HAYAI,
        ExternalTtsEngines.SHERPA_TTS,
        ExternalTtsEngines.GOOGLE,
        ExternalTtsEngines.SAMSUNG,
    ).map { it.packageName }

    /** Natural engines worth installing, in test order. */
    val TO_INSTALL = listOf(ExternalTtsEngines.MARMALADE, ExternalTtsEngines.SHERPA_TTS, ExternalTtsEngines.HAYAI)

    fun recommend(installed: List<InstalledEngine>): InstalledEngine? = installed
        .filter { it.offlineFrenchVoices > 0 }
        .minByOrNull { PREFERENCE.indexOf(it.packageName).let { i -> if (i < 0) PREFERENCE.size else i } }

    fun missing(installed: Collection<String>): List<ExternalTtsEngine> =
        TO_INSTALL.filter { it.packageName !in installed }
}

/** What the route says about the manoeuvre a batch of turn notifications is about. */
data class TurnContext(
    val routeVersion: Int,
    /** Order of this batch on the route: a newer batch supersedes the older ones still queued. */
    val sequence: Int,
    val carDirection: String?,
    val hasLanes: Boolean,
)

/**
 * Turns Organic Maps turn notifications into [SpeechRequest]s for [SpeechQueue]. Each batch gets its own
 * key: the core never repeats a notification, and route distances reach Java rounded for display, too
 * coarse to identify a manoeuvre.
 */
object NavAnnouncementPlanner {
    /** Null when the batch is empty or the assistance level skips it. */
    fun plan(
        notifications: List<String>,
        turn: TurnContext,
        level: AssistanceLevel,
        nowMs: Long,
        normalizer: SpeechNormalizer? = null,
    ): SpeechRequest? {
        val parts = notifications.map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        val kind = AnnouncementPolicy.classifyTurnNotification(parts.first())
        val maneuver = ManeuverType.fromCarDirection(turn.carDirection)
        if (!AnnouncementPolicy.shouldSpeak(kind, level, maneuver, turn.hasLanes)) return null
        val raw = parts.joinToString(" ") { if (it.last() in ".!?,") it else "$it." }
        val text = normalizer?.normalize(raw) ?: raw
        val w = window(kind)
        return SpeechRequest(
            key = AnnouncementKey(turn.routeVersion, turn.sequence, kind),
            text = text,
            deadlineMs = nowMs + w.first,
            expiresAtMs = nowMs + w.second,
        )
    }

    /** Request for an announcement from another feature (EV alerts, ...), in the same queue as the guidance. */
    fun request(
        announcement: Announcement,
        routeVersion: Int,
        sequence: Int,
        nowMs: Long,
        normalizer: SpeechNormalizer? = null,
    ): SpeechRequest {
        val text = normalizer?.normalize(announcement.text) ?: announcement.text
        return SpeechRequest(
            key = AnnouncementKey(routeVersion, sequence, announcement.kind),
            text = text,
            deadlineMs = nowMs + window(announcement.kind).first,
            expiresAtMs = nowMs + announcement.validForMs,
        )
    }

    /**
     * How long an installed engine may take to start speaking before the system voice takes over: short for
     * an instruction to act now (1.5 s), never more than [MAX_START_MS].
     */
    fun startTimeoutMs(kind: AnnouncementKind): Long = minOf(window(kind).first, MAX_START_MS)

    const val MAX_START_MS = 2_500L

    /** (start deadline, expiry) in ms: an instruction for "now" is useless a few seconds later. */
    fun window(kind: AnnouncementKind): Pair<Long, Long> = when (kind) {
        AnnouncementKind.MANEUVER_NOW -> 1_500L to 6_000L
        AnnouncementKind.MANEUVER_PREVIEW -> 2_500L to 20_000L
        AnnouncementKind.ARRIVAL -> 2_000L to 15_000L
        else -> 3_000L to 30_000L
    }
}

/**
 * Stops using the chosen engine after [maxFailures] failures in a row (error, timeout, no start), for
 * [coolDownMs]: navigation then stays on the system voice instead of failing at each instruction.
 */
class EngineCircuitBreaker(private val maxFailures: Int = 2, private val coolDownMs: Long = 10 * 60_000L) {
    private var failures = 0
    private var openedAtMs = Long.MIN_VALUE

    fun allows(nowMs: Long): Boolean {
        if (failures < maxFailures) return true
        if (nowMs - openedAtMs < coolDownMs) return false
        failures = maxFailures - 1 // half-open: one more failure reopens it
        return true
    }

    fun onSuccess() {
        failures = 0
    }

    fun onFailure(nowMs: Long) {
        failures++
        if (failures >= maxFailures) openedAtMs = nowMs
    }
}

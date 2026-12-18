package fr.hexoria.volt.ev.radar

/**
 * Driver settings of the speed assistant. Zones follow the law of the country; speeding warnings are legal
 * everywhere.
 */
data class SpeedAssistPrefs(
    val dangerZones: Boolean = true,
    val dangerZoneVoice: Boolean = true,
    val overspeedVoice: Boolean = false,
    /** Margin above the limit before warning, in km/h. */
    val overspeedToleranceKmh: Int = DEFAULT_TOLERANCE_KMH,
) {
    companion object {
        const val DEFAULT_TOLERANCE_KMH = 3
    }
}

enum class SpeedAssistCueKind { DANGER_ZONE, OVERSPEED }

/**
 * Something to say once. [id] is stable for the subject (one zone, one limit), so the voice engine never
 * queues it twice.
 */
data class SpeedAssistCue(val kind: SpeedAssistCueKind, val id: String, val zoneLengthM: Double?, val limitKmh: Int?)

/**
 * What to show now. [zone] is the danger zone the vehicle is in, with [zoneRemainingM] left; [overspeed] is a
 * sustained speed above the limit plus tolerance.
 */
data class SpeedAssistState(
    val zone: DangerZone?,
    val zoneRemainingM: Double?,
    val overspeed: Boolean,
    val cues: List<SpeedAssistCue>,
) {
    companion object {
        val NONE = SpeedAssistState(null, null, false, emptyList())
    }
}

/**
 * Speed assistant during navigation: French danger zones and speeding warnings. Pure state machine, fed every
 * navigation update. Not thread-safe: main thread.
 *
 * - Zones only where [CameraRule.DANGER_ZONE_ONLY] applies; nowhere when the rule is [CameraRule.FORBIDDEN].
 * - A zone is announced once, on entry. Its text never says "radar" nor where the camera is.
 * - Speeding: the speed must stay above the limit plus tolerance for [SUSTAIN_MS] (GPS noise); spoken once per
 *   episode and per limit, again only after a return under the limit.
 */
class SpeedAssistEngine {
    private val announcedZones = HashSet<Double>()
    private var overSinceMs: Long? = null
    private var overspeed = false
    private var cuedLimit: Int? = null

    @Suppress("LongParameterList")
    fun update(
        passedM: Double,
        speedKmh: Double?,
        limitKmh: Int?,
        zones: List<DangerZone>,
        rule: CameraRule,
        prefs: SpeedAssistPrefs,
        nowMs: Long,
    ): SpeedAssistState {
        val cues = ArrayList<SpeedAssistCue>(2)
        val zone = if (rule == CameraRule.DANGER_ZONE_ONLY && prefs.dangerZones) {
            zones.firstOrNull { it.contains(passedM) }
        } else {
            null
        }
        if (zone != null && announcedZones.add(zone.startM) && prefs.dangerZoneVoice) {
            cues += SpeedAssistCue(SpeedAssistCueKind.DANGER_ZONE, "zone.${zone.startM.toLong()}", zone.lengthM, null)
        }
        updateOverspeed(speedKmh, limitKmh, prefs, nowMs)?.let { cues += it }
        return SpeedAssistState(zone, zone?.let { it.endM - passedM }, overspeed, cues)
    }

    fun reset() {
        announcedZones.clear()
        overSinceMs = null
        overspeed = false
        cuedLimit = null
    }

    private fun updateOverspeed(
        speedKmh: Double?,
        limitKmh: Int?,
        prefs: SpeedAssistPrefs,
        nowMs: Long,
    ): SpeedAssistCue? {
        val over = speedKmh != null && limitKmh != null && limitKmh > 0 &&
            speedKmh > limitKmh + prefs.overspeedToleranceKmh
        if (!over) {
            overSinceMs = null
            overspeed = false
            cuedLimit = null
            return null
        }
        val since = overSinceMs ?: nowMs.also { overSinceMs = it }
        overspeed = nowMs - since >= SUSTAIN_MS
        // Once per episode above a given limit: a new limit sign while still too fast is a new subject.
        if (!overspeed || !prefs.overspeedVoice || cuedLimit == limitKmh) return null
        cuedLimit = limitKmh
        return SpeedAssistCue(SpeedAssistCueKind.OVERSPEED, "overspeed.$limitKmh", null, limitKmh)
    }

    companion object {
        const val SUSTAIN_MS = 3_000L
    }
}

/**
 * Latest speed assistant state, published by the phone app and read by the Android Auto screens (which cannot
 * see the app module). A state older than [MAX_AGE_MS] is ignored: navigation updates stopped.
 */
object SpeedAssistBoard {
    const val MAX_AGE_MS = 5_000L

    @Volatile
    private var latest: Pair<SpeedAssistState, Long> = SpeedAssistState.NONE to Long.MIN_VALUE

    /** Count of danger zone entries, so a screen shows its entry alert once per zone. */
    @Volatile
    @get:JvmStatic
    var zoneEntries: Int = 0
        private set

    @JvmStatic
    fun publish(state: SpeedAssistState, elapsedMs: Long) {
        if (entered(state)) zoneEntries++
        latest = state to elapsedMs
    }

    @JvmStatic
    fun current(elapsedMs: Long): SpeedAssistState {
        val (state, at) = latest
        return if (at == Long.MIN_VALUE || elapsedMs - at > MAX_AGE_MS) SpeedAssistState.NONE else state
    }

    @JvmStatic
    fun clear() {
        latest = SpeedAssistState.NONE to Long.MIN_VALUE
    }

    private fun entered(state: SpeedAssistState): Boolean {
        val previous = latest.first.zone
        return state.zone != null && state.zone != previous
    }
}

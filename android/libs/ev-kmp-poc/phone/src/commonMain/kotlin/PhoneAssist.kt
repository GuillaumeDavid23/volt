package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.announce.AnnouncementResult
import fr.hexoria.volt.ev.announce.AnnouncementUrgency
import fr.hexoria.volt.ev.announce.DriverAnnouncement
import fr.hexoria.volt.ev.announce.DriverAnnouncer
import fr.hexoria.volt.ev.announce.PendingAnnouncement
import fr.hexoria.volt.ev.radar.CameraRule
import fr.hexoria.volt.ev.radar.DangerZone
import fr.hexoria.volt.ev.radar.DangerZonePlanner
import fr.hexoria.volt.ev.radar.RouteCamera
import fr.hexoria.volt.ev.radar.SpeedAssistCue
import fr.hexoria.volt.ev.radar.SpeedAssistCueKind
import fr.hexoria.volt.ev.radar.SpeedAssistEngine
import fr.hexoria.volt.ev.radar.SpeedAssistPrefs
import fr.hexoria.volt.ev.radar.SpeedAssistState
import fr.hexoria.volt.ev.radar.SpeedCameraRules
import fr.hexoria.volt.ev.voice.AnnouncementKind
import fr.hexoria.volt.ev.voice.AnnouncementVerdict
import fr.hexoria.volt.ev.voice.AudioContext
import fr.hexoria.volt.ev.voice.ManeuverProximity
import fr.hexoria.volt.ev.voice.SecondaryAnnouncementPolicy
import kotlin.math.roundToInt

/** The voice that reads the manoeuvres, which everything else gives way to. Main thread. */
interface PhoneSpeaker {
    /** Whether the driver lets the guidance speak. */
    fun isOn(): Boolean

    fun isSpeaking(): Boolean

    /** Negative when unknown. */
    fun metersToTurn(): Double

    /** Said after what is being said. */
    fun speak(text: String)
}

/** Says what is not a manoeuvre, when no manoeuvre is near: VoltDriverAnnouncer of Android over one voice. */
internal class PhoneAnnouncer(private val speaker: PhoneSpeaker, private val clock: () -> Long) : DriverAnnouncer {
    private var spokeAtMs: Long? = null

    /** To call at each position, to know when the voice ended. */
    fun listen() {
        if (speaker.isSpeaking()) spokeAtMs = clock()
    }

    override fun submit(announcement: DriverAnnouncement, speedMps: Double?): AnnouncementResult {
        if (!speaker.isOn()) return AnnouncementResult.DROPPED
        // Even urgent, it would only be read after the sentence being said.
        if (speaker.isSpeaking()) return AnnouncementResult.RETRY_LATER
        val urgent = announcement.urgency == AnnouncementUrgency.URGENT
        val verdict = SecondaryAnnouncementPolicy.verdict(
            if (urgent) AnnouncementKind.EV_LOW_BATTERY else AnnouncementKind.DRIVING_ALERT,
            speaker.metersToTurn().takeIf { it >= 0 }?.let { ManeuverProximity(it, speedMps) },
            AudioContext(voiceBusy = false, msSinceLastSpeech = spokeAtMs?.let { clock() - it }),
        )
        if (verdict != AnnouncementVerdict.QUEUED) return AnnouncementResult.RETRY_LATER
        speaker.speak(announcement.text)
        spokeAtMs = clock()
        return AnnouncementResult.QUEUED
    }
}

/** What the speed assistant asks of the map. */
interface PhoneAssistMap {
    /** Five figures for each camera of the route: metres from its start, latitude, longitude, 1 on a motorway, km/h. */
    fun routeCameras(): DoubleArray?

    /** The map the place is on, null without any. */
    fun mapAt(latitude: Double, longitude: Double): String?
}

/**
 * The danger zones of France and the speed warnings: SpeedAssistCenter of Android. The place of a camera, which the law
 * forbids to tell, never leaves this class. Main thread only.
 */
class PhoneAssist internal constructor(
    private val map: PhoneAssistMap,
    private val announcer: PhoneAnnouncer,
    private val clock: () -> Long,
) {
    private val engine = SpeedAssistEngine()
    private val voice = PendingAnnouncement()
    private var zones: List<DangerZone>? = null
    private var rule = CameraRule.FORBIDDEN
    private var lookedAtMs: Long? = null
    private var state = SpeedAssistState.NONE
    private var stateAtMs = 0L

    /** The driver's choices. */
    var showsZones = true
    var saysZones = true
    var saysOverspeed = false
    var toleranceKmh: Int = SpeedAssistPrefs.DEFAULT_TOLERANCE_KMH

    /** The sentence for a zone, with its length in metres, and for a limit, in km/h. */
    var zoneWords: ((Double) -> String)? = null
    var overspeedWords: ((Int) -> String)? = null

    /** How many zones were entered, for an alert at the entry of each. */
    var zoneEntries = 0
        private set

    /** What is left of the zone the car is in, null outside or without a recent position. */
    val zoneLeftM: Double? get() = state.zoneRemainingM?.takeIf { clock() - stateAtMs <= MAX_AGE_MS }

    internal fun routeBuilt() {
        zones = null
    }

    /** To call at each position of the guidance. [speedMps] and [limitMps] are negative when unknown, or without limit 0. */
    fun follow(latitude: Double, longitude: Double, passedM: Double, speedMps: Double, limitMps: Double) {
        val now = clock()
        if (lookedAtMs?.let { now - it < LOOKUP_MS } != true) {
            lookedAtMs = now
            // No map under the car: no camera either, the last rule stays.
            map.mapAt(latitude, longitude)?.let { rule = SpeedCameraRules.ruleFor(it) }
        }
        val routeZones = zones ?: DangerZonePlanner.plan(cameras()).also { zones = it }
        val speed = speedMps.takeIf { it >= 0 }
        val limitKmh = limitMps.takeIf { it > 0 }?.let { (it * MPS_TO_KMH).roundToInt() }
        val prefs = SpeedAssistPrefs(showsZones, saysZones, saysOverspeed, toleranceKmh)
        val next = engine.update(passedM, speed?.let { it * MPS_TO_KMH }, limitKmh, routeZones, rule, prefs, now)
        if (next.zone != null && next.zone != state.zone) zoneEntries++
        state = next
        stateAtMs = now
        next.cues.lastOrNull()?.let(::announcement)?.let { voice.set(it, now) }
        voice.flush(now, speed, announcer::submit)
    }

    private fun cameras(): List<RouteCamera> {
        val flat = map.routeCameras() ?: return emptyList()
        return List(flat.size / FIELDS_PER_CAMERA) { i ->
            val o = i * FIELDS_PER_CAMERA
            val limit = flat[o + 4].takeUnless { it.isNaN() }?.roundToInt()
            RouteCamera(flat[o], flat[o + 1], flat[o + 2], motorway = flat[o + 3] > 0.0, roadLimitKmh = limit)
        }
    }

    private fun announcement(cue: SpeedAssistCue): DriverAnnouncement? {
        val zone = cue.kind == SpeedAssistCueKind.DANGER_ZONE
        val text = if (zone) {
            zoneWords?.invoke(checkNotNull(cue.zoneLengthM))
        } else {
            overspeedWords?.invoke(checkNotNull(cue.limitKmh))
        }
        val validMs = if (zone) ZONE_VALIDITY_MS else OVERSPEED_VALIDITY_MS
        return text?.let { DriverAnnouncement("volt.assist.${cue.id}", it, AnnouncementUrgency.SECONDARY, validMs) }
    }

    /** The guidance is over. */
    internal fun stopped() {
        engine.reset()
        voice.clear()
        zones = null
        lookedAtMs = null
        state = SpeedAssistState.NONE
    }

    private companion object {
        const val LOOKUP_MS = 20_000L
        const val MAX_AGE_MS = 5_000L
        const val ZONE_VALIDITY_MS = 20_000L
        const val OVERSPEED_VALIDITY_MS = 10_000L
        const val MPS_TO_KMH = 3.6
        const val FIELDS_PER_CAMERA = 5
    }
}

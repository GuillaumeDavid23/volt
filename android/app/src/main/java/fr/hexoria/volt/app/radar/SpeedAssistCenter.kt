package fr.hexoria.volt.app.radar

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import androidx.annotation.MainThread
import androidx.preference.PreferenceManager
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.settings.SpeedCameraMode
import app.organicmaps.sdk.util.StringUtils
import fr.hexoria.volt.ev.announce.AnnouncementUrgency
import fr.hexoria.volt.ev.announce.DriverAnnouncement
import fr.hexoria.volt.ev.announce.DriverAnnouncements
import fr.hexoria.volt.ev.announce.PendingAnnouncement
import fr.hexoria.volt.ev.radar.CameraRule
import fr.hexoria.volt.ev.radar.DangerZone
import fr.hexoria.volt.ev.radar.DangerZonePlanner
import fr.hexoria.volt.ev.radar.RouteCamera
import fr.hexoria.volt.ev.radar.SpeedAssistBoard
import fr.hexoria.volt.ev.radar.SpeedAssistCue
import fr.hexoria.volt.ev.radar.SpeedAssistCueKind
import fr.hexoria.volt.ev.radar.SpeedAssistEngine
import fr.hexoria.volt.ev.radar.SpeedAssistPrefs
import fr.hexoria.volt.ev.radar.SpeedAssistState
import fr.hexoria.volt.ev.radar.SpeedCameraRules
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Speed assistant during navigation (see [SpeedAssistEngine]): danger zones where the law allows them, speeding
 * warnings everywhere. Fed by every navigation update; its [state] is read by the navigation panel.
 *
 * The camera warnings inherited from Organic Maps give the exact position of each camera, which French law
 * forbids: they are switched off for good (mode NEVER, which also hides the camera mark on the route), and the
 * matching Organic Maps setting is hidden.
 *
 * Voice goes through [DriverAnnouncements] only, like the driving alerts, so the voice engine arbitrates between
 * them and the maneuver instructions; with the experimental VoltNav voice off, the system voice speaks.
 */
object SpeedAssistCenter {
    const val KEY_ZONES = "volt_assist_zones"
    const val KEY_ZONE_VOICE = "volt_assist_zone_voice"
    const val KEY_OVERSPEED_VOICE = "volt_assist_overspeed_voice"
    const val KEY_TOLERANCE = "volt_assist_tolerance"

    private const val LOOKUP_MS = 20_000L
    private const val ZONE_VOICE_VALIDITY_MS = 20_000L
    private const val OVERSPEED_VOICE_VALIDITY_MS = 10_000L
    private const val VOICE_ID_PREFIX = "volt.assist."
    private const val MPS_TO_KMH = 3.6
    private const val METERS_PER_KM = 1000.0
    private const val FIELDS_PER_CAMERA = 5

    private val engine = SpeedAssistEngine()
    private val voice = PendingAnnouncement()
    private var lastLookupMs: Long? = null
    private var rule = CameraRule.FORBIDDEN
    private var zones: List<DangerZone>? = null
    private var listening = false
    private var coreListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    /** What the navigation panel shows now. */
    @Volatile
    var state: SpeedAssistState = SpeedAssistState.NONE
        private set

    /** Switches the exact-position camera warnings of Organic Maps off. Needs the native core (VoltAppStart). */
    @JvmStatic
    fun disableCoreCameraWarnings(context: Context) {
        Framework.setSpeedCamerasMode(SpeedCameraMode.NEVER)
        if (coreListener != null) return
        val key = context.getString(R.string.pref_tts_speed_cameras)
        // Even if the old setting is changed somehow, the core mode goes back to NEVER at once.
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == key) Framework.setSpeedCamerasMode(SpeedCameraMode.NEVER)
        }
        coreListener = listener
        PreferenceManager.getDefaultSharedPreferences(context).registerOnSharedPreferenceChangeListener(listener)
    }

    @MainThread
    @JvmStatic
    fun onNavigationUpdate(context: Context, info: RoutingInfo) {
        val app = context.applicationContext
        startListening()
        val now = SystemClock.elapsedRealtime()
        val location = MwmApplication.from(app).locationHelper.savedLocation
        if (lastLookupMs?.let { now - it < LOOKUP_MS } != true) {
            lastLookupMs = now
            // No map under the vehicle: no camera data either, keep the last rule.
            location?.let { MapManager.nativeFindCountry(it.latitude, it.longitude) }
                ?.let { rule = SpeedCameraRules.ruleFor(it) }
        }
        val routeZones = zones ?: loadZones().also { zones = it }
        val speedKmh = location?.takeIf { it.hasSpeed() }?.let { it.speed * MPS_TO_KMH }
        val limitKmh = info.speedLimitMps.takeIf { it > 0 }?.let { (it * MPS_TO_KMH).roundToInt() }
        val passed = Framework.nativeGetRouteDistanceFromBeginM()
        val next = engine.update(passed, speedKmh, limitKmh, routeZones, rule, prefs(app), now)
        state = next
        SpeedAssistBoard.publish(next, now)
        next.cues.lastOrNull()?.let { voice.set(announcement(app, it), now) }
        voice.flush(now, location?.takeIf { it.hasSpeed() }?.speed?.toDouble(), DriverAnnouncements::submit)
    }

    /** Navigation stopped. */
    @MainThread
    @JvmStatic
    fun reset() {
        engine.reset()
        voice.clear()
        zones = null
        lastLookupMs = null
        state = SpeedAssistState.NONE
        SpeedAssistBoard.clear()
    }

    /** Banner text for the navigation panel, or null when not in a danger zone. */
    @JvmStatic
    fun banner(context: Context): String? {
        val remaining = state.zoneRemainingM ?: return null
        return context.getString(R.string.volt_assist_banner, distance(context, remaining, spoken = false))
    }

    private fun startListening() {
        if (listening) return
        listening = true
        // A new route (rerouting included) has other cameras.
        RoutingController.get().addRouteBuiltListener { zones = null }
    }

    private fun loadZones(): List<DangerZone> {
        val flat = Framework.nativeGetRouteSpeedCameras() ?: return emptyList()
        val cameras = (0 until flat.size / FIELDS_PER_CAMERA).map { i ->
            val o = i * FIELDS_PER_CAMERA
            RouteCamera(
                distanceM = flat[o],
                lat = flat[o + 1],
                lon = flat[o + 2],
                motorway = flat[o + 3] > 0.0,
                roadLimitKmh = flat[o + 4].takeUnless { it.isNaN() }?.roundToInt(),
            )
        }
        return DangerZonePlanner.plan(cameras)
    }

    private fun prefs(context: Context): SpeedAssistPrefs {
        val p = PreferenceManager.getDefaultSharedPreferences(context)
        val defaults = SpeedAssistPrefs()
        return SpeedAssistPrefs(
            dangerZones = p.getBoolean(KEY_ZONES, defaults.dangerZones),
            dangerZoneVoice = p.getBoolean(KEY_ZONE_VOICE, defaults.dangerZoneVoice),
            overspeedVoice = p.getBoolean(KEY_OVERSPEED_VOICE, defaults.overspeedVoice),
            overspeedToleranceKmh = p.getString(KEY_TOLERANCE, null)?.toIntOrNull()
                ?: defaults.overspeedToleranceKmh,
        )
    }

    private fun announcement(context: Context, cue: SpeedAssistCue): DriverAnnouncement = when (cue.kind) {
        SpeedAssistCueKind.DANGER_ZONE -> DriverAnnouncement(
            VOICE_ID_PREFIX + cue.id,
            context.getString(
                R.string.volt_assist_spoken_zone,
                distance(context, checkNotNull(cue.zoneLengthM), spoken = true),
            ),
            AnnouncementUrgency.SECONDARY,
            ZONE_VOICE_VALIDITY_MS,
        )

        SpeedAssistCueKind.OVERSPEED -> DriverAnnouncement(
            VOICE_ID_PREFIX + cue.id,
            context.getString(
                R.string.volt_assist_spoken_overspeed,
                StringUtils.nativeFormatSpeed(checkNotNull(cue.limitKmh) / MPS_TO_KMH),
            ),
            AnnouncementUrgency.SECONDARY,
            OVERSPEED_VOICE_VALIDITY_MS,
        )
    }

    // Zones exist only in France: metric units.
    private fun distance(context: Context, meters: Double, spoken: Boolean): String = if (meters >= METERS_PER_KM) {
        val km = String.format(
            Locale.getDefault(),
            "%.1f",
            meters / METERS_PER_KM,
        ).removeSuffix(",0").removeSuffix(".0")
        context.getString(if (spoken) R.string.volt_assist_km_spoken else R.string.volt_assist_km, km)
    } else {
        val rounded = ((meters / 50.0).roundToInt() * 50).coerceAtLeast(50)
        context.getString(if (spoken) R.string.volt_assist_m_spoken else R.string.volt_assist_m, rounded)
    }
}

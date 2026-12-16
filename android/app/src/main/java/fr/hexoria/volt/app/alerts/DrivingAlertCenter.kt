package fr.hexoria.volt.app.alerts

import android.content.Context
import android.location.Location
import android.os.SystemClock
import androidx.annotation.MainThread
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.sound.TtsPlayer
import app.organicmaps.sdk.util.Distance
import fr.hexoria.volt.ev.ChargingStopMarks
import fr.hexoria.volt.ev.TelemetryStatus
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.alerts.AlertPriority
import fr.hexoria.volt.ev.alerts.ChargingStopAhead
import fr.hexoria.volt.ev.alerts.DrivingAlertBoard
import fr.hexoria.volt.ev.alerts.DrivingAlertEngine
import fr.hexoria.volt.ev.alerts.DrivingSnapshot

/**
 * Feeds [DrivingAlertEngine] from navigation updates and delivers its alerts once, to every channel: notification,
 * voice and, through [DrivingAlertBoard], Android Auto. Called from the navigation notification renderer, so it only
 * runs while navigating. Does nothing unless the driver enabled alerts (off by default).
 */
object DrivingAlertCenter {
    /** Battery and route state change slowly: evaluating every few seconds is enough and saves JNI calls. */
    private const val EVAL_INTERVAL_MS = 5_000L

    /** Never speak over an imminent turn instruction. */
    private const val MIN_TURN_DISTANCE_TO_SPEAK_M = 500.0
    private const val METERS_PER_KM = 1000.0
    private const val NEAR_ARRIVAL_M = 300.0
    private const val METERS_PER_FOOT = 0.3048
    private const val METERS_PER_MILE = 1609.344

    private val engine = DrivingAlertEngine()
    private var lastEvalMs = Long.MIN_VALUE

    @MainThread
    @JvmStatic
    fun onNavigationUpdate(context: Context, info: RoutingInfo) {
        val now = SystemClock.elapsedRealtime()
        // Near the destination every update counts: the route may finish before the next periodic evaluation.
        val nearArrival = info.distToTarget.meters() < NEAR_ARRIVAL_M
        if (!nearArrival && lastEvalMs != Long.MIN_VALUE && now - lastEvalMs < EVAL_INTERVAL_MS) return
        lastEvalMs = now

        val prefs = DrivingAlertPrefs.load(context)
        if (!prefs.enabled) return

        val alert = engine.update(snapshot(context, info, now), prefs) ?: return
        DrivingAlertBoard.publish(alert, now)
        DrivingAlertNotifier.post(context, alert)
        if (prefs.voice && alert.priority != AlertPriority.INFO && canSpeak(info)) {
            TtsPlayer.INSTANCE.speak(DrivingAlertText.spoken(context, alert))
        }
    }

    /** End of navigation: re-arms every alert for the next trip. */
    @JvmStatic
    fun reset() {
        engine.reset()
        lastEvalMs = Long.MIN_VALUE
        DrivingAlertBoard.clear()
    }

    private fun canSpeak(info: RoutingInfo): Boolean =
        TtsPlayer.isEnabled() && (info.distToTurn.meters().takeIf { !it.isNaN() } ?: 0.0) > MIN_TURN_DISTANCE_TO_SPEAK_M

    private fun snapshot(context: Context, info: RoutingInfo, now: Long): DrivingSnapshot {
        val wall = System.currentTimeMillis()
        val remainingKm = info.distToTarget.takeIf { it.isValid }?.meters()?.div(METERS_PER_KM)
        val stops = Framework.nativeGetRoutePoints().filter {
            it.mPointType == RouteMarkType.Intermediate && !it.mIsPassed && ChargingStopMarks.isChargingStop(it.mTitle)
        }
        // One read of the vehicle (PR #9): the battery and the arrival estimate below come from the same reading.
        val telemetry = VoltVehicle.snapshot(remainingKm, info.totalTimeInSeconds.toDouble(), stops.isNotEmpty(), wall)
        val here: Location? = MwmApplication.from(context).locationHelper.savedLocation
        val next = stops.firstOrNull()?.let { stop ->
            here?.let {
                val result = FloatArray(1)
                Location.distanceBetween(it.latitude, it.longitude, stop.mLat, stop.mLon, result)
                val name = stop.mTitle.orEmpty().removePrefix(ChargingStopMarks.TITLE_PREFIX)
                ChargingStopAhead(name, result[0] / METERS_PER_KM)
            }
        }
        return DrivingSnapshot(
            elapsedMs = now,
            wallMs = wall,
            battery = telemetry.battery,
            telemetrySource = telemetry.status != TelemetryStatus.NO_SOURCE,
            arrival = telemetry.arrival,
            chargingStopsAhead = stops.isNotEmpty(),
            nextChargingStop = next,
            remainingKm = remainingKm,
        )
    }

    /** [Distance.mDistance] is in display units (same conversion as VoltCarUi.toKm). */
    private fun Distance.meters(): Double = if (!isValid) {
        Double.NaN
    } else {
        when (mUnits) {
            Distance.Units.Meters -> mDistance
            Distance.Units.Kilometers -> mDistance * METERS_PER_KM
            Distance.Units.Feet -> mDistance * METERS_PER_FOOT
            Distance.Units.Miles -> mDistance * METERS_PER_MILE
        }
    }
}

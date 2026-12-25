package fr.hexoria.volt.app.alerts

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.MainThread
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.util.Distance
import fr.hexoria.volt.app.voice.spokenContext
import fr.hexoria.volt.ev.ChargingStopMarks
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.TelemetryStatus
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.alerts.AlertKind
import fr.hexoria.volt.ev.alerts.AlertPreferences
import fr.hexoria.volt.ev.alerts.AlertPriority
import fr.hexoria.volt.ev.alerts.ChargeOutlook
import fr.hexoria.volt.ev.alerts.ChargingStopAhead
import fr.hexoria.volt.ev.alerts.DrivingAlert
import fr.hexoria.volt.ev.alerts.DrivingAlertBoard
import fr.hexoria.volt.ev.alerts.DrivingAlertEngine
import fr.hexoria.volt.ev.alerts.DrivingSnapshot
import fr.hexoria.volt.ev.alerts.EstimatorSocModel
import fr.hexoria.volt.ev.alerts.TelemetryInput
import fr.hexoria.volt.ev.alerts.TripInput
import fr.hexoria.volt.ev.announce.AnnouncementUrgency
import fr.hexoria.volt.ev.announce.DriverAnnouncement
import fr.hexoria.volt.ev.announce.DriverAnnouncements
import fr.hexoria.volt.ev.announce.PendingAnnouncement
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import java.util.Locale

/**
 * Feeds [DrivingAlertEngine] and delivers its alerts once, to every channel: notification, voice (through
 * [DriverAnnouncements] only) and, through [DrivingAlertBoard], Android Auto. Does nothing unless the driver enabled
 * alerts (off by default).
 *
 * Lifecycle: starts with the first navigation update, re-evaluates every [TICK_MS] even without GPS updates
 * (telemetry lost, source changed), reports the arrival from the router's own event ([onRouteFinished]) and
 * withdraws every alert of the trip when navigation stops. Main thread only.
 */
object DrivingAlertCenter {
    /** Battery and route state change slowly: evaluating every few seconds is enough and saves JNI calls. */
    private const val EVAL_INTERVAL_MS = 5_000L

    /** Re-evaluation without location updates (tunnel, stopped car), for telemetry loss and source changes. */
    private const val TICK_MS = 10_000L

    /** A spoken alert not said within this delay is outdated. */
    private const val VOICE_VALIDITY_MS = 60_000L
    private const val VOICE_ID_PREFIX = "volt.alert."
    private const val METERS_PER_KM = 1000.0
    private const val METERS_PER_FOOT = 0.3048
    private const val METERS_PER_MILE = 1609.344

    private val engine = DrivingAlertEngine()
    private val voice = PendingAnnouncement()
    private var voiceKind: AlertKind? = null
    private val handler = Handler(Looper.getMainLooper())
    private val tick = Runnable { onTick() }
    private var appContext: Context? = null
    private var listening = false
    private var lastEvalMs = Long.MIN_VALUE
    private var lastInfo: RoutingInfo? = null
    private var corridor: RouteCorridor? = null

    @MainThread
    @JvmStatic
    fun onNavigationUpdate(context: Context, info: RoutingInfo) {
        startListening(context)
        lastInfo = info
        val now = SystemClock.elapsedRealtime()
        if (lastEvalMs != Long.MIN_VALUE && now - lastEvalMs < EVAL_INTERVAL_MS) return
        evaluate(context, now)
    }

    /** The router reported the end of the route, just before navigation stops. */
    @MainThread
    @JvmStatic
    fun onRouteFinished(context: Context) {
        val prefs = DrivingAlertPrefs.load(context)
        if (!prefs.enabled) return
        val now = SystemClock.elapsedRealtime()
        engine.arrived(snapshot(now, lastInfo), prefs)?.let { deliver(context, it, prefs, now) }
    }

    /** Navigation stopped (or its service was destroyed): ends the trip and withdraws its alerts but the arrival. */
    @MainThread
    @JvmStatic
    fun reset() {
        handler.removeCallbacks(tick)
        engine.reset()
        voice.clear()
        voiceKind = null
        lastEvalMs = Long.MIN_VALUE
        lastInfo = null
        corridor = null
        DrivingAlertBoard.clear()
        appContext?.let { DrivingAlertNotifier.withdrawTrip(it) }
    }

    /** The driver turned alerts off: nothing of them may stay on screen or in the voice queue. */
    @MainThread
    @JvmStatic
    fun onDisabled(context: Context) {
        voice.clear()
        voiceKind = null
        DrivingAlertBoard.clear()
        DrivingAlertNotifier.withdrawAll(context)
    }

    private fun startListening(context: Context) {
        if (appContext == null) appContext = context.applicationContext
        if (!listening) {
            listening = true
            val controller = RoutingController.get()
            controller.addNavigationStateListener { active -> if (active) scheduleTick() else reset() }
            // A new route (rerouting included) moves the stops: the corridor must be rebuilt.
            controller.addRouteBuiltListener { corridor = null }
        }
        scheduleTick()
    }

    private fun scheduleTick() {
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, TICK_MS)
    }

    private fun onTick() {
        val context = appContext ?: return
        if (!RoutingController.get().isNavigating) return
        evaluate(context, SystemClock.elapsedRealtime())
        scheduleTick()
    }

    private fun evaluate(context: Context, now: Long) {
        lastEvalMs = now
        val prefs = DrivingAlertPrefs.load(context)
        if (!prefs.enabled) {
            onDisabled(context)
            return
        }
        // The charge proposal (Alpha 6) already says it, with a station: never twice.
        val asked = DriverQuestions.board.current is DriverQuestion.AddCharge
        val update = engine.update(snapshot(now, lastInfo), prefs.copy(charge = prefs.charge && !asked))
        if (update.resolved.isNotEmpty()) {
            DrivingAlertNotifier.withdraw(context, update.resolved)
            DrivingAlertBoard.resolve(update.resolved)
            if (voiceKind in update.resolved) {
                voice.clear()
                voiceKind = null
            }
        }
        update.alert?.let { deliver(context, it, prefs, now) }
        voice.flush(now, speedMps(context), DriverAnnouncements::submit)
    }

    private fun deliver(context: Context, alert: DrivingAlert, prefs: AlertPreferences, now: Long) {
        DrivingAlertBoard.publish(alert, now)
        DrivingAlertNotifier.post(context, alert)
        if (!prefs.voice || alert.priority == AlertPriority.INFO) return
        val urgency = if (alert.priority == AlertPriority.CRITICAL) {
            AnnouncementUrgency.URGENT
        } else {
            AnnouncementUrgency.SECONDARY
        }
        val text = DrivingAlertText.spoken(spokenContext(context), alert)
        voice.set(DriverAnnouncement(VOICE_ID_PREFIX + alert.kind.name, text, urgency, VOICE_VALIDITY_MS), now)
        voiceKind = alert.kind
    }

    private fun snapshot(now: Long, info: RoutingInfo?): DrivingSnapshot = DrivingSnapshot(
        elapsedMs = now,
        telemetry = readTelemetry(System.currentTimeMillis()),
        trip = info?.let(::tripInput) ?: TripInput(null, null, null, false),
        model = EstimatorSocModel(VoltVehicle.planningProfile(), VoltVehicle.estimator, VoltVehicle.inTripRatio()),
    )

    /**
     * The only read of the vehicle source for alerts (PR #9 snapshot): one reading per decision, every estimate is
     * computed by the engine from it; display-only sources (Android Auto host data) are excluded. A plug-in hybrid
     * with a low battery goes on with its engine: no alert on it.
     */
    private fun readTelemetry(wallMs: Long): TelemetryInput = VoltVehicle.snapshot(nowMs = wallMs).let {
        val plugIn = it.vehicle.plugInHybrid
        TelemetryInput(
            wallMs,
            it.battery.takeUnless { plugIn },
            it.usable && !plugIn,
            sourceConfigured = it.status != TelemetryStatus.NO_SOURCE && !plugIn,
            readingMarginPercent = if (it.battery?.origin == DataOrigin.MANUAL) {
                ChargeOutlook.MANUAL_READING_MARGIN_PERCENT
            } else {
                0.0
            },
        )
    }

    private fun tripInput(info: RoutingInfo): TripInput {
        val remainingKm = info.distToTarget.meters().takeIf { it.isFinite() }?.div(METERS_PER_KM)
            ?.let { fr.hexoria.volt.ev.VoltVehicle.remainingKm(it, info.completionPercent) }
        val remainingS = info.totalTimeInSeconds.toDouble().takeIf { it >= 0 }
        val stops = Framework.nativeGetRoutePoints().filter {
            !it.mIsPassed && fr.hexoria.volt.app.VoltAutoStops.isChargingStop(it)
        }
        val next = stops.firstOrNull()?.let { stop ->
            remainingKm?.let { km -> stopAhead(stop, km) }
        }
        return TripInput(remainingKm, remainingS, next, stops.isNotEmpty())
    }

    /** The stop with its distance along the route (not straight line), or null if it cannot be placed. */
    private fun stopAhead(stop: RouteMarkData, remainingKm: Double): ChargingStopAhead? {
        val route = routeCorridor(remainingKm) ?: return null
        val km = route.kmAhead(stop.mLat, stop.mLon, remainingKm) ?: return null
        val name = stop.mTitle.orEmpty().removePrefix(ChargingStopMarks.TITLE_PREFIX)
        return ChargingStopAhead(stopId(stop), name, km)
    }

    /** Unique per route point, unlike the station name that two stops can share. */
    private fun stopId(stop: RouteMarkData): String =
        String.format(Locale.ROOT, "%d:%.5f,%.5f", stop.mIntermediateIndex, stop.mLat, stop.mLon)

    private fun routeCorridor(remainingKm: Double): RouteCorridor? {
        val cached = corridor
        if (cached != null && remainingKm <= cached.lengthKm + 1.0) return cached
        val profile = Framework.nativeGetRouteEnergyProfile() ?: return null
        return RouteCorridor.fromFlat(profile).also { corridor = it }
    }

    private fun speedMps(context: Context): Double? = MwmApplication.from(context).locationHelper.savedLocation
        ?.takeIf { it.hasSpeed() }
        ?.speed
        ?.toDouble()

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

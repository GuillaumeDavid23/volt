package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.TelemetryStatus
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.alerts.AlertKind
import fr.hexoria.volt.ev.alerts.AlertPreferences
import fr.hexoria.volt.ev.alerts.AlertPriority
import fr.hexoria.volt.ev.alerts.ChargeOutlook
import fr.hexoria.volt.ev.alerts.ChargingStopAhead
import fr.hexoria.volt.ev.alerts.DrivingAlert
import fr.hexoria.volt.ev.alerts.DrivingAlertEngine
import fr.hexoria.volt.ev.alerts.DrivingSnapshot
import fr.hexoria.volt.ev.alerts.EstimatorSocModel
import fr.hexoria.volt.ev.alerts.TelemetryInput
import fr.hexoria.volt.ev.alerts.TripInput
import fr.hexoria.volt.ev.announce.AnnouncementUrgency
import fr.hexoria.volt.ev.announce.DriverAnnouncement
import fr.hexoria.volt.ev.announce.PendingAnnouncement
import fr.hexoria.volt.ev.notification.EvValueLabel
import kotlin.math.roundToInt

/** The driver's choices, as on Android: all off until asked for. */
class PhoneAlertPrefs(
    val isOn: Boolean,
    val battery: Boolean,
    val charge: Boolean,
    val chargerAhead: Boolean,
    val batteryLost: Boolean,
    val arrival: Boolean,
    val voice: Boolean,
    val reservePercent: Int,
)

/** An alert to deliver once. */
class PhoneAlert internal constructor(alert: DrivingAlert) {
    val kind: AlertKind = alert.kind
    val priority: AlertPriority = alert.priority

    /** Null when the alert shows no battery. */
    val batteryPercent: Int? = alert.socPercent?.roundToInt()
    val isMeasured: Boolean = alert.label != EvValueLabel.ESTIMATED && alert.label != EvValueLabel.SIMULATED

    /** The charging stop the alert is about, null for the destination. */
    val station: String? = alert.stationName
    val distanceKm: Double? = alert.distanceKm
}

/** The driving alerts: DrivingAlertCenter of Android. Main thread only. */
class PhoneAlerts internal constructor(
    private val phone: VoltPhone,
    private val map: PhoneMap,
    private val announcer: PhoneAnnouncer,
    private val clock: () -> Long,
) {
    private val engine = DrivingAlertEngine()
    private val voice = PendingAnnouncement()
    private var voiceKind: AlertKind? = null
    private var evaluatedAtMs: Long? = null
    private var trip: TripInput = NO_TRIP

    var onAlert: ((PhoneAlert) -> Unit)? = null

    /** What these alerts said is no longer true. */
    var onOver: ((List<AlertKind>) -> Unit)? = null

    /** The sentence of an alert. */
    var words: ((PhoneAlert) -> String)? = null

    private var choices = AlertPreferences()

    fun use(prefs: PhoneAlertPrefs) {
        val wasOn = choices.enabled
        choices = AlertPreferences(
            enabled = prefs.isOn,
            battery = prefs.battery,
            charge = prefs.charge,
            telemetryLost = prefs.batteryLost,
            chargerAhead = prefs.chargerAhead,
            arrival = prefs.arrival,
            voice = prefs.voice,
            reservePercent = prefs.reservePercent.toDouble(),
        )
        if (wasOn && !prefs.isOn) forget(AlertKind.entries)
    }

    private fun forget(kinds: List<AlertKind>) {
        voice.clear()
        voiceKind = null
        onOver?.invoke(kinds)
    }

    /** To call at each position of the guidance, and now and then without any. Figures as for [VoltPhone.arrival]. */
    fun follow(remainingKm: Double, remainingS: Double, completionPercent: Double, speedMps: Double) {
        if (!choices.enabled || !phone.isNavigating) return
        val now = clock()
        if (evaluatedAtMs?.let { now - it < EVERY_MS } == true) return
        evaluatedAtMs = now
        trip = trip(VoltVehicle.remainingKm(remainingKm, completionPercent), remainingS)
        val update = engine.update(snapshot(now), choices)
        if (update.resolved.isNotEmpty()) {
            if (voiceKind in update.resolved) {
                voice.clear()
                voiceKind = null
            }
            onOver?.invoke(update.resolved.toList())
        }
        update.alert?.let { deliver(it, now) }
        voice.flush(now, speedMps.takeIf { it >= 0 }, announcer::submit)
    }

    /** The router says that the destination is reached, just before the guidance ends. */
    fun arrived() {
        if (!choices.enabled) return
        val now = clock()
        engine.arrived(snapshot(now), choices)?.let { deliver(it, now) }
    }

    private fun deliver(alert: DrivingAlert, now: Long) {
        val told = PhoneAlert(alert)
        onAlert?.invoke(told)
        if (!choices.voice || alert.priority == AlertPriority.INFO) return
        val text = words?.invoke(told) ?: return
        val critical = alert.priority == AlertPriority.CRITICAL
        val urgency = if (critical) AnnouncementUrgency.URGENT else AnnouncementUrgency.SECONDARY
        voice.set(DriverAnnouncement("volt.alert.${alert.kind.name}", text, urgency, VOICE_VALIDITY_MS), now)
        voiceKind = alert.kind
    }

    private fun snapshot(now: Long) = DrivingSnapshot(
        elapsedMs = now,
        telemetry = telemetry(now),
        trip = trip,
        model = EstimatorSocModel(VoltVehicle.planningProfile(now), VoltVehicle.estimator, VoltVehicle.inTripRatio()),
    )

    /** One reading for the whole decision. A plug-in hybrid goes on with its engine: no alert on its battery. */
    private fun telemetry(now: Long): TelemetryInput {
        val read = VoltVehicle.snapshot(nowMs = now)
        val followed = !read.vehicle.plugInHybrid && phone.selected?.toEnergyProfile() != null
        val typed = read.battery?.origin == DataOrigin.MANUAL
        return TelemetryInput(
            now,
            read.battery.takeIf { followed },
            read.usable && followed,
            sourceConfigured = followed && read.status != TelemetryStatus.NO_SOURCE,
            readingMarginPercent = if (typed) ChargeOutlook.MANUAL_READING_MARGIN_PERCENT else 0.0,
        )
    }

    private fun trip(remainingKm: Double, remainingS: Double): TripInput {
        val ahead = map.points().filter {
            it.kind == PhonePointKind.STOP && !it.passed && it.title.startsWith(PhoneCharging.MARK)
        }
        val next = ahead.firstOrNull()?.let { stop ->
            // Without its distance along the road, the leg is unknown and the engine says nothing of it.
            phone.route?.kmAhead(stop.latitude, stop.longitude, remainingKm)?.let { km ->
                val id = "${stop.index}:${stop.latitude},${stop.longitude}"
                ChargingStopAhead(id, stop.title.removePrefix(PhoneCharging.MARK), km)
            }
        }
        return TripInput(remainingKm, remainingS, next, ahead.isNotEmpty())
    }

    /** The guidance is over: only the arrival stays true. */
    internal fun stopped() {
        engine.reset()
        evaluatedAtMs = null
        trip = NO_TRIP
        forget(AlertKind.entries - AlertKind.ARRIVED)
    }

    private companion object {
        val NO_TRIP = TripInput(null, null, null, false)
        const val EVERY_MS = 5_000L
        const val VOICE_VALIDITY_MS = 60_000L
    }
}

package fr.hexoria.volt.ev.alerts

import fr.hexoria.volt.ev.ArrivalEstimate
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.notification.EvNotificationDecision
import fr.hexoria.volt.ev.notification.EvNotificationEvent
import fr.hexoria.volt.ev.notification.EvNotificationPolicy
import fr.hexoria.volt.ev.notification.EvValueLabel

/** How much an alert may interrupt the driver. */
enum class AlertPriority {
    /** Silent notification, never spoken. */
    INFO,

    /** Notification; spoken only if the driver enabled voice alerts. */
    WARNING,

    /** Heads-up notification; spoken if voice alerts are on. */
    CRITICAL,
}

enum class AlertKind(val priority: AlertPriority) {
    BATTERY_CRITICAL(AlertPriority.CRITICAL),

    /** Estimated arrival below 0 % and no charging stop planned. */
    CHARGE_NEEDED(AlertPriority.CRITICAL),
    BATTERY_LOW(AlertPriority.WARNING),

    /** Battery reading lost while the trip depends on it (charging planned or tight arrival). */
    TELEMETRY_LOST(AlertPriority.WARNING),

    /** A charging stop added by Volt is close. */
    CHARGER_AHEAD(AlertPriority.INFO),
    ARRIVED(AlertPriority.INFO),
}

/**
 * One alert to deliver. Every figure carries [label]: how it must be presented (measured, estimated, simulated).
 * [label] is null when the alert shows no battery figure.
 */
data class DrivingAlert(
    val kind: AlertKind,
    val label: EvValueLabel? = null,
    val socPercent: Double? = null,
    val stationName: String? = null,
    val distanceKm: Double? = null,
) {
    val priority: AlertPriority get() = kind.priority
}

/** Charging stop added by Volt that is still ahead, with its straight-line distance from the car. */
data class ChargingStopAhead(val name: String, val distanceKm: Double)

/**
 * What the alert rules see at one instant.
 *
 * @param elapsedMs monotonic clock (not affected by a change of the system time), for repetition delays.
 * @param wallMs wall-clock time, compared with [BatteryState.timestampMs] for freshness.
 * @param battery last reading of the active source, possibly stale; null if none.
 * @param telemetrySource a battery source (adapter, manual entry, simulator) is configured.
 * @param arrival estimate shown on screen, null without fresh data.
 * @param remainingKm distance left on the route, null if unknown.
 */
data class DrivingSnapshot(
    val elapsedMs: Long,
    val wallMs: Long,
    val battery: BatteryState?,
    val telemetrySource: Boolean,
    val arrival: ArrivalEstimate?,
    val chargingStopsAhead: Boolean,
    val nextChargingStop: ChargingStopAhead?,
    val remainingKm: Double?,
)

/** Driver choices. Everything is off by default until validated on the road. */
data class AlertPreferences(
    val enabled: Boolean = false,
    val battery: Boolean = true,
    val chargeNeeded: Boolean = true,
    val telemetryLost: Boolean = true,
    val chargerAhead: Boolean = true,
    val arrival: Boolean = true,
    val voice: Boolean = false,
    /** Debug builds only: lets simulator data trigger alerts, always labelled as simulated. */
    val allowSimulated: Boolean = false,
) {
    fun allows(kind: AlertKind): Boolean = enabled &&
        when (kind) {
            AlertKind.BATTERY_CRITICAL, AlertKind.BATTERY_LOW -> battery
            AlertKind.CHARGE_NEEDED -> chargeNeeded
            AlertKind.TELEMETRY_LOST -> telemetryLost
            AlertKind.CHARGER_AHEAD -> chargerAhead
            AlertKind.ARRIVED -> arrival
        }
}

/**
 * Single source of driving alerts for the phone notification, the voice and Android Auto, so they never contradict
 * or repeat each other. Not thread-safe: call [update] from one thread (the navigation updates).
 *
 * Rules:
 * - each condition alerts once, then re-arms only after it has cleared (hysteresis for battery levels);
 * - at most one alert per update, the most urgent; non-critical ones wait [MIN_GAP_MS] after the previous alert;
 * - figures go through [EvNotificationPolicy]: simulated data never alerts in production, stale data never alerts,
 *   model outputs are labelled estimated.
 */
class DrivingAlertEngine {
    private val fired = mutableSetOf<String>()
    private var lastAlertElapsedMs: Long? = null
    private var chargeNeededClearedAtMs: Long? = null
    private var batteryWasFresh = false
    private var tripDependsOnBattery = false

    /** Alerts already delivered on this trip, for Android Auto and tests. */
    var history: List<DrivingAlert> = emptyList()
        private set

    fun update(snapshot: DrivingSnapshot, prefs: AlertPreferences): DrivingAlert? {
        val candidates = candidates(snapshot, prefs)
        val chosen = candidates
            .filter { prefs.allows(it.kind) }
            .maxByOrNull { it.priority.ordinal }
            ?: return null
        val last = lastAlertElapsedMs
        val tooSoon = last != null && snapshot.elapsedMs - last in 0 until MIN_GAP_MS
        if (tooSoon && chosen.priority != AlertPriority.CRITICAL) return null
        fired += keyOf(chosen)
        lastAlertElapsedMs = snapshot.elapsedMs
        history = history + chosen
        return chosen
    }

    /** New trip: everything re-arms. */
    fun reset() {
        fired.clear()
        lastAlertElapsedMs = null
        chargeNeededClearedAtMs = null
        batteryWasFresh = false
        tripDependsOnBattery = false
        history = emptyList()
    }

    private fun candidates(s: DrivingSnapshot, prefs: AlertPreferences): List<DrivingAlert> {
        val out = mutableListOf<DrivingAlert>()
        val battery = s.battery
        // A reading dated in the future (system clock changed) is not trusted as fresh.
        val freshBattery = battery?.takeIf { !it.isStale(s.wallMs) && it.ageMs(s.wallMs) >= -CLOCK_SKEW_MS }
        val fresh = freshBattery != null

        freshBattery?.let { batteryAlert(it, prefs) }?.let(out::add)
        if (battery != null) rearmBattery(battery.socPercent)

        chargeNeeded(s, prefs)?.let(out::add)
        telemetryLost(s, fresh)?.let(out::add)

        s.nextChargingStop
            ?.takeIf { it.distanceKm in 0.0..CHARGER_AHEAD_KM }
            ?.let { DrivingAlert(AlertKind.CHARGER_AHEAD, stationName = it.name, distanceKm = it.distanceKm) }
            ?.takeIf { keyOf(it) !in fired }
            ?.let(out::add)

        if (s.remainingKm != null && s.remainingKm in 0.0..ARRIVED_KM) {
            val soc = freshBattery?.let { b -> label(b, prefs, false)?.let { b to it } }
            DrivingAlert(AlertKind.ARRIVED, label = soc?.second, socPercent = soc?.first?.socPercent)
                .takeIf { keyOf(it) !in fired }
                ?.let(out::add)
        }
        return out
    }

    private fun batteryAlert(battery: BatteryState, prefs: AlertPreferences): DrivingAlert? {
        val kind = when {
            battery.socPercent <= CRITICAL_SOC -> AlertKind.BATTERY_CRITICAL
            battery.socPercent <= LOW_SOC -> AlertKind.BATTERY_LOW
            else -> return null
        }
        if (kind.name in fired) return null
        // A critical level already covers the low one: never announce "low" after "critical".
        if (kind == AlertKind.BATTERY_LOW && AlertKind.BATTERY_CRITICAL.name in fired) return null
        val label = label(battery, prefs, false) ?: return null
        return DrivingAlert(kind, label, battery.socPercent)
    }

    private fun rearmBattery(soc: Double) {
        if (soc >= CRITICAL_SOC + HYSTERESIS) fired -= AlertKind.BATTERY_CRITICAL.name
        if (soc >= LOW_SOC + HYSTERESIS) fired -= AlertKind.BATTERY_LOW.name
    }

    private fun chargeNeeded(s: DrivingSnapshot, prefs: AlertPreferences): DrivingAlert? {
        val arrival = s.arrival
        val needed = arrival is ArrivalEstimate.Insufficient && !s.chargingStopsAhead
        val key = AlertKind.CHARGE_NEEDED.name
        if (!needed) {
            if (key in fired) {
                val cleared = chargeNeededClearedAtMs ?: s.elapsedMs.also { chargeNeededClearedAtMs = it }
                if (s.elapsedMs - cleared >= REARM_MS) {
                    fired -= key
                    chargeNeededClearedAtMs = null
                }
            }
            return null
        }
        chargeNeededClearedAtMs = null
        if (key in fired) return null
        val battery = s.battery ?: return null
        val label = label(battery, prefs, true) ?: return null
        return DrivingAlert(AlertKind.CHARGE_NEEDED, label, (arrival as ArrivalEstimate.Insufficient).socPercent)
    }

    private fun telemetryLost(s: DrivingSnapshot, fresh: Boolean): DrivingAlert? {
        val key = AlertKind.TELEMETRY_LOST.name
        if (fresh) {
            batteryWasFresh = true
            tripDependsOnBattery = s.chargingStopsAhead ||
                s.arrival is ArrivalEstimate.Low ||
                s.arrival is ArrivalEstimate.Insufficient
            fired -= key
            return null
        }
        val lost = s.telemetrySource && batteryWasFresh && (tripDependsOnBattery || s.chargingStopsAhead)
        return if (lost && key !in fired) DrivingAlert(AlertKind.TELEMETRY_LOST) else null
    }

    /** Label for a figure derived from [battery], or null when it must not be shown at all. */
    private fun label(battery: BatteryState, prefs: AlertPreferences, modelOutput: Boolean): EvValueLabel? {
        val event = if (modelOutput) {
            EvNotificationEvent.RangeEstimate(0, battery.origin, battery.timestampMs)
        } else {
            EvNotificationEvent.BatteryAlert(
                EvNotificationEvent.BatteryAlert.Level.LOW,
                battery.socPercent.toInt(),
                battery.origin,
                battery.timestampMs,
            )
        }
        // Freshness is checked by the caller with the source's own limit (a manual entry lasts longer than an OBD2
        // reading), so the policy is asked at the reading's own time and only judges origin and model output.
        val decision = EvNotificationPolicy.decide(event, battery.timestampMs, prefs.allowSimulated)
        return (decision as? EvNotificationDecision.Show)?.label
    }

    private fun keyOf(alert: DrivingAlert): String = when (alert.kind) {
        AlertKind.CHARGER_AHEAD -> "${alert.kind.name}:${alert.stationName}"
        else -> alert.kind.name
    }

    companion object {
        const val LOW_SOC = 15.0
        const val CRITICAL_SOC = 7.0

        /** Points of SoC to regain (charging) before a battery alert can fire again. */
        const val HYSTERESIS = 3.0

        /** Minimum time between two non-critical alerts. */
        const val MIN_GAP_MS = 60_000L

        /** A cleared "charge needed" must stay cleared this long before it can alert again. */
        const val REARM_MS = 5 * 60_000L
        const val CHARGER_AHEAD_KM = 2.0
        const val ARRIVED_KM = 0.05

        /** Tolerance for a reading timestamp slightly ahead of the phone clock. */
        const val CLOCK_SKEW_MS = 60_000L
    }
}

/**
 * Last delivered alert, readable from any screen (phone or Android Auto, which cannot see the app module), so every
 * surface shows the same alert instead of evaluating its own rules.
 */
object DrivingAlertBoard {
    /** An alert older than this is no longer shown as current. */
    const val DEFAULT_MAX_AGE_MS = 60_000L

    @Volatile
    private var last: Pair<DrivingAlert, Long>? = null

    @JvmStatic
    fun publish(alert: DrivingAlert, elapsedMs: Long) {
        last = alert to elapsedMs
    }

    /** The alert delivered less than [maxAgeMs] ago (monotonic clock), or null. */
    @JvmStatic
    @JvmOverloads
    fun current(elapsedMs: Long, maxAgeMs: Long = DEFAULT_MAX_AGE_MS): DrivingAlert? {
        val (alert, at) = last ?: return null
        return alert.takeIf { elapsedMs - at in 0..maxAgeMs }
    }

    @JvmStatic
    fun clear() {
        last = null
    }
}

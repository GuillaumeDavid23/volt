package fr.hexoria.volt.ev.alerts

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.notification.EvNotificationDecision
import fr.hexoria.volt.ev.notification.EvNotificationEvent
import fr.hexoria.volt.ev.notification.EvNotificationPolicy
import fr.hexoria.volt.ev.notification.EvValueLabel

/** How much an alert may interrupt the driver. Each level has its own Android channel and notification slot. */
enum class AlertPriority {
    /** Silent notification, never spoken. */
    INFO,

    /** Notification without sound or heads-up; spoken only if the driver enabled voice alerts. */
    WARNING,

    /** Heads-up notification; spoken if voice alerts are on. */
    CRITICAL,
}

enum class AlertKind(val priority: AlertPriority) {
    BATTERY_CRITICAL(AlertPriority.CRITICAL),

    /** Estimate: the battery runs out before the end of the leg (next charging stop or destination). */
    CHARGE_NEEDED(AlertPriority.CRITICAL),
    BATTERY_LOW(AlertPriority.WARNING),

    /** Estimate: the battery ends the leg below the driver's reserve. */
    CHARGE_RECOMMENDED(AlertPriority.WARNING),

    /** Battery reading lost (or no longer usable) while the trip depends on it. */
    TELEMETRY_LOST(AlertPriority.WARNING),

    /** Estimate above the reserve, but its uncertainty reaches below it. */
    CHARGE_ADVISED(AlertPriority.INFO),

    /** A charging stop added by Volt is close along the route. */
    CHARGER_AHEAD(AlertPriority.INFO),

    /** Route finished, reported by the router. */
    ARRIVED(AlertPriority.INFO),
    ;

    companion object {
        /** Kinds driven by [ChargeOutlook], from the least to the most urgent. */
        val OUTLOOK: List<AlertKind> = listOf(CHARGE_ADVISED, CHARGE_RECOMMENDED, CHARGE_NEEDED)

        fun of(level: OutlookLevel): AlertKind? = when (level) {
            OutlookLevel.OK -> null
            OutlookLevel.ADVISED -> CHARGE_ADVISED
            OutlookLevel.RECOMMENDED -> CHARGE_RECOMMENDED
            OutlookLevel.NEEDED -> CHARGE_NEEDED
        }
    }
}

/**
 * One alert to deliver. Every figure carries [label]: how it must be presented (measured, estimated, simulated).
 * [label] is null when the alert shows no battery figure.
 *
 * @param stationName for charge alerts, the charging stop that ends the leg (null: the destination).
 * @param distanceKm distance along the route to [stationName].
 * @param stopId unique id of the charging stop, never its name (two stations may share one).
 */
data class DrivingAlert(
    val kind: AlertKind,
    val label: EvValueLabel? = null,
    val socPercent: Double? = null,
    val stationName: String? = null,
    val distanceKm: Double? = null,
    val stopId: String? = null,
) {
    val priority: AlertPriority get() = kind.priority
}

/**
 * Battery data of one decision, read **once** from the vehicle source: mirrors `VehicleTelemetry` (PR #9). The
 * engine computes every estimate from this [battery] only, so provenance, freshness, SoC and arrival estimate can
 * never come from two different reads.
 *
 * @param atMs wall-clock time of the read.
 * @param battery last reading, possibly stale; null if none.
 * @param usable the source allowed this reading for calculations and it is fresh. The engine checks freshness
 * again, and never uses or re-arms from a reading that is not usable.
 * @param sourceConfigured a battery source (adapter, manual entry, simulator) is configured.
 * @param readingMarginPercent uncertainty of the reading itself, in points: 0 for a measure,
 * [ChargeOutlook.MANUAL_READING_MARGIN_PERCENT] for a level typed by the driver.
 */
data class TelemetryInput(
    val atMs: Long,
    val battery: BatteryState?,
    val usable: Boolean,
    val sourceConfigured: Boolean,
    val readingMarginPercent: Double = 0.0,
)

/**
 * Charging stop added by Volt that is still ahead.
 *
 * @param id unique id (route point index and position), stable while the route does not change.
 * @param kmAlongRoute distance left to drive to it along the route.
 */
data class ChargingStopAhead(val id: String, val name: String, val kmAlongRoute: Double)

/**
 * Route state of one decision.
 *
 * @param nextStop next charging stop ahead with its distance along the route, null if none or unknown.
 * @param stopsAhead charging stops added by Volt remain ahead (even if [nextStop] could not be placed).
 */
data class TripInput(
    val remainingKm: Double?,
    val remainingS: Double?,
    val nextStop: ChargingStopAhead?,
    val stopsAhead: Boolean,
)

/**
 * What the alert rules see at one instant.
 *
 * @param elapsedMs monotonic clock (not affected by a change of the system time), for repetition delays.
 * @param model consumption model read once with [telemetry], null if none.
 */
data class DrivingSnapshot(
    val elapsedMs: Long,
    val telemetry: TelemetryInput,
    val trip: TripInput,
    val model: SocModel?,
)

/** Driver choices. Everything is off by default until validated on the road. */
data class AlertPreferences(
    val enabled: Boolean = false,
    val battery: Boolean = true,
    val charge: Boolean = true,
    val telemetryLost: Boolean = true,
    val chargerAhead: Boolean = true,
    val arrival: Boolean = true,
    val voice: Boolean = false,
    /** SoC the driver wants to keep at the destination. */
    val reservePercent: Double = PlannerPreferences().arrivalMinSocPercent,
    /** Debug builds only: lets simulator data trigger alerts, always labelled as simulated. */
    val allowSimulated: Boolean = false,
) {
    fun allows(kind: AlertKind): Boolean = enabled &&
        when (kind) {
            AlertKind.BATTERY_CRITICAL, AlertKind.BATTERY_LOW -> battery
            AlertKind.CHARGE_NEEDED, AlertKind.CHARGE_RECOMMENDED, AlertKind.CHARGE_ADVISED -> charge
            AlertKind.TELEMETRY_LOST -> telemetryLost
            AlertKind.CHARGER_AHEAD -> chargerAhead
            AlertKind.ARRIVED -> arrival
        }
}

/**
 * Result of one evaluation.
 *
 * @param alert the alert to deliver now, if any.
 * @param resolved kinds whose condition is known to be over: their notification must be removed. A kind whose
 * state is unknown (no usable reading) is never listed, so an alert is not withdrawn on missing data.
 */
data class AlertUpdate(val alert: DrivingAlert?, val resolved: Set<AlertKind>)

/**
 * Single source of driving alerts for the phone notification, the voice and Android Auto, so they never contradict
 * or repeat each other. Not thread-safe: call it from one thread (the main thread).
 *
 * Rules:
 * - each condition alerts once, then re-arms only after it has cleared, as seen on a usable reading (hysteresis for
 *   battery levels, [REARM_MS] for estimates);
 * - charging is anticipated per leg (next planned stop, else destination) with progressive levels, see
 *   [ChargeOutlook]; a planned stop never hides a battery too low to reach it;
 * - at most one alert per update, the most urgent; non-critical ones wait [MIN_GAP_MS] after the previous alert;
 * - figures go through [EvNotificationPolicy]: simulated data never alerts in production, stale or unusable data
 *   never alerts, model outputs are labelled estimated.
 */
class DrivingAlertEngine {
    private val fired = mutableSetOf<String>()
    private var lastAlertElapsedMs: Long? = null
    private var outlookFired = OutlookLevel.OK
    private var outlookTarget: String? = null
    private var outlookImprovedAtMs: Long? = null
    private var lastOrigin: DataOrigin? = null
    private var batteryWasUsable = false
    private var tripDependsOnBattery = false

    /** Alerts already delivered on this trip, for tests and diagnostics. */
    var history: List<DrivingAlert> = emptyList()
        private set

    fun update(snapshot: DrivingSnapshot, prefs: AlertPreferences): AlertUpdate {
        val candidates = mutableListOf<DrivingAlert>()
        val resolved = mutableSetOf<AlertKind>()
        val battery = usableBattery(snapshot.telemetry)
        if (battery != null) onUsableReading(battery)

        battery?.let { batteryAlert(it, prefs, resolved) }?.let(candidates::add)
        val leg = battery?.let { legOutlook(it, snapshot, prefs) }
        if (battery != null && leg != null) {
            outlookAlert(leg, battery, snapshot.elapsedMs, prefs, resolved)?.let(candidates::add)
        }
        telemetryLost(snapshot, battery != null, leg?.outlook, resolved)?.let(candidates::add)
        chargerAhead(snapshot.trip, resolved)?.let(candidates::add)

        val chosen = candidates
            .filter { prefs.allows(it.kind) }
            .maxByOrNull { it.priority.ordinal }
            ?: return AlertUpdate(null, resolved)
        val last = lastAlertElapsedMs
        val tooSoon = last != null && snapshot.elapsedMs - last in 0 until MIN_GAP_MS
        if (tooSoon && chosen.priority != AlertPriority.CRITICAL) return AlertUpdate(null, resolved)
        deliver(chosen, snapshot.elapsedMs)
        return AlertUpdate(chosen, resolved - chosen.kind)
    }

    /**
     * The router reported the end of the route. Alerts once per trip, with the battery only when a usable reading
     * shows it.
     */
    fun arrived(snapshot: DrivingSnapshot, prefs: AlertPreferences): DrivingAlert? {
        if (!prefs.allows(AlertKind.ARRIVED) || AlertKind.ARRIVED.name in fired) return null
        val battery = usableBattery(snapshot.telemetry)
        val label = battery?.let { label(it, prefs, false) }
        val alert = DrivingAlert(AlertKind.ARRIVED, label, battery?.socPercent?.takeIf { label != null })
        deliver(alert, snapshot.elapsedMs)
        return alert
    }

    /** New trip: everything re-arms. */
    fun reset() {
        fired.clear()
        lastAlertElapsedMs = null
        outlookFired = OutlookLevel.OK
        outlookTarget = null
        outlookImprovedAtMs = null
        lastOrigin = null
        batteryWasUsable = false
        tripDependsOnBattery = false
        history = emptyList()
    }

    private fun deliver(alert: DrivingAlert, elapsedMs: Long) {
        fired += keyOf(alert)
        lastAlertElapsedMs = elapsedMs
        history = history + alert
        if (alert.kind in AlertKind.OUTLOOK) {
            outlookFired = levelOf(alert.kind)
            outlookImprovedAtMs = null
        }
    }

    /**
     * The reading, only if it may feed calculations: allowed by the source, fresh and not dated in the future.
     * Checked here too so that a wrong `usable` flag can never make the engine alert or re-arm on bad data.
     */
    private fun usableBattery(t: TelemetryInput): BatteryState? {
        val battery = t.battery ?: return null
        val fresh = !battery.isStale(t.atMs) && battery.ageMs(t.atMs) >= -CLOCK_SKEW_MS
        return battery.takeIf { t.usable && fresh && it.socPercent.isFinite() }
    }

    /** A change of source (adapter to manual entry, for example) restarts the estimate alerts on the new basis. */
    private fun onUsableReading(battery: BatteryState) {
        val previous = lastOrigin
        if (previous != null && previous != battery.origin) {
            outlookFired = OutlookLevel.OK
            outlookImprovedAtMs = null
        }
        lastOrigin = battery.origin
    }

    private fun batteryAlert(
        battery: BatteryState,
        prefs: AlertPreferences,
        resolved: MutableSet<AlertKind>,
    ): DrivingAlert? {
        val soc = battery.socPercent
        if (soc >= CRITICAL_SOC + HYSTERESIS) {
            fired -= AlertKind.BATTERY_CRITICAL.name
            resolved += AlertKind.BATTERY_CRITICAL
        }
        if (soc >= LOW_SOC + HYSTERESIS) {
            fired -= AlertKind.BATTERY_LOW.name
            resolved += AlertKind.BATTERY_LOW
        }
        val kind = when {
            soc <= CRITICAL_SOC -> AlertKind.BATTERY_CRITICAL
            soc <= LOW_SOC -> AlertKind.BATTERY_LOW
            else -> return null
        }
        if (kind.name in fired) return null
        // A critical level already covers the low one: never announce "low" after "critical".
        if (kind == AlertKind.BATTERY_LOW && AlertKind.BATTERY_CRITICAL.name in fired) return null
        val label = label(battery, prefs, false) ?: return null
        return DrivingAlert(kind, label, soc)
    }

    private class Leg(val outlook: LegOutlook, val target: String, val stop: ChargingStopAhead?)

    /** Outlook of the current leg: up to the next planned charging stop, else to the destination. */
    private fun legOutlook(battery: BatteryState, s: DrivingSnapshot, prefs: AlertPreferences): Leg? {
        val model = s.model ?: return null
        val remainingKm = s.trip.remainingKm ?: return null
        val remainingS = s.trip.remainingS ?: return null
        val stop = s.trip.nextStop
        // A stop is ahead but could not be placed on the route: the leg is unknown, so no estimate alert.
        if (s.trip.stopsAhead && stop == null) return null
        val readingMargin = s.telemetry.readingMarginPercent
        val outlook = if (stop != null) {
            val share = if (remainingKm > 0) (stop.kmAlongRoute / remainingKm).coerceIn(0.0, 1.0) else 0.0
            model.socUsedPercent(stop.kmAlongRoute, remainingS * share)?.let {
                ChargeOutlook.evaluate(battery.socPercent, it, STATION_RESERVE_PERCENT, readingMargin)
            }
        } else {
            model.socUsedPercent(remainingKm, remainingS)?.let {
                ChargeOutlook.evaluate(battery.socPercent, it, prefs.reservePercent, readingMargin)
            }
        }
        val target = if (stop != null) "stop:${stop.id}" else "destination"
        return outlook?.let { Leg(it, target, stop) }
    }

    private fun outlookAlert(
        leg: Leg,
        battery: BatteryState,
        elapsedMs: Long,
        prefs: AlertPreferences,
        resolved: MutableSet<AlertKind>,
    ): DrivingAlert? {
        if (leg.target != outlookTarget) {
            // New leg (stop reached or route changed): its outlook is a new situation.
            outlookTarget = leg.target
            outlookFired = OutlookLevel.OK
            outlookImprovedAtMs = null
        }
        val level = leg.outlook.level
        resolved += AlertKind.OUTLOOK.filter { levelOf(it) > level }
        if (level > outlookFired) {
            val kind = AlertKind.of(level) ?: return null
            val label = label(battery, prefs, true) ?: return null
            return DrivingAlert(
                kind,
                label,
                leg.outlook.socAtEnd,
                stationName = leg.stop?.name,
                distanceKm = leg.stop?.kmAlongRoute,
                stopId = leg.stop?.id,
            )
        }
        if (level < outlookFired) {
            // Re-arms only after the improvement held for a while, seen on usable readings only.
            val since = outlookImprovedAtMs ?: elapsedMs.also { outlookImprovedAtMs = it }
            if (elapsedMs - since >= REARM_MS) {
                outlookFired = level
                outlookImprovedAtMs = null
            }
        } else {
            outlookImprovedAtMs = null
        }
        return null
    }

    private fun telemetryLost(
        s: DrivingSnapshot,
        usable: Boolean,
        outlook: LegOutlook?,
        resolved: MutableSet<AlertKind>,
    ): DrivingAlert? {
        val key = AlertKind.TELEMETRY_LOST.name
        if (usable) {
            batteryWasUsable = true
            tripDependsOnBattery = s.trip.stopsAhead || (outlook != null && outlook.level != OutlookLevel.OK)
            fired -= key
            resolved += AlertKind.TELEMETRY_LOST
            return null
        }
        val lost = s.telemetry.sourceConfigured && batteryWasUsable && (tripDependsOnBattery || s.trip.stopsAhead)
        return if (lost && key !in fired) DrivingAlert(AlertKind.TELEMETRY_LOST) else null
    }

    private fun chargerAhead(trip: TripInput, resolved: MutableSet<AlertKind>): DrivingAlert? {
        val stop = trip.nextStop?.takeIf { it.kmAlongRoute in 0.0..CHARGER_AHEAD_KM }
        if (stop == null) {
            resolved += AlertKind.CHARGER_AHEAD
            return null
        }
        return DrivingAlert(
            AlertKind.CHARGER_AHEAD,
            stationName = stop.name,
            distanceKm = stop.kmAlongRoute,
            stopId = stop.id,
        ).takeIf { keyOf(it) !in fired }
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
        // Freshness was checked by usableBattery with the source's own limit (a manual entry lasts longer than an
        // OBD2 reading), so the policy is asked at the reading's own time and only judges origin and model output.
        val decision = EvNotificationPolicy.decide(event, battery.timestampMs, prefs.allowSimulated)
        return (decision as? EvNotificationDecision.Show)?.label
    }

    private fun keyOf(alert: DrivingAlert): String = when (alert.kind) {
        AlertKind.CHARGER_AHEAD -> "${alert.kind.name}:${alert.stopId}"
        else -> alert.kind.name
    }

    private fun levelOf(kind: AlertKind): OutlookLevel = when (kind) {
        AlertKind.CHARGE_ADVISED -> OutlookLevel.ADVISED
        AlertKind.CHARGE_RECOMMENDED -> OutlookLevel.RECOMMENDED
        AlertKind.CHARGE_NEEDED -> OutlookLevel.NEEDED
        else -> OutlookLevel.OK
    }

    companion object {
        const val LOW_SOC = 15.0
        const val CRITICAL_SOC = 7.0

        /** Points of SoC to regain (charging) before a battery alert can fire again. */
        const val HYSTERESIS = 3.0

        /** Reserve at a charging stop, as the planner uses it. */
        val STATION_RESERVE_PERCENT = PlannerPreferences().stationMinSocPercent

        /** Minimum time between two non-critical alerts. */
        const val MIN_GAP_MS = 60_000L

        /** An improved estimate must hold this long before the same level can alert again. */
        const val REARM_MS = 5 * 60_000L
        const val CHARGER_AHEAD_KM = 2.0

        /** Tolerance for a reading timestamp slightly ahead of the phone clock. */
        const val CLOCK_SKEW_MS = 60_000L
    }
}

/**
 * Alerts delivered and still relevant, readable from any screen (phone or Android Auto, which cannot see the app
 * module), so every surface shows the same alert instead of evaluating its own rules. One entry per priority: an
 * information never hides a critical alert that is still relevant.
 */
object DrivingAlertBoard {
    /** An alert older than this is no longer shown as current. */
    const val DEFAULT_MAX_AGE_MS = 60_000L

    private val entries = HashMap<AlertPriority, Pair<DrivingAlert, Long>>()

    @JvmStatic
    @Synchronized
    fun publish(alert: DrivingAlert, elapsedMs: Long) {
        entries[alert.priority] = alert to elapsedMs
    }

    /** Removes the alerts whose condition is over. */
    @JvmStatic
    @Synchronized
    fun resolve(kinds: Collection<AlertKind>) {
        entries.values.removeAll { it.first.kind in kinds }
    }

    /** The most urgent alert delivered less than [maxAgeMs] ago (monotonic clock), or null. */
    @JvmStatic
    @JvmOverloads
    @Synchronized
    fun current(elapsedMs: Long, maxAgeMs: Long = DEFAULT_MAX_AGE_MS): DrivingAlert? = entries.values
        .filter { (_, at) -> elapsedMs - at in 0..maxAgeMs }
        .maxByOrNull { it.first.priority.ordinal }
        ?.first

    @JvmStatic
    @Synchronized
    fun clear() {
        entries.clear()
    }
}

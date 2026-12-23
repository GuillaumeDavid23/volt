package fr.hexoria.volt.ev.telemetry

import fr.hexoria.volt.ev.BatteryCapacity
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.energy.CalibrationState
import fr.hexoria.volt.ev.energy.EnergyPrediction
import fr.hexoria.volt.ev.energy.SegmentConditions
import fr.hexoria.volt.ev.energy.ShownArrival
import fr.hexoria.volt.ev.energy.WeatherSource
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.obd.CurrentSign
import fr.hexoria.volt.ev.obd.LinkEvent
import fr.hexoria.volt.ev.obd.ObdReading
import fr.hexoria.volt.ev.obd.PolarityEnergy
import fr.hexoria.volt.ev.obd.PowerSample
import fr.hexoria.volt.ev.range.LearnedConsumption
import fr.hexoria.volt.ev.traffic.TrafficExposure
import fr.hexoria.volt.ev.trip.PlanArrivals

/** The car at departure, as a trip record names it: a pseudonym, never the garage name. */
data class TripVehicle(
    val pseudonym: String,
    val profileId: String?,
    /** Null without a traction battery, as every battery figure below. */
    val usableKwh: Double?,
    val sohPercent: Double?,
    val engineVersion: String,
    /** [fr.hexoria.volt.ev.BatteryCapacity] the trip's figures use; null when the producer does not give it. */
    val capacity: BatteryCapacity? = null,
    /** Cabin heating the energy model uses ([fr.hexoria.volt.ev.energy.HeaterKind] name), null without the model. */
    val heater: String? = null,
    /** The garage vehicle: only its random id, powertrain and fuel are written, never its name. */
    val garage: GarageVehicle? = null,
    /** Tank of a car that burns fuel; null for the others. */
    val tank: TripTank? = null,
)

/**
 * Fuel left with its origin, and what the model gives for the route ahead, both read when needed. Unknown figures stay
 * null, never 0.
 */
class TripTank(val level: () -> Sourced<Double>?, val predictedLiters: () -> Double?)

/** A battery level with its origin: an estimated level is never written under a measured name. */
data class TripSoc(val percent: Double, val origin: DataOrigin)

/**
 * What the driver was reading when a prediction was recorded, noted when it was drawn, never worked out again here.
 *
 * @param ageMs since it was drawn.
 * @param chargeNeed what the en-route watch made of it ([fr.hexoria.volt.ev.charge.ChargeNeed] name), null without.
 */
data class ScreenArrival(
    val shown: ShownArrival,
    val ageMs: Long,
    val effectiveKwh: Double?,
    val batteryTempC: Double?,
    val chargeNeed: String?,
)

/**
 * One arrival prediction. [centralPercent] is what the screens show, [prudentPercent] what the warnings use. With
 * VoltNav charging stops ahead the screens show no arrival level ([centralPercent] null); the plan's own final arrival
 * is then given as [planCentralPercent] (central, assuming every stop charges as planned) and [prudentPercent].
 */
data class TripPrediction(
    val centralPercent: Double?,
    val prudentPercent: Double?,
    val remainingM: Double?,
    val soc: TripSoc? = null,
    val chargeStops: Int = 0,
    /** In-trip correction (observed ÷ predicted), and whether it rests on the derived OBD2 energy. */
    val ratio: Double? = null,
    val fromMeter: Boolean? = null,
    val observedKwh: Double? = null,
    val predictedKwh: Double? = null,
    val planCentralPercent: Double? = null,
    /** The model alone for the road ahead, and one point in kWh: what a replay of the trip needs. */
    val remainingKwh: Double? = null,
    val kwhPerPoint: Double? = null,
    /** Traffic reported ahead when the prediction was made; it changes no figure. Null: not known. */
    val traffic: TrafficExposure? = null,
    val screen: ScreenArrival? = null,
) {
    val hasArrival: Boolean get() = centralPercent != null || prudentPercent != null || planCentralPercent != null
}

/**
 * The trip records of the test telemetry (docs/volt/TEST_TELEMETRY.md §3): `trip_start`, the `initial` prediction the
 * error is measured against, `periodic` and `recalc` predictions, `route_recalc` and `trip_end`. Pure: the app feeds
 * it from navigation events and a periodic tick; [emit] is [VoltTelemetry.emit] in the app.
 *
 * - `trip_start` waits for a battery level ([START_WAIT_MS] at most), so `soc_start_pct` is the departure level.
 * - The `initial` prediction is the first one after `trip_start`; later ones are `periodic` or `recalc`.
 * - `trip_end` carries the last level seen; `reason` is `arrived` within [ARRIVED_M] of the destination. A car left
 *   parked there with navigation still on (switched off before the end) ends the trip after [PARKED_MS]
 *   without the remaining distance moving, `ended_by` = `parked` (otherwise `navigation`). Parked a little farther
 *   away (within [PARKED_AWAY_M]) it ends after
 *   [PARKED_AWAY_MS], long enough not to cut a traffic jam; a stop farther from the destination (a charge, a break)
 *   never ends the trip.
 * - `trip_start` waits up to [MEASURED_WAIT_MS] for a measured level when only an estimate is there (the OBD2 link
 *   reopens a few seconds after navigation starts), and `trip_end` keeps the last measured level when the car has
 *   not moved since it was read (the car falls asleep while parked, then only the estimate is left).
 * - A navigation shorter than [MIN_ROUTE_M] (restarted at the destination) is no trip: nothing is sent.
 * - A trip left open by the app's death (a crash) is named in the next `trip_start` as `resumed_from`.
 * - An [DataOrigin.ESTIMATED] level (carried forward by the model itself) is written `est_soc_…_pct`: it would
 *   otherwise make the model look right by construction. Simulated levels keep their name and `soc_source`.
 */
class EnergyTripTelemetry(
    private val emit: (String, Map<String, Any?>) -> Unit,
    private val newTripId: () -> String,
    /** The open trip, kept by the app across a process death (null once it ended). */
    private val openTrip: (String?) -> Unit = {},
) {
    @Volatile
    var tripId: String? = null
        private set

    private var vehicle: TripVehicle? = null
    private var startedMs = 0L
    private var startSent = false
    private var initialSent = false
    private var lastSoc: TripSoc? = null
    private var routeM: Double? = null
    private var lastRemainingM: Double? = null
    private var lastDriven: TripPrediction? = null
    private var planChanged = false
    private var lastMoveMs = 0L
    private var lastMeasured: TripSoc? = null
    private var lastMeasuredMs = 0L
    private var resumedFrom: String? = null
    private var fuelStart: Sourced<Double>? = null
    private var fuelLowest = Double.MAX_VALUE
    private var refuelled = false
    private var context: Map<String, Any?> = emptyMap()

    /**
     * Navigation started: a new trip id; nothing is emitted before a level or [START_WAIT_MS]. [context]: how the trip
     * is driven (map version, car screen, OBD2 adapter), added to `trip_start`.
     */
    @Synchronized
    fun navigationStarted(
        nowMs: Long,
        vehicle: TripVehicle,
        resumedFrom: String? = null,
        context: Map<String, Any?> = emptyMap(),
    ) {
        tripId = newTripId()
        this.resumedFrom = resumedFrom
        this.context = context
        this.vehicle = vehicle
        startedMs = nowMs
        startSent = false
        initialSent = false
        lastSoc = null
        routeM = null
        lastRemainingM = null
        lastDriven = null
        planChanged = false
        lastMoveMs = nowMs
        lastMeasured = null
        lastMeasuredMs = 0L
        fuelStart = null
        fuelLowest = Double.MAX_VALUE
        refuelled = false
        openTrip(tripId)
    }

    /**
     * A periodic look at the trip. Returns true when this tick sent the `initial` prediction (the app then adds the
     * contributions of the whole route).
     */
    @Synchronized
    fun tick(nowMs: Long, soc: TripSoc?, prediction: TripPrediction?): Boolean {
        val trip = tripId ?: return false
        soc?.let { note(nowMs, it) }
        vehicle?.tank?.level?.invoke()?.let(::noteFuel)
        prediction?.remainingM?.let { remaining(nowMs, it) }
        if (!startSent && (routeM ?: Double.MAX_VALUE) < MIN_ROUTE_M) {
            drop()
            return false
        }
        if (parked(nowMs)) {
            end(trip, nowMs, null, null, ENDED_PARKED)
            return false
        }
        if (!startSent) {
            if (waitForLevel(nowMs, soc)) return false
            sendStart(trip, soc)
        }
        prediction?.takeIf { it.predictedKwh != null }?.let { lastDriven = it }
        if (prediction?.hasArrival != true) return false
        val reason = if (initialSent) REASON_PERIODIC else REASON_INITIAL
        emit(TelemetryTypes.ENERGY_PREDICTION, predictionFields(trip, reason, prediction))
        val first = !initialSent
        initialSent = true
        return first
    }

    private fun remaining(nowMs: Long, m: Double) {
        if (routeM == null) routeM = m
        val before = lastRemainingM
        if (before == null || kotlin.math.abs(m - before) > STILL_M) lastMoveMs = nowMs
        lastRemainingM = m
    }

    private fun note(nowMs: Long, soc: TripSoc) {
        lastSoc = soc
        if (soc.origin == DataOrigin.MEASURED) {
            lastMeasured = soc
            lastMeasuredMs = nowMs
        }
    }

    private fun noteFuel(level: Sourced<Double>) {
        if (level.value > fuelLowest + REFUEL_L) refuelled = true
        fuelLowest = minOf(fuelLowest, level.value)
    }

    private fun waitForLevel(nowMs: Long, soc: TripSoc?): Boolean {
        val waited = nowMs - startedMs
        return when {
            // A car without a traction battery never has one.
            vehicle?.garage?.powertrain?.hasBattery == false -> false

            soc == null -> waited < START_WAIT_MS

            soc.origin == DataOrigin.ESTIMATED -> waited < MEASURED_WAIT_MS

            else -> false
        }
    }

    private fun drop() {
        tripId = null
        openTrip(null)
    }

    private fun parked(nowMs: Long): Boolean {
        val still = nowMs - lastMoveMs
        val remaining = lastRemainingM ?: return false
        return when {
            remaining <= ARRIVED_M -> still >= PARKED_MS

            remaining <= PARKED_AWAY_M -> still >= PARKED_AWAY_MS

            // Farther away a long stop is a charge or a break: the trip goes on.
            else -> false
        }
    }

    /** The level at the end: [soc], else the last measured one if the car has not moved since, else the last seen. */
    private fun endLevel(soc: TripSoc?): TripSoc? {
        if (soc != null && soc.origin != DataOrigin.ESTIMATED) return soc
        // Only a read level: a typed or simulated one is not more true than the estimate carried from it.
        val measured = lastMeasured?.takeIf { lastMeasuredMs >= lastMoveMs }
        return measured ?: soc ?: lastSoc
    }

    /** The route was built again while navigating ([fromChargePlan]: VoltNav's charging stops changed). */
    @Synchronized
    fun recalculated(reason: String, fromChargePlan: Boolean, prediction: TripPrediction?) {
        val trip = tripId ?: return
        prediction?.remainingM?.let { lastRemainingM = it }
        if (fromChargePlan) planChanged = true
        emit(
            TelemetryTypes.ROUTE_RECALC,
            mapOf(
                "trip" to trip,
                "reason" to reason,
                "from_charge_plan" to fromChargePlan,
                "remaining_m" to prediction?.remainingM,
            ),
        )
        // Before the initial one the next tick sends it; a recalculated figure never replaces the reference.
        if (prediction?.hasArrival == true && initialSent) {
            emit(TelemetryTypes.ENERGY_PREDICTION, predictionFields(trip, REASON_RECALC, prediction))
        }
    }

    /** Navigation stopped: `trip_end` with [soc] (or the last level seen) and the distance driven. */
    @Synchronized
    fun navigationStopped(nowMs: Long, soc: TripSoc?, drivenM: Double?) {
        val trip = tripId ?: return
        end(trip, nowMs, soc, drivenM, ENDED_NAVIGATION)
    }

    private fun end(trip: String, nowMs: Long, soc: TripSoc?, drivenM: Double?, endedBy: String) {
        val end = endLevel(soc)
        if (!startSent) sendStart(trip, end)
        val fields = LinkedHashMap<String, Any?>()
        fields["trip"] = trip
        putSoc(fields, "soc_end", end)
        fields["distance_m"] = drivenM
        fields["duration_ms"] = nowMs - startedMs
        fields["remaining_m"] = lastRemainingM
        val arrived = (lastRemainingM ?: Double.MAX_VALUE) <= ARRIVED_M
        fields["reason"] = if (arrived) "arrived" else "cancelled"
        // The initial whole-trip prediction is only comparable with a trip driven to its end on the same plan; any
        // other trip is compared on the driven portion only (in-trip window: observed vs predicted for it).
        fields["ended_by"] = endedBy
        fields["prediction_comparable"] = arrived && !planChanged
        fields["driven_observed_kwh"] = lastDriven?.observedKwh
        fields["driven_predicted_kwh"] = lastDriven?.predictedKwh
        val left = vehicle?.tank?.level?.invoke()?.also(::noteFuel)
        fields["fuel_end_l"] = left?.value
        fields["fuel_source"] = left?.provenance
        fields["fuel_used_l"] = used(fuelStart, left)
        emit(TelemetryTypes.TRIP_END, fields)
        tripId = null
        openTrip(null)
    }

    /** Real litres of the trip: only between two levels somebody read, never from the model's own estimate. */
    private fun used(start: Sourced<Double>?, end: Sourced<Double>?): Double? {
        if (start == null || end == null) return null
        if (refuelled || start.asOfMs == end.asOfMs) return null
        val read = setOf(Provenance.MEASURED, Provenance.MANUAL)
        if (start.provenance !in read || end.provenance !in read) return null
        return (start.value - end.value).takeIf { it >= 0 }
    }

    private fun sendStart(trip: String, soc: TripSoc?) {
        val v = vehicle
        val fields = LinkedHashMap<String, Any?>(context)
        fields["trip"] = trip
        fields["engine_version"] = v?.engineVersion
        fields["vehicle"] = v?.pseudonym
        fields["vehicle_profile"] = v?.profileId
        fields["vehicle_id"] = v?.garage?.id
        fields["powertrain"] = v?.garage?.powertrain?.name
        fields["fuel"] = v?.garage?.fuel?.fuel?.name
        fields["usable_kwh"] = v?.usableKwh
        fields["soh_pct"] = v?.sohPercent
        fields["effective_kwh"] = v?.capacity?.effectiveKwh
        fields["capacity_source"] = v?.capacity?.provenance
        fields["applied_soh_pct"] = v?.capacity?.appliedSohPercent
        fields["heater"] = v?.heater
        putSoc(fields, "soc_start", soc)
        fuelStart = v?.tank?.level?.invoke()
        fields["fuel_start_l"] = fuelStart?.value
        fields["fuel_source"] = fuelStart?.provenance
        fields["fuel_pred_l"] = v?.tank?.predictedLiters?.invoke()
        fields["distance_m"] = routeM
        fields["resumed_from"] = resumedFrom
        emit(TelemetryTypes.TRIP_START, fields)
        startSent = true
    }

    private fun predictionFields(trip: String, reason: String, p: TripPrediction): Map<String, Any?> = linkedMapOf(
        "trip" to trip,
        "engine_version" to vehicle?.engineVersion,
        "reason" to reason,
        "soc_arrival_pct" to p.centralPercent,
        "soc_arrival_prudent_pct" to p.prudentPercent,
        "remaining_m" to p.remainingM,
        "soc_pct" to p.soc?.percent,
        "soc_source" to p.soc?.origin,
        "charge_stops" to p.chargeStops,
        "in_trip_ratio" to p.ratio,
        "ratio_from_derived_energy" to p.fromMeter,
        "observed_kwh" to p.observedKwh,
        "predicted_kwh" to p.predictedKwh,
        "plan_arrival_pct" to p.planCentralPercent,
        "remaining_kwh" to p.remainingKwh,
        "kwh_per_point" to p.kwhPerPoint,
        "traffic_events" to p.traffic?.events,
        "traffic_km" to p.traffic?.km,
        "traffic_no_length" to p.traffic?.withoutLength,
    ) + screenFields(p.screen)

    private fun screenFields(s: ScreenArrival?): Map<String, Any?> = if (s == null) {
        emptyMap()
    } else {
        mapOf(
            "shown_arrival_pct" to s.shown.centralPercent,
            "shown_prudent_pct" to s.shown.prudentPercent,
            "shown_raw_pct" to s.shown.rawCentralPercent,
            "shown_raw_prudent_pct" to s.shown.rawPrudentPercent,
            "shown_soc_pct" to s.shown.socPercent,
            "shown_age_ms" to s.ageMs,
            "effective_kwh" to s.effectiveKwh,
            "battery_temp_c" to s.batteryTempC,
            "charge_need" to s.chargeNeed,
        )
    }

    /** `charge_plan` of the current trip: per-leg arrivals of a trip with charges ([EnergyTelemetryFields]). */
    @Synchronized
    fun chargePlan(reason: String, arrivals: PlanArrivals) {
        val trip = tripId ?: return
        emit(TelemetryTypes.CHARGE_PLAN, EnergyTelemetryFields.chargePlan(trip, reason, arrivals))
    }

    companion object {
        const val REASON_INITIAL = "initial"
        const val REASON_PERIODIC = "periodic"
        const val REASON_RECALC = "recalc"

        /** A tank that rises by this many litres was filled: what the trip burnt is then unknown. */
        const val REFUEL_L = 3.0

        /** Longest wait for a battery level before `trip_start` goes without one. */
        const val START_WAIT_MS = 60_000L

        /** Navigation ending closer than this to the destination is an arrival. */
        const val ARRIVED_M = 1_000.0

        /** Parked near the destination this long, navigation on: the trip ended there. */
        const val PARKED_MS = 5 * 60_000L

        /** Parked away from the destination this long, navigation on: the trip ended there. */
        const val PARKED_AWAY_MS = 15 * 60_000L

        /** Farthest from the destination a long stop can still be the end of the trip. */
        const val PARKED_AWAY_M = 3_000.0

        /** Longest wait for a measured level when an estimated one is already there. */
        const val MEASURED_WAIT_MS = 20_000L

        /** A route shorter than this when navigation starts is no trip (navigation restarted at the destination). */
        const val MIN_ROUTE_M = 100.0

        /** Remaining distance changes under this are GPS noise, not driving. */
        const val STILL_M = 30.0
        const val ENDED_NAVIGATION = "navigation"
        const val ENDED_PARKED = "parked"

        /** `soc_start_pct` / `est_soc_start_pct` and `soc_source`. */
        @JvmStatic
        fun putSoc(fields: MutableMap<String, Any?>, prefix: String, soc: TripSoc?) {
            if (soc == null) return
            val key = if (soc.origin == DataOrigin.ESTIMATED) "est_${prefix}_pct" else "${prefix}_pct"
            fields[key] = soc.percent
            fields["soc_source"] = soc.origin
        }
    }
}

/** Field maps of the other energy and OBD2 records, named and in the units of docs/volt/TEST_TELEMETRY.md §3. */
object EnergyTelemetryFields {
    private const val WH_PER_KWH = 1000.0
    private const val W_PER_KW = 1000.0
    private const val M_PER_KM = 1000.0

    /** Legs written per record; a longer plan says so with `legs_truncated`. */
    const val MAX_LEGS = 8

    /**
     * `charge_plan` (docs/volt/TEST_TELEMETRY.md, « trajets avec recharges »): plain fields, legs numbered from 1.
     * `legN_arrival_pct` is the central arrival at the end of leg N (a stop, or the destination for the last one),
     * `legN_arrival_prudent_pct` the prudent one, `legN_depart_pct` the level the plan charges to there.
     */
    @JvmStatic
    fun chargePlan(trip: String?, reason: String, arrivals: PlanArrivals): Map<String, Any?> {
        val f = LinkedHashMap<String, Any?>()
        f["trip"] = trip
        f["reason"] = reason
        f["stops"] = arrivals.stops
        f["legs"] = arrivals.legs.size
        f["arrival_pct"] = arrivals.finalCentralPercent
        f["arrival_prudent_pct"] = arrivals.finalPrudentPercent
        f["margin_pct"] = arrivals.finalCentralPercent?.let { c -> arrivals.finalPrudentPercent?.let { c - it } }
        for (leg in arrivals.legs.take(MAX_LEGS)) {
            val k = "leg${leg.index}_"
            f[k + "end_m"] = leg.endKm * M_PER_KM
            f[k + "kwh"] = leg.kwh
            f[k + "start_pct"] = leg.startPercent
            f[k + "arrival_pct"] = leg.centralPercent
            f[k + "arrival_prudent_pct"] = leg.prudentPercent
            f[k + "depart_pct"] = leg.departurePercent
            f[k + "to_stop"] = leg.stationId != null
        }
        f["legs_truncated"] = arrivals.legs.size > MAX_LEGS
        return f
    }

    /** `energy_contrib`: the prediction of [prediction]'s route by cause, in Wh (sum = `predicted_wh`). */
    @JvmStatic
    fun contributions(trip: String?, prediction: EnergyPrediction, reason: String): Map<String, Any?> = linkedMapOf(
        "trip" to trip,
        "engine_version" to prediction.engineVersion,
        "reason" to reason,
        "contrib" to prediction.contributions.asMap(),
        "predicted_wh" to prediction.centralKwh * WH_PER_KWH,
        "prudent_wh" to prediction.prudentKwh * WH_PER_KWH,
        "distance_m" to prediction.distanceKm * M_PER_KM,
        "weather_source" to prediction.mainWeather,
        "elevation_known" to prediction.elevationKnown,
        "fallbacks" to prediction.fallbacks,
    )

    /**
     * `energy_sample` from one OBD2 power sample: derived energy since the trip start (U × I integrated by VoltNav,
     * `trust` = `derived`). While the current sign is unknown only the two polarities and the raw current and power
     * are given, never "used" and "regenerated", nor a `power_kw` the server would integrate as consumption.
     */
    @JvmStatic
    fun energySample(
        trip: String?,
        soc: ObdReading?,
        sample: PowerSample,
        energy: PolarityEnergy,
        sign: CurrentSign,
    ): Map<String, Any?> {
        val f = LinkedHashMap<String, Any?>()
        f["trip"] = trip
        f["soc_pct"] = soc?.value
        f["soc_source"] = soc?.origin
        f["soc_trust"] = soc?.confidence
        f["voltage_v"] = sample.voltageV
        f["skew_ms"] = sample.skewMs
        f["current_sign"] = sign
        val meter = energy.toMeter(sign)
        if (meter != null) {
            // Server convention: positive = drawn from the battery.
            val discharge = if (sign == CurrentSign.DISCHARGE_NEGATIVE) -1.0 else 1.0
            f["current_a"] = sample.currentA * discharge
            f["power_kw"] = sample.powerW * discharge / W_PER_KW
            f["kwh_used"] = meter.usedKwh
            f["kwh_regen"] = meter.regenKwh
        } else {
            // Sign unknown: raw values under other names, so nothing reads them as consumption.
            f["raw_current_a"] = sample.currentA
            f["raw_power_kw"] = sample.powerW / W_PER_KW
            f["kwh_positive"] = energy.positiveKwh
            f["kwh_negative"] = energy.negativeKwh
        }
        f["covered_s"] = energy.coveredS
        f["gap_s"] = energy.gapS
        f["trust"] = "derived"
        return f
    }

    /** `obd_sample`: one decoded value (only plausible values reach here, so `valid` is true). */
    @JvmStatic
    fun obdSample(reading: ObdReading): Map<String, Any?> = linkedMapOf(
        "signal" to reading.signal,
        "pid" to reading.requestId,
        "value" to reading.value,
        "unit" to reading.signal.unit,
        "trust" to reading.confidence,
        "origin" to reading.origin,
        "valid" to true,
    )

    /** `obd_link` for a loss of an open link, classified by [fr.hexoria.volt.ev.obd.LinkQuality]. */
    @JvmStatic
    fun obdLinkLost(event: LinkEvent, adapterKind: String?): Map<String, Any?> = linkedMapOf(
        "state" to "lost",
        "reason" to event.reason,
        "kind" to event.kind,
        "moving" to event.moving,
        "adapter_kind" to adapterKind,
        "error" to event.detail,
    )

    /** `obd_link` for a link (re)opened; [reconnectMs] null when the loss was a stop or the car asleep. */
    @JvmStatic
    fun obdLinkUp(reconnectMs: Long?, adapterKind: String?): Map<String, Any?> = linkedMapOf(
        "state" to "up",
        "reconnect_ms" to reconnectMs,
        "adapter_kind" to adapterKind,
    )

    /** `calibration`: what the vehicle's learning rests on, read-only (never applied from the server). */
    @JvmStatic
    fun calibration(vehicle: String?, learned: LearnedConsumption): Map<String, Any?> {
        val c = CalibrationState.of(learned)
        val last = learned.samples.lastOrNull()
        return linkedMapOf(
            "vehicle" to vehicle,
            "engine_version" to c.engineVersion,
            "active" to c.active,
            "samples" to learned.samples.size,
            "windows" to c.trips,
            "km" to c.km,
            "measured" to c.measured,
            "factor_global" to c.globalFactor,
            "factor_legacy" to c.legacyFactor,
            "last_ratio" to last?.ratio,
            "last_km" to last?.km,
            "last_speed_kmh" to last?.speedKmh?.takeIf { it.isFinite() },
            "last_temp_c" to last?.tempC,
            "last_measured" to last?.measured,
        )
    }

    /** `weather` where the car is: what the model uses there, with its source and age. */
    @JvmStatic
    fun weather(conditions: SegmentConditions, source: WeatherSource, ageMs: Long?): Map<String, Any?> = linkedMapOf(
        "temp_c" to conditions.outsideTempC,
        "wind_mps" to conditions.windSpeedMps,
        "wind_dir_deg" to conditions.windFromDeg.takeIf { it.isFinite() },
        "rain_mm_h" to conditions.precipitationMmH,
        "snow" to conditions.snow,
        "source" to source,
        "age_ms" to ageMs,
        "fallback" to (source == WeatherSource.SEASONAL_DEFAULT),
    )
}

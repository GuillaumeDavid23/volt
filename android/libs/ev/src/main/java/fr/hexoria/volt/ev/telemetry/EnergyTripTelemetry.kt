package fr.hexoria.volt.ev.telemetry

import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.energy.CalibrationState
import fr.hexoria.volt.ev.energy.EnergyPrediction
import fr.hexoria.volt.ev.energy.SegmentConditions
import fr.hexoria.volt.ev.energy.WeatherSource
import fr.hexoria.volt.ev.obd.CurrentSign
import fr.hexoria.volt.ev.obd.LinkEvent
import fr.hexoria.volt.ev.obd.ObdReading
import fr.hexoria.volt.ev.obd.PolarityEnergy
import fr.hexoria.volt.ev.obd.PowerSample
import fr.hexoria.volt.ev.range.LearnedConsumption

/** The car at departure, as a trip record names it: a pseudonym, never the garage name. */
data class TripVehicle(
    val pseudonym: String,
    val profileId: String,
    val usableKwh: Double,
    val sohPercent: Double?,
    val engineVersion: String,
)

/** A battery level with its origin: an estimated level is never written under a measured name. */
data class TripSoc(val percent: Double, val origin: DataOrigin)

/**
 * One arrival prediction. [centralPercent] is what the screens show, [prudentPercent] what the warnings use. With
 * VoltNav charging stops ahead the screens show no arrival level ([centralPercent] null); the plan's own arrival,
 * which rests on the prudent energy, may be given as [prudentPercent].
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
) {
    val hasArrival: Boolean get() = centralPercent != null || prudentPercent != null
}

/**
 * The trip records of the test telemetry (docs/volt/TEST_TELEMETRY.md §3): `trip_start`, the `initial` prediction the
 * error is measured against, `periodic` and `recalc` predictions, `route_recalc` and `trip_end`. Pure: the app feeds
 * it from navigation events and a periodic tick; [emit] is [VoltTelemetry.emit] in the app.
 *
 * - `trip_start` waits for a battery level ([START_WAIT_MS] at most), so `soc_start_pct` is the departure level.
 * - The `initial` prediction is the first one after `trip_start`; later ones are `periodic` or `recalc`.
 * - `trip_end` carries the last level seen; `reason` is `arrived` within [ARRIVED_M] of the destination.
 * - An [DataOrigin.ESTIMATED] level (carried forward by the model itself) is written `est_soc_…_pct`: it would
 *   otherwise make the model look right by construction. Simulated levels keep their name and `soc_source`.
 */
class EnergyTripTelemetry(private val emit: (String, Map<String, Any?>) -> Unit, private val newTripId: () -> String) {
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

    /** Navigation started: a new trip id; nothing is emitted before a level or [START_WAIT_MS]. */
    @Synchronized
    fun navigationStarted(nowMs: Long, vehicle: TripVehicle) {
        tripId = newTripId()
        this.vehicle = vehicle
        startedMs = nowMs
        startSent = false
        initialSent = false
        lastSoc = null
        routeM = null
        lastRemainingM = null
    }

    /**
     * A periodic look at the trip. Returns true when this tick sent the `initial` prediction (the app then adds the
     * contributions of the whole route).
     */
    @Synchronized
    fun tick(nowMs: Long, soc: TripSoc?, prediction: TripPrediction?): Boolean {
        val trip = tripId ?: return false
        soc?.let { lastSoc = it }
        prediction?.remainingM?.let {
            if (routeM == null) routeM = it
            lastRemainingM = it
        }
        if (!startSent) {
            if (soc == null && nowMs - startedMs < START_WAIT_MS) return false
            sendStart(trip, soc)
        }
        if (prediction?.hasArrival != true) return false
        val reason = if (initialSent) REASON_PERIODIC else REASON_INITIAL
        emit(TelemetryTypes.ENERGY_PREDICTION, predictionFields(trip, reason, prediction))
        val first = !initialSent
        initialSent = true
        return first
    }

    /** The route was built again while navigating ([fromChargePlan]: VoltNav's charging stops changed). */
    @Synchronized
    fun recalculated(reason: String, fromChargePlan: Boolean, prediction: TripPrediction?) {
        val trip = tripId ?: return
        prediction?.remainingM?.let { lastRemainingM = it }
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
        if (!startSent) sendStart(trip, soc ?: lastSoc)
        val end = soc ?: lastSoc
        val fields = LinkedHashMap<String, Any?>()
        fields["trip"] = trip
        putSoc(fields, "soc_end", end)
        fields["distance_m"] = drivenM
        fields["duration_ms"] = nowMs - startedMs
        fields["remaining_m"] = lastRemainingM
        fields["reason"] = if ((lastRemainingM ?: Double.MAX_VALUE) <= ARRIVED_M) "arrived" else "cancelled"
        emit(TelemetryTypes.TRIP_END, fields)
        tripId = null
    }

    private fun sendStart(trip: String, soc: TripSoc?) {
        val v = vehicle
        val fields = LinkedHashMap<String, Any?>()
        fields["trip"] = trip
        fields["engine_version"] = v?.engineVersion
        fields["vehicle"] = v?.pseudonym
        fields["vehicle_profile"] = v?.profileId
        fields["usable_kwh"] = v?.usableKwh
        fields["soh_pct"] = v?.sohPercent
        putSoc(fields, "soc_start", soc)
        fields["distance_m"] = routeM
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
    )

    companion object {
        const val REASON_INITIAL = "initial"
        const val REASON_PERIODIC = "periodic"
        const val REASON_RECALC = "recalc"

        /** Longest wait for a battery level before `trip_start` goes without one. */
        const val START_WAIT_MS = 60_000L

        /** Navigation ending closer than this to the destination is an arrival. */
        const val ARRIVED_M = 1_000.0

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

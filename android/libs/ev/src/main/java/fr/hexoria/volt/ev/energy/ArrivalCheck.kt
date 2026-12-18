package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.Geo
import fr.hexoria.volt.ev.TelemetrySource
import kotlin.math.abs

/*
 * Local comparison between the arrival level predicted at departure and the level found at the destination
 * (docs/volt/ENERGY_MODEL.md §11). Pure: the app records, stores and shows; nothing here is sent anywhere and nothing
 * changes an estimate.
 */

/** A battery level with its origin and the wall-clock time it was read. */
data class LevelReading(val percent: Double, val origin: DataOrigin, val source: TelemetrySource, val readAtMs: Long)

/** Where the predicted arrival comes from. */
enum class PredictionBasis {
    /** No charging stop: the arrival the navigation shows (central) and warns on (prudent). */
    DIRECT,

    /** Charging stops planned: the checked plan's final arrival, which assumes every stop charges to its target. */
    CHARGE_PLAN,
}

/**
 * What VoltNav predicted when the guidance started. [destination] stays on the phone (never exported). [prudentPercent]
 * is the arrival the warnings use (central − spread); null or equal to the central one when the engine has no spread.
 */
data class DepartureForecast(
    val tripId: String,
    val startedAtMs: Long,
    val capturedAtMs: Long,
    val destination: String?,
    val distanceKm: Double,
    val departure: LevelReading,
    val centralPercent: Double,
    val prudentPercent: Double?,
    val plannedStops: Int,
    val basis: PredictionBasis,
    val engineVersion: String,
    val vehicleId: String,
    val outsideTempC: Double?,
    val outsideSource: String?,
) {
    /** Spread of the prediction (central − prudent), null when there is none. */
    val spreadPoints: Double?
        get() = prudentPercent?.let { centralPercent - it }?.takeIf { it.isFinite() && it > 0.0 }

    /** Symmetric band central ± spread (an assumption: the engine only publishes the low side). */
    val band: ClosedFloatingPointRange<Double>?
        get() = spreadPoints?.let { (centralPercent - it)..(centralPercent + it) }
}

/** How the level at the destination is known. Only [OBD_MEASURED] and [MANUAL_AT_ARRIVAL] give an error. */
enum class ArrivalMeasure(val counted: Boolean) {
    /** Fresh OBD2 reading of the car. */
    OBD_MEASURED(true),

    /** Typed by the driver from the dashboard at the destination: counted, always labelled as typed. */
    MANUAL_AT_ARRIVAL(true),

    /** A typed level from before the arrival (the start of the trip, or on the way): not the arrival level. */
    MANUAL_EARLIER(false),

    /** VoltNav's own estimate (last reliable level minus the energy driven since): never a measure. */
    ESTIMATED(false),

    /** An OBD2 reading too old at the arrival. */
    STALE(false),

    /** A source that is not checked (car host, unknown). */
    UNVERIFIED(false),

    /** The simulator. */
    SIMULATED(false),

    /** No level at all. */
    NONE(false),
}

/** Why a comparison with an error is still left out of the summary. */
enum class ArrivalCaveat {
    /** Planned charges: whether each stop charged to its target is not checked. */
    CHARGE_STOPS_UNVERIFIED,

    /** The charging stops changed during the guidance: the departure prediction was for another plan. */
    PLAN_CHANGED,

    /** The departure level came from the simulator. */
    DEPARTURE_SIMULATED,
}

/** One trip driven to its destination, with the predicted and the real arrival. */
data class ArrivalCheck(
    val forecast: DepartureForecast,
    val arrivedAtMs: Long,
    val arrival: LevelReading?,
    val planChanged: Boolean = false,
) {
    val measure: ArrivalMeasure get() = ArrivalChecks.measure(arrival, arrivedAtMs)

    val caveats: List<ArrivalCaveat>
        get() = buildList {
            if (forecast.plannedStops > 0) add(ArrivalCaveat.CHARGE_STOPS_UNVERIFIED)
            if (planChanged) add(ArrivalCaveat.PLAN_CHANGED)
            if (forecast.departure.origin == DataOrigin.SIMULATED) add(ArrivalCaveat.DEPARTURE_SIMULATED)
        }

    /** Real minus predicted (central), in points; null unless the arrival level is measured or typed at arrival. */
    val errorPoints: Double?
        get() = arrival?.takeIf { measure.counted }?.let { it.percent - forecast.centralPercent }

    /** Whether the real level fell in the band; null without an error or without a band. */
    val withinBand: Boolean?
        get() {
            val real = arrival?.takeIf { measure.counted }?.percent ?: return null
            return forecast.band?.contains(real)
        }

    /** Counted in the summary: an error and no caveat. */
    val counted: Boolean get() = errorPoints != null && caveats.isEmpty()

    /**
     * The driver types the level read on the dashboard after the arrival. Accepted only when the arrival has no
     * counted level yet and within [ArrivalChecks.MANUAL_AFTER_MS]; otherwise null.
     */
    fun withManualArrival(percent: Double, typedAtMs: Long): ArrivalCheck? {
        if (measure.counted || !percent.isFinite() || percent !in 0.0..PERCENT) return null
        if (typedAtMs - arrivedAtMs !in 0..ArrivalChecks.MANUAL_AFTER_MS) return null
        return copy(arrival = LevelReading(percent, DataOrigin.MANUAL, TelemetrySource.MANUAL, typedAtMs))
    }

    private companion object {
        const val PERCENT = 100.0
    }
}

object ArrivalChecks {
    /** An OBD2 level counts when read at most this long before the arrival (the hub's own freshness limit). */
    const val OBD_FRESH_MS = BatteryState.DEFAULT_MAX_AGE_MS

    /** A typed level counts when typed at most this long before the arrival (parked at the destination). */
    const val MANUAL_BEFORE_MS = 10 * 60_000L

    /** The driver may type the arrival level up to this long after the arrival. */
    const val MANUAL_AFTER_MS = 30 * 60_000L

    /** The departure prediction is taken in the first minutes of the guidance only. */
    const val CAPTURE_WINDOW_MS = 5 * 60_000L

    @JvmStatic
    fun measure(reading: LevelReading?, arrivedAtMs: Long): ArrivalMeasure {
        val r = reading ?: return ArrivalMeasure.NONE
        val before = arrivedAtMs - r.readAtMs
        return when {
            r.origin == DataOrigin.SIMULATED || r.source == TelemetrySource.SIMULATOR -> ArrivalMeasure.SIMULATED

            r.origin == DataOrigin.ESTIMATED -> ArrivalMeasure.ESTIMATED

            r.origin == DataOrigin.MANUAL ->
                if (before in -MANUAL_AFTER_MS..MANUAL_BEFORE_MS) {
                    ArrivalMeasure.MANUAL_AT_ARRIVAL
                } else {
                    ArrivalMeasure.MANUAL_EARLIER
                }

            r.source != TelemetrySource.OBD2 -> ArrivalMeasure.UNVERIFIED

            before in -BatteryState.CLOCK_SKEW_MS..OBD_FRESH_MS -> ArrivalMeasure.OBD_MEASURED

            else -> ArrivalMeasure.STALE
        }
    }
}

/** Summary over the counted comparisons only. */
data class ArrivalSummary(
    val trips: Int,
    val counted: Int,
    val obd: Int,
    val typed: Int,
    val meanErrorPoints: Double?,
    val meanAbsErrorPoints: Double?,
    val withBand: Int,
    val withinBandShare: Double?,
) {
    companion object {
        @JvmStatic
        fun of(checks: List<ArrivalCheck>): ArrivalSummary {
            val used = checks.filter { it.counted }
            val errors = used.mapNotNull { it.errorPoints }
            val banded = used.mapNotNull { it.withinBand }
            return ArrivalSummary(
                trips = checks.size,
                counted = used.size,
                obd = used.count { it.measure == ArrivalMeasure.OBD_MEASURED },
                typed = used.count { it.measure == ArrivalMeasure.MANUAL_AT_ARRIVAL },
                meanErrorPoints = errors.takeIf { it.isNotEmpty() }?.average(),
                meanAbsErrorPoints = errors.takeIf { it.isNotEmpty() }?.map { abs(it) }?.average(),
                withBand = banded.size,
                withinBandShare = banded.takeIf { it.isNotEmpty() }?.let { b -> b.count { it }.toDouble() / b.size },
            )
        }
    }
}

/**
 * The guidance in progress: one departure forecast, then the arrival. A guidance stopped before the destination
 * (abandoned, paused at a charger, app closed) gives nothing; a new guidance drops the previous one.
 */
class ArrivalTracker {
    private var tripId: String? = null
    private var startedAtMs = 0L
    private var forecast: DepartureForecast? = null
    private var planChanged = false
    private var destLat = Double.NaN
    private var destLon = Double.NaN

    val pendingTripId: String? get() = tripId

    /** When the guidance in progress started. */
    val startedAt: Long get() = startedAtMs

    /** Whether a forecast may still be taken for the guidance in progress. */
    fun wantsForecast(nowMs: Long): Boolean =
        tripId != null && forecast == null && nowMs - startedAtMs <= ArrivalChecks.CAPTURE_WINDOW_MS

    /** A guidance started towards [lat], [lon] (kept in memory only, to notice another destination). */
    fun started(id: String, nowMs: Long, lat: Double = Double.NaN, lon: Double = Double.NaN) {
        tripId = id
        startedAtMs = nowMs
        destLat = lat
        destLon = lon
        forecast = null
        planChanged = false
    }

    /** The first forecast of the guidance is kept; later ones and forecasts for another trip are ignored. */
    fun forecast(f: DepartureForecast): Boolean {
        if (f.tripId != tripId || forecast != null || !f.centralPercent.isFinite()) return false
        if (f.capturedAtMs - startedAtMs > ArrivalChecks.CAPTURE_WINDOW_MS) return false
        forecast = f
        return true
    }

    /** The charging stops changed while guiding (added, removed or replaced). */
    fun planChanged() {
        if (tripId != null) planChanged = true
    }

    /** A new route was built while guiding: another destination ends the comparison (not the trip predicted). */
    fun routeBuilt(lat: Double, lon: Double) {
        if (tripId == null || !destLat.isFinite() || !lat.isFinite()) return
        if (Geo.distanceKm(destLat, destLon, lat, lon) > OTHER_DESTINATION_KM) stopped()
    }

    /** The router reached the destination: the comparison, or null without a forecast for this trip. */
    fun arrived(nowMs: Long, reading: LevelReading?): ArrivalCheck? {
        val check = forecast?.let { ArrivalCheck(it, nowMs, reading, planChanged) }
        stopped()
        return check
    }

    /** The guidance ended without arriving: nothing is compared. */
    fun stopped() {
        tripId = null
        forecast = null
        planChanged = false
    }

    private companion object {
        const val OTHER_DESTINATION_KM = 0.5
    }
}

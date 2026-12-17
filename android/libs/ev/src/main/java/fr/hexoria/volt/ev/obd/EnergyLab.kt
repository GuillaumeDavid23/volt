package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.DataOrigin
import java.security.MessageDigest
import java.util.Locale

/**
 * What the energy lab shows from the energy model. The model (another module) fills it; the lab only displays it and
 * says "not available" while nothing is wired ([EnergyReportSource]). Plain values so neither side depends on the
 * other's classes.
 *
 * @param contributionsWh predicted energy by cause (rolling, aerodynamics, climb, heating, regeneration…), in Wh.
 * @param sources what the prediction rests on ("consumption learned on 3 trips", "outside temperature read"…).
 * @param fallbacks values used because a better one was missing ("new-battery capacity", "default 15 °C"…).
 */
data class EnergyReportView(
    val engineVersion: String?,
    val predictedKwh: Double?,
    val contributionsWh: Map<String, Double> = emptyMap(),
    val sources: List<String> = emptyList(),
    val fallbacks: List<String> = emptyList(),
    val calibration: String? = null,
)

/** Supplies [EnergyReportView] for the current trip, or null when there is none. Wired by the app. */
fun interface EnergyReportSource {
    fun report(): EnergyReportView?
}

/** One point of a trip in the energy lab. Positions are only kept when the driver allowed it (export option). */
data class EnergyLabSample(
    val atMs: Long,
    val kmDriven: Double?,
    val remainingKm: Double?,
    val socPercent: Double?,
    val socOrigin: DataOrigin?,
    /** VoltNav's predicted battery level at the destination at this moment. */
    val predictedArrivalSoc: Double?,
    /** Energy derived from voltage × current since the trip start, null while the current sign is unknown. */
    val meter: EnergyMeter?,
    val speedKmh: Double? = null,
    val lat: Double? = null,
    val lon: Double? = null,
)

/**
 * A navigated trip seen by the energy lab: the prediction at the start, every recalculation, and the battery level
 * actually read. "Real" figures only come from [DataOrigin.MEASURED] levels: a typed, estimated or simulated level is
 * shown with its origin but never used as the real consumption.
 */
class EnergyLabTrip(val startedAtMs: Long, val routeKm: Double?) {
    private val list = mutableListOf<EnergyLabSample>()

    @Volatile
    var finishedAtMs: Long? = null
        private set

    @Synchronized
    fun add(sample: EnergyLabSample) {
        if (finishedAtMs != null) return
        if (list.size >= MAX_SAMPLES) list.removeAt(1) // keep the start, thin the oldest middle points
        list += sample
    }

    @Synchronized
    fun finish(atMs: Long) {
        if (finishedAtMs == null) finishedAtMs = atMs
    }

    @Synchronized
    fun samples(): List<EnergyLabSample> = list.toList()

    /** First measured level of the trip. */
    val startSoc: EnergyLabSample? get() = samples().firstOrNull {
        it.socOrigin == DataOrigin.MEASURED &&
            it.socPercent != null
    }

    /** Last measured level of the trip. */
    val lastSoc: EnergyLabSample? get() = samples().lastOrNull {
        it.socOrigin == DataOrigin.MEASURED &&
            it.socPercent != null
    }

    /** The first prediction of the arrival level. */
    val initialPrediction: Double? get() = samples().firstNotNullOfOrNull { it.predictedArrivalSoc }

    /** The latest prediction of the arrival level. */
    val latestPrediction: Double? get() = samples().lastOrNull { it.predictedArrivalSoc != null }?.predictedArrivalSoc

    /** Measured points used so far (start minus now), or null without two measured levels. */
    val realDropPoints: Double?
        get() {
            val a = startSoc?.socPercent ?: return null
            val b = lastSoc?.takeIf { it !== startSoc }?.socPercent ?: return null
            return a - b
        }

    /** Points the initial prediction gave for the whole route (start level minus predicted arrival). */
    val predictedDropPoints: Double?
        get() {
            val a = startSoc?.socPercent ?: return null
            val p = initialPrediction ?: return null
            return a - p
        }

    /**
     * Points the initial prediction gave for the distance driven so far (linear share of the route), to compare with
     * [realDropPoints] during the trip.
     */
    val predictedDropSoFarPoints: Double?
        get() {
            val total = predictedDropPoints ?: return null
            val km = lastSoc?.kmDriven ?: return null
            val route = routeKm?.takeIf { it > 0 } ?: return null
            return total * (km / route).coerceIn(0.0, 1.0)
        }

    /** Real minus predicted drop so far: positive when the model is optimistic. */
    val errorSoFarPoints: Double?
        get() {
            val real = realDropPoints ?: return null
            val predicted = predictedDropSoFarPoints ?: return null
            return real - predicted
        }

    /**
     * At arrival: measured final level minus the initial prediction (negative when the car arrived lower than
     * announced). Null before [finish] or without measured levels.
     */
    val arrivalErrorPoints: Double?
        get() {
            if (finishedAtMs == null) return null
            val last = lastSoc?.socPercent ?: return null
            val p = initialPrediction ?: return null
            return last - p
        }

    /** Real ÷ predicted drop over the whole trip, at arrival (2.33 for 37 → 30 % against 34 % predicted). */
    val dropRatio: Double?
        get() {
            if (finishedAtMs == null) return null
            val real = realDropPoints ?: return null
            val predicted = predictedDropPoints?.takeIf { it > 0 } ?: return null
            return real / predicted
        }

    companion object {
        /** About 8 h at one sample every 30 s. */
        const val MAX_SAMPLES = 1000
    }
}

/**
 * Anonymisable export of an [EnergyLabTrip]: CSV with a commented header. No adapter address, no vehicle name, a
 * pseudonymous vehicle id ([pseudonym]); positions only when [includePositions] (the driver ticked it).
 */
object EnergyLabExport {
    const val HEADER = "t_s,km_driven,remaining_km,soc,soc_origin,predicted_arrival_soc,derived_used_kwh," +
        "derived_regen_kwh,derived_covered_s,derived_gap_s,speed_kmh"

    @JvmStatic
    @Suppress("LongParameterList") // One export call with every block named at the call site.
    fun csv(
        trip: EnergyLabTrip,
        vehicleId: String,
        appVersion: String,
        meta: List<String>,
        report: EnergyReportView?,
        includePositions: Boolean,
    ): String {
        val sb = StringBuilder()
        sb.append("# VoltNav energy lab export\n")
        sb.append("# vehicle ").append(vehicleId).append('\n')
        sb.append("# app ").append(appVersion).append('\n')
        sb.append("# route_km ").append(num(trip.routeKm)).append('\n')
        sb.append("# initial_prediction_soc ").append(num(trip.initialPrediction)).append('\n')
        sb.append("# latest_prediction_soc ").append(num(trip.latestPrediction)).append('\n')
        sb.append("# real_drop_points ").append(num(trip.realDropPoints)).append('\n')
        sb.append("# predicted_drop_points ").append(num(trip.predictedDropPoints)).append('\n')
        sb.append("# arrival_error_points ").append(num(trip.arrivalErrorPoints)).append('\n')
        sb.append("# derived energy = integral of pack voltage x current read by OBD2, not a BMS figure\n")
        sb.append("# engine ").append(report?.engineVersion ?: "not available").append('\n')
        report?.contributionsWh?.forEach { (k, v) ->
            sb.append("# contribution_wh ").append(k).append(' ').append(num(v)).append('\n')
        }
        meta.forEach { sb.append("# ").append(ObdLog.anonymise(it)).append('\n') }
        sb.append(HEADER).append(if (includePositions) ",lat,lon" else "").append('\n')
        for (s in trip.samples()) {
            val row = mutableListOf(
                num((s.atMs - trip.startedAtMs) / MS_PER_S),
                num(s.kmDriven),
                num(s.remainingKm),
                num(s.socPercent),
                s.socOrigin?.name ?: "",
                num(s.predictedArrivalSoc),
                num(s.meter?.usedKwh),
                num(s.meter?.regenKwh),
                num(s.meter?.coveredS),
                num(s.meter?.gapS),
                num(s.speedKmh),
            )
            if (includePositions) {
                row += num(s.lat)
                row += num(s.lon)
            }
            sb.append(row.joinToString(",")).append('\n')
        }
        return sb.toString()
    }

    /** Stable pseudonym of [vehicleId] salted per installation: the same car keeps its id, nobody can reverse it. */
    @JvmStatic
    fun pseudonym(vehicleId: String, installSalt: String): String =
        MessageDigest.getInstance("SHA-256").digest("$installSalt|$vehicleId".toByteArray())
            .take(PSEUDONYM_BYTES).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    private fun num(v: Double?) = v?.takeIf { it.isFinite() }?.let { String.format(Locale.ROOT, "%.4f", it) } ?: ""

    private const val MS_PER_S = 1000.0
    private const val PSEUDONYM_BYTES = 6
}

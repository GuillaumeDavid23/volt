package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.Availability
import java.io.BufferedReader
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.ChronoField

/**
 * Status of a station's points as QualiCharge last published them (IRVE dynamique, by charge point), with the age of
 * the newest report. Never a promise: a point free now can be taken in two hours. [AvailabilityPolicy] decides what
 * a status may be used for.
 */
data class StationStatus(
    val free: Int,
    val occupied: Int,
    val outOfService: Int,
    val unknown: Int,
    /** Newest report among the station's points, epoch ms. */
    val reportedAtMs: Long,
)

object ChargeAvailability {
    /** Reads `charge_points.tsv` (point id, tab, station id; « # » comments): the station of every charge point. */
    fun readPoints(reader: BufferedReader): Map<String, String> {
        val points = HashMap<String, String>()
        reader.useLines { lines ->
            lines.filterNot { it.startsWith("#") }.forEach { line ->
                val tab = line.indexOf('\t')
                if (tab > 0) points[line.substring(0, tab).trim()] = line.substring(tab + 1).trim()
            }
        }
        return points
    }

    /** Reads QualiCharge's dynamic CSV, keeping the newest report per point, grouped by station. */
    fun parse(reader: BufferedReader, stationOfPoint: (String) -> String?): Map<String, StationStatus> {
        val header = reader.readLine()?.split(',') ?: return emptyMap()
        val iPoint = header.indexOf("id_pdc_itinerance")
        val iState = header.indexOf("etat_pdc")
        val iUse = header.indexOf("occupation_pdc")
        val iTime = header.indexOf("horodatage")
        if (minOf(iPoint, iState, iUse, iTime) < 0) return emptyMap()
        val latest = HashMap<String, Pair<Long, Availability>>()
        reader.forEachLine { line ->
            val f = line.split(',')
            if (f.size <= maxOf(iPoint, iState, iUse, iTime)) return@forEachLine
            val at = epochMs(f[iTime]) ?: return@forEachLine
            val point = f[iPoint].trim()
            if ((latest[point]?.first ?: Long.MIN_VALUE) < at) latest[point] = at to state(f[iState], f[iUse])
        }
        return latest.entries
            .mapNotNull { (point, report) -> stationOfPoint(point)?.let { it to report } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, reports) ->
                StationStatus(
                    free = reports.count { it.second == Availability.AVAILABLE },
                    occupied = reports.count { it.second == Availability.OCCUPIED },
                    outOfService = reports.count { it.second == Availability.OUT_OF_SERVICE },
                    unknown = reports.count { it.second == Availability.UNKNOWN },
                    reportedAtMs = reports.maxOf { it.first },
                )
            }
    }

    private fun state(state: String, use: String): Availability = when {
        state == "hors_service" -> Availability.OUT_OF_SERVICE
        state != "en_service" -> Availability.UNKNOWN
        use == "libre" -> Availability.AVAILABLE
        use == "occupe" || use == "reserve" -> Availability.OCCUPIED
        else -> Availability.UNKNOWN
    }

    private val TIME: DateTimeFormatter = DateTimeFormatterBuilder()
        .appendPattern("yyyy-MM-dd HH:mm:ss")
        .optionalStart().appendFraction(ChronoField.NANO_OF_SECOND, 0, 9, true).optionalEnd()
        .appendPattern("xxx")
        .toFormatter()

    internal fun epochMs(text: String): Long? =
        runCatching { OffsetDateTime.parse(text.trim(), TIME).toInstant().toEpochMilli() }.getOrNull()
}

/**
 * What a published status may be used for. Strict on age, because a status says nothing about the time of arrival:
 * - planning drops a station only when every point was reported out of service within [OUT_OF_SERVICE_MAX_AGE_MS];
 * - « free » or « occupied » is shown only for a report at most [SHOW_MAX_AGE_MS] old, as « signalée libre il y a
 *   N min », never as a guarantee, and only for a stop the car reaches within [SHOW_MAX_ETA_S];
 * - everything else is « disponibilité inconnue ».
 */
object AvailabilityPolicy {
    const val OUT_OF_SERVICE_MAX_AGE_MS = 2 * 60 * 60 * 1000L
    const val SHOW_MAX_AGE_MS = 15 * 60 * 1000L
    const val SHOW_MAX_ETA_S = 30 * 60.0

    /** A report from the future (clock skew) is treated as unknown. */
    private fun ageMs(status: StationStatus, nowMs: Long): Long? = (nowMs - status.reportedAtMs).takeIf { it >= 0 }

    fun outOfService(status: StationStatus?, nowMs: Long): Boolean {
        val s = status ?: return false
        val age = ageMs(s, nowMs) ?: return false
        return age <= OUT_OF_SERVICE_MAX_AGE_MS && s.outOfService > 0 && s.free + s.occupied + s.unknown == 0
    }

    /** The status to show for a stop reached in [etaS], or [Availability.UNKNOWN]. */
    fun shown(status: StationStatus?, nowMs: Long, etaS: Double): Availability =
        (explain(status, loaded = true, nowMs = nowMs, etaS = etaS) as? StatusShown.Reported)?.availability
            ?: Availability.UNKNOWN

    /**
     * What the stop's line says, and why. The rules above are unchanged; only the reason a status is not used is
     * told (campaign 3: statuses of 21111 stations loaded, every stop still « availability unknown » although the
     * stations had reports, hours old). The report's age comes first: an old report is « too old » whatever the
     * stop's distance; a recent one for a stop reached later than [SHOW_MAX_ETA_S] is « too far ahead ».
     */
    fun explain(status: StationStatus?, loaded: Boolean, nowMs: Long, etaS: Double): StatusShown {
        if (!loaded) return StatusShown.NotChecked
        val s = status ?: return StatusShown.NoReport
        val age = ageMs(s, nowMs) ?: return StatusShown.NoReport
        return when {
            age > SHOW_MAX_AGE_MS -> StatusShown.TooOld(age)
            etaS > SHOW_MAX_ETA_S -> StatusShown.TooFarAhead(age)
            s.free > 0 -> StatusShown.Reported(Availability.AVAILABLE, age)
            s.occupied > 0 -> StatusShown.Reported(Availability.OCCUPIED, age)
            s.outOfService > 0 && s.unknown == 0 -> StatusShown.Reported(Availability.OUT_OF_SERVICE, age)
            else -> StatusShown.Reported(Availability.UNKNOWN, age)
        }
    }
}

/** What a stop's availability line says ([AvailabilityPolicy.explain]); ages in ms. */
sealed interface StatusShown {
    /** The driver has not downloaded the statuses. */
    data object NotChecked : StatusShown

    /** Downloaded, but nothing published for this station's points. */
    data object NoReport : StatusShown

    /** The newest report is older than [AvailabilityPolicy.SHOW_MAX_AGE_MS]: not used, said as too old. */
    data class TooOld(val ageMs: Long) : StatusShown

    /** A recent report, for a stop reached too late for it to mean anything. */
    data class TooFarAhead(val ageMs: Long) : StatusShown

    /** A recent report for a near stop, shown with its age, never as a promise. */
    data class Reported(val availability: Availability, val ageMs: Long) : StatusShown
}

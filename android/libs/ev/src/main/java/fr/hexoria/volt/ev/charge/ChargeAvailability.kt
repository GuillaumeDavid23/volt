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
    /** Newest report among the station's points, epoch ms: the last time one of them changed. */
    val reportedAtMs: Long,
    /** What VoltNav's server adds, null when the statuses come straight from the national file. */
    val live: Live? = null,
    /** National file only: newest report of a free point, and of an occupied one. */
    val freeAtMs: Long? = null,
    val occupiedAtMs: Long? = null,
) {
    val points: Int get() = free + occupied + outOfService + unknown

    /**
     * @param networkAtMs newest report of the station's network: while it reports, a point that has not changed for
     *   hours is still what it last said.
     * @param fast the points of 50 kW or more, null when there is none.
     * @param fastOnly the counts of the station are already those of [fast] ([seenBy]).
     */
    data class Live(val networkAtMs: Long, val fast: StationStatus? = null, val fastOnly: Boolean = false)

    /** The points that matter to a car: a free 22 kW point is no use to one that stops to charge fast. */
    fun seenBy(fastCar: Boolean): StationStatus {
        val fast = live?.fast?.takeIf { fastCar && it.points > 0 } ?: return this
        return fast.copy(live = Live(live.networkAtMs, fastOnly = true))
    }
}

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
            val state = state(f[iState], f[iUse])
            val old = latest[point]
            if (old == null || old.first < at) {
                latest[point] = at to state
            } else if (old.first == at && old.second != state) {
                // Two sources contradict each other: neither is believed.
                latest[point] = at to Availability.UNKNOWN
            }
        }
        return latest.entries
            .mapNotNull { (point, report) -> stationOfPoint(point)?.let { it to report } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, reports) ->
                fun newest(state: Availability) = reports.filter { it.second == state }.maxOfOrNull { it.first }
                StationStatus(
                    free = reports.count { it.second == Availability.AVAILABLE },
                    occupied = reports.count { it.second == Availability.OCCUPIED },
                    outOfService = reports.count { it.second == Availability.OUT_OF_SERVICE },
                    unknown = reports.count { it.second == Availability.UNKNOWN },
                    reportedAtMs = reports.maxOf { it.first },
                    freeAtMs = newest(Availability.AVAILABLE),
                    occupiedAtMs = newest(Availability.OCCUPIED),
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
 * The national file made by VoltNav's server (tools/volt/chargers_live, « volt-chargers-1 »): one line per station,
 * ages in minutes when it was made.
 */
object LiveChargers {
    const val FORMAT = "volt-chargers-1"
    private val COLUMNS = listOf(
        "station", "free", "occupied", "out", "unknown",
        "fast_free", "fast_occupied", "fast_out", "fast_unknown", "changed_min", "network_min", "fast_changed_min",
    )
    private const val FAST = 4
    private const val CHANGED = 8
    private const val NETWORK = 9
    private const val FAST_CHANGED = 10
    private const val MS_PER_S = 1000L
    private const val MS_PER_MIN = 60_000L

    /** Null for a file this version cannot read. Columns may be added after the known ones. */
    fun parse(reader: BufferedReader): Map<String, StationStatus>? {
        val head = reader.readLine()?.split('\t') ?: return null
        val madeMs = head.getOrNull(1)?.removePrefix("produced_s=")?.toLongOrNull()?.times(MS_PER_S)
        val columns = reader.readLine()?.split('\t')
        if (head[0] != "#$FORMAT" || madeMs == null || columns?.take(COLUMNS.size) != COLUMNS) return null
        val stations = HashMap<String, StationStatus>()
        reader.forEachLine { line ->
            val f = line.split('\t')
            val n = f.subList(1, minOf(f.size, COLUMNS.size)).mapNotNull { it.toIntOrNull() }
            if (n.size == COLUMNS.size - 1) stations[f[0]] = status(n, madeMs)
        }
        return stations
    }

    private fun status(n: List<Int>, madeMs: Long): StationStatus {
        val changedMs = madeMs - n[CHANGED] * MS_PER_MIN
        val fastChangedMs = madeMs - n[FAST_CHANGED] * MS_PER_MIN
        val fast = StationStatus(n[FAST], n[FAST + 1], n[FAST + 2], n[FAST + 3], fastChangedMs).takeIf { it.points > 0 }
        val live = StationStatus.Live(madeMs - n[NETWORK] * MS_PER_MIN, fast)
        return StationStatus(n[0], n[1], n[2], n[3], changedMs, live)
    }
}

/**
 * What a published status may be used for. Strict on age, because a status says nothing about the time of arrival:
 * - planning drops a station only when every point is reported out of service, the last one within
 *   [OUT_OF_SERVICE_MAX_AGE_MS]: a report is the point's last change, so an older one is a longer breakdown;
 * - « free » or « occupied » is shown only for a report at most [SHOW_MAX_AGE_MS] old, as « signalée libre il y a
 *   N min », never as a guarantee, and only for a stop the car reaches within [SHOW_MAX_ETA_S];
 * - everything else is « disponibilité inconnue ».
 * With VoltNav's server ([StationStatus.Live]) there are two ages, never one for the other: the network must have
 * reported recently, and « free » or « occupied » must have changed within [STATE_MAX_MS].
 */
object AvailabilityPolicy {
    const val OUT_OF_SERVICE_MAX_AGE_MS = 2 * 60 * 60 * 1000L
    const val SHOW_MAX_AGE_MS = 15 * 60 * 1000L
    const val SHOW_MAX_ETA_S = 30 * 60.0

    /** Unchanged for longer, a state proves nothing any more, even on a network that reports. */
    const val STATE_MAX_MS = 48 * 60 * 60 * 1000L

    /** Broken down for a day already: not repaired in the hours to come. */
    const val LASTING_FAULT_MS = 24 * 60 * 60 * 1000L

    /** A report from the future (clock skew) is treated as unknown. */
    private fun ageMs(status: StationStatus, nowMs: Long): Long? {
        val heardMs = status.live?.networkAtMs ?: status.reportedAtMs
        return (nowMs - heardMs).takeIf { it >= 0 }
    }

    fun outOfService(status: StationStatus?, nowMs: Long): Boolean {
        val s = status ?: return false
        val age = ageMs(s, nowMs) ?: return false
        return age <= OUT_OF_SERVICE_MAX_AGE_MS && s.outOfService > 0 && s.free + s.occupied + s.unknown == 0
    }

    /** [outOfService], and for so long that a car leaving later today finds it so too. */
    fun lastingFault(status: StationStatus?, nowMs: Long): Boolean =
        status?.live != null && nowMs - status.reportedAtMs >= LASTING_FAULT_MS && outOfService(status, nowMs)

    private fun outlived(s: StationStatus, nowMs: Long): Boolean =
        s.live != null && s.free + s.occupied > 0 && nowMs - s.reportedAtMs > STATE_MAX_MS

    /** The status to show for a stop reached in [etaS], or [Availability.UNKNOWN]. */
    fun shown(status: StationStatus?, nowMs: Long, etaS: Double): Availability =
        (explain(status, loaded = true, nowMs = nowMs, etaS = etaS) as? StatusShown.Reported)?.availability
            ?: Availability.UNKNOWN

    /**
     * The change of another point says nothing about this state, last reported at [atMs]. An old « free » does not make
     * the station occupied either: that point may still be free.
     */
    private fun StatusShown.Reported.withItsOwnAge(atMs: Long?, nowMs: Long): StatusShown = when {
        atMs == null -> this
        nowMs - atMs > SHOW_MAX_AGE_MS -> copy(availability = Availability.UNKNOWN)
        else -> copy(ageMs = nowMs - atMs)
    }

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
        val live = s.takeIf { it.live != null }
        fun reported(state: Availability, atMs: Long? = null) =
            StatusShown.Reported(state, age, live).withItsOwnAge(atMs, nowMs)
        return when {
            age > SHOW_MAX_AGE_MS -> StatusShown.TooOld(age)

            etaS > SHOW_MAX_ETA_S -> StatusShown.TooFarAhead(age)

            outlived(s, nowMs) ->
                reported(Availability.UNKNOWN)

            s.free > 0 -> reported(Availability.AVAILABLE, s.freeAtMs)

            s.occupied > 0 -> reported(Availability.OCCUPIED, s.occupiedAtMs)

            s.outOfService > 0 && s.unknown == 0 -> reported(Availability.OUT_OF_SERVICE)

            else -> reported(Availability.UNKNOWN)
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
    data class Reported(
        val availability: Availability,
        /** Age of the report, or of the last news of the network when [points] is given. */
        val ageMs: Long,
        /** The points behind it, from VoltNav's server; last change: [StationStatus.reportedAtMs]. */
        val points: StationStatus? = null,
    ) : StatusShown
}

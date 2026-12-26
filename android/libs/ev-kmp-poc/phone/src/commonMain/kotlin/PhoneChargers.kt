package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.ChargerSummary
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.GridStationIndex
import fr.hexoria.volt.ev.IrvePack
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.AvailabilityPolicy
import fr.hexoria.volt.ev.charge.ChargeAvailability
import fr.hexoria.volt.ev.charge.ChargeTariffPack
import fr.hexoria.volt.ev.charge.ChargerHours
import fr.hexoria.volt.ev.charge.StationStatus
import fr.hexoria.volt.ev.charge.StatusShown
import fr.hexoria.volt.ev.refuel.LocalTime
import fr.hexoria.volt.ev.refuel.OpeningHours
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.math.roundToInt

/**
 * The chargers of the IRVE file and their published prices, the files of the Android app: made off the main thread,
 * then only read. Fails when the file of the chargers cannot be read.
 *
 * @param stations irve_stations.pack
 * @param tariffs charge_tariffs.tsv.gz: without it, prices are the ones the driver set, or the usual ones.
 */
class PhoneChargers @Throws(Exception::class) constructor(stations: String, tariffs: String?) {
    internal val index: GridStationIndex
    internal val tariffs: ChargeTariffPack

    /** Day of the file, for the attribution. */
    val date: String?

    init {
        val pack = File(stations).inputStream().use(IrvePack::readGzip)
        check(pack.stations.isNotEmpty()) { "No charger in $stations" }
        index = GridStationIndex(pack.stations)
        date = IrvePack.sourceDate(pack.header)
        this.tariffs = tariffs?.let { path ->
            runCatching {
                GZIPInputStream(File(path).inputStream()).bufferedReader().use(ChargeTariffPack::parse)
            }.getOrNull()
        } ?: ChargeTariffPack.EMPTY
    }

    val count: Int get() = index.size

    /** What stands at or beside a place; null when no charger does. */
    fun at(latitude: Double, longitude: Double, minuteOfWeek: Int): PhoneCharger? =
        ChargerSummary.near(index, latitude, longitude)?.let { PhoneCharger(it, localTime(minuteOfWeek)) }
}

/** Reports of the charge points, downloaded when the driver asks. Made off the main thread. */
class PhoneReports @Throws(Exception::class) constructor(csv: String, points: String, internal val readAtMs: Long) {
    internal val stations: Map<String, StationStatus> =
        GZIPInputStream(File(points).inputStream()).bufferedReader().use(ChargeAvailability::readPoints).let { known ->
            File(csv).bufferedReader().use { ChargeAvailability.parse(it) { point -> known[point] } }
        }

    init {
        check(stations.isNotEmpty()) { "No report in $csv" }
    }

    internal fun mark(along: List<StationOnRoute>, nowMs: Long): List<StationOnRoute> = along.map {
        if (AvailabilityPolicy.outOfService(stations[it.station.id], nowMs)) {
            it.copy(station = it.station.copy(availability = Availability.OUT_OF_SERVICE))
        } else {
            it
        }
    }
}

enum class PhoneReportKind { UNKNOWN, FREE, BUSY, OUT_OF_SERVICE, TOO_OLD, TOO_FAR_AHEAD }

/** What is known of the use of a charger: a report with its time, never a promise. */
class PhoneReport internal constructor(shown: StatusShown, nowMs: Long) {
    val kind: PhoneReportKind = when (shown) {
        is StatusShown.TooOld -> PhoneReportKind.TOO_OLD

        is StatusShown.TooFarAhead -> PhoneReportKind.TOO_FAR_AHEAD

        is StatusShown.Reported -> when (shown.availability) {
            Availability.AVAILABLE -> PhoneReportKind.FREE
            Availability.OCCUPIED -> PhoneReportKind.BUSY
            Availability.OUT_OF_SERVICE -> PhoneReportKind.OUT_OF_SERVICE
            Availability.UNKNOWN -> PhoneReportKind.UNKNOWN
        }

        else -> PhoneReportKind.UNKNOWN
    }
    val timeMs: Long = nowMs - when (shown) {
        is StatusShown.TooOld -> shown.ageMs
        is StatusShown.Reported -> shown.ageMs
        else -> 0L
    }
}

enum class PhoneHoursKind { UNKNOWN, ALWAYS, CLOSED, RANGES }

/** Hours the operator declared for one day: never a proof that the charger is open. */
class PhoneHours private constructor(ranges: List<Pair<Int, Int>>?, always: Boolean) {
    internal constructor(hours: String?, at: LocalTime) : this(ChargerHours.dayRanges(hours, at), ChargerHours.isAlways(hours))

    val text: String? = ranges?.let(OpeningHours::text)
    val kind: PhoneHoursKind = when {
        ranges == null -> PhoneHoursKind.UNKNOWN
        always -> PhoneHoursKind.ALWAYS
        ranges.isEmpty() -> PhoneHoursKind.CLOSED
        text == null -> PhoneHoursKind.ALWAYS
        else -> PhoneHoursKind.RANGES
    }

    internal companion object {
        fun of(ranges: List<Pair<Int, Int>>?) = PhoneHours(ranges, false)
    }
}

/** One charging station, as the open data describes it. */
class PhoneStation internal constructor(station: ChargingStation) {
    val id: String = station.id

    /** Null for a station that only has an identifier. */
    val name: String? = ChargerNames.readable(station)
    val network: String? = ChargerNames.operator(station.network)
    val latitude: Double = station.lat
    val longitude: Double = station.lon

    /** 0 when unknown. */
    val powerKw: Double = station.maxPowerKw.takeIf { it.isFinite() && it > 0 } ?: 0.0
    val points: Int? = station.pointCount
    val cardPayment: Boolean? = station.cardPayment
    val pricing: String? = station.pricing?.trim()?.ifEmpty { null }
    val connectors: List<Connector> = station.connectors.sorted()
}

/** [ChargerSummary.PowerClass]: Swift does not see a type nested in one it is not given. */
enum class PhonePowerClass { NORMAL, FAST, ULTRA_FAST, UNKNOWN }

/** The card of a place where cars charge. The use of the points in real time is not known here. */
class PhoneCharger internal constructor(summary: ChargerSummary, now: LocalTime) {
    val station = PhoneStation(summary.station)
    val isAtPlace: Boolean = summary.isAtPlace
    val meters: Int = metersOf(summary.distanceMeters)
    val powerClass = PhonePowerClass.valueOf(summary.powerClass.name)
    val hours = PhoneHours(summary.station.hours, now)

    /** Null when the open data gives no connector. */
    val fitsVehicle: Boolean? = summary.compatibleWith(VoltVehicle.profile.connectors)
    val others: List<PhoneNeighbour> =
        summary.others.map { PhoneNeighbour(PhoneStation(it.station), metersOf(it.distanceMeters)) }
    private val limits = summary.vehicleLimitsKw(VoltVehicle.profile)

    /** The most the active car takes on a connector of this station; null for one it does not have. */
    fun vehicleLimitKw(connector: Connector): Double? = limits[connector]

    private fun metersOf(meters: Double) = (meters / STEP_M).roundToInt() * STEP_M

    private companion object {
        const val STEP_M = 5
    }
}

class PhoneNeighbour internal constructor(val station: PhoneStation, val meters: Int)

private const val MINUTES_PER_DAY = 24 * 60

/** [minuteOfWeek] from Monday 0:00, in France: the shared code of iOS has no time zone. */
internal fun localTime(minuteOfWeek: Int) =
    LocalTime(minuteOfWeek / MINUTES_PER_DAY + 1, minuteOfWeek % MINUTES_PER_DAY)

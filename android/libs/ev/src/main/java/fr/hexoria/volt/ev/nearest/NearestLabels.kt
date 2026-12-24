package fr.hexoria.volt.ev.nearest

import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.VehicleProfile
import kotlin.math.roundToInt

/** What a nearest-charger line shows: never an identifier as a name, never a power the data cannot back. */
object NearestLabels {
    /** Above this, an open-data power is a unit error (watts written as kW) rather than a real charger. */
    const val MAX_PLAUSIBLE_KW = 400.0

    /**
     * A readable name ([ChargerNames.readable]), else the operator before a « Tohmo/<uuid> » reference with the town,
     * else the town; null when the row names nothing a driver can read.
     */
    fun chargerName(station: ChargingStation): String? {
        // « Freshmile France/DXDFXN »: a reference without digits is not caught by [ChargerNames.readable].
        if (!OPERATOR_REF.matches(station.name.trim())) ChargerNames.readable(station)?.let { return it }
        val town = station.town?.trim()?.ifEmpty { null }?.let(ChargerNames::tidy)
        val head = station.name.substringBefore('/', "").trim()
        val op = ChargerNames.operator(head)
        return when {
            op != null && town != null -> "$op — $town"
            else -> op ?: town
        }
    }

    private val OPERATOR_REF = Regex("^[\\p{L}][\\p{L} .&'-]*/\\S+$")

    /** Under this road distance the car gets there on any level that is not empty. */
    const val NEAR_KM = 1.0

    /** Same floor as [ChargerChoice.around] uses for « within reach ». */
    private const val MIN_ARRIVAL_PERCENT = 5.0

    /**
     * Whether to warn that the level may not be enough to reach [station]: only when [withinReach] is false, and not
     * for a station so near ([NEAR_KM]) that the estimate still leaves charge on arriving.
     */
    fun levelWarning(
        station: ChargingStation,
        lat: Double,
        lon: Double,
        car: ChargerChoice.Car?,
        withinReach: Boolean?,
    ): Boolean {
        if (withinReach != false) return false
        val arrival = ChargerChoice.arrivalPercent(station, lat, lon, car) ?: return true
        if (arrival >= MIN_ARRIVAL_PERCENT) return false
        return !(arrival > 0.0 && ChargerChoice.roadKm(station, lat, lon) <= NEAR_KM)
    }

    /** Power to show: what the station gives ([stationKw]) and, when lower, what the car takes there ([carKw]). */
    data class Power(val stationKw: Int, val carKw: Int?)

    /** Null when the station's power is unknown (0) or not plausible. */
    fun chargerPower(station: ChargingStation, profile: VehicleProfile?): Power? {
        val kw = station.maxPowerKw
        if (kw.isNaN() || kw <= 0.0 || kw > MAX_PLAUSIBLE_KW) return null
        val stationKw = kw.roundToInt().coerceAtLeast(1)
        val car = profile?.let { ChargerChoice.powerKw(station, it).roundToInt() }
        return Power(stationKw, car?.takeIf { it in 1 until stationKw })
    }
}

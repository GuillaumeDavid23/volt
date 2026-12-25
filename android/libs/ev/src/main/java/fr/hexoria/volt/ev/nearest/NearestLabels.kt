package fr.hexoria.volt.ev.nearest

import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.VehicleProfile
import kotlin.math.roundToInt

/** What a nearest-charger line shows: never an identifier as a name, never a power the data cannot back. */
object NearestLabels {
    /** Above this, an open-data power is a unit error (watts written as kW) rather than a real charger. */
    const val MAX_PLAUSIBLE_KW = ChargerChoice.MAX_PLAUSIBLE_KW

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

    /** What a line says of the level on arriving. */
    enum class Reach {
        /** Nothing to say: level unknown, or enough. */
        NONE,

        /** Arrives, but under the 5 % reserve the planner keeps. */
        UNDER_RESERVE,

        /** The estimate does not get there. */
        CANNOT_REACH,
    }

    /**
     * Two messages, not one: under the reserve is not the same as out of reach. A station so near ([NEAR_KM]) that
     * charge remains on arriving gets neither. Without a known level nothing is said.
     */
    fun reach(station: ChargingStation, lat: Double, lon: Double, car: ChargerChoice.Car?): Reach {
        val arrival = ChargerChoice.arrivalPercent(station, lat, lon, car) ?: return Reach.NONE
        return when {
            arrival >= ChargerChoice.MIN_ARRIVAL_PERCENT -> Reach.NONE
            arrival > 0.0 && ChargerChoice.roadKm(station, lat, lon) <= NEAR_KM -> Reach.NONE
            arrival > 0.0 -> Reach.UNDER_RESERVE
            else -> Reach.CANNOT_REACH
        }
    }

    /** A site offering several connector types: its maximum may not be the one of the car's plug. */
    fun mixedSite(station: ChargingStation): Boolean = station.connectors.size > 1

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

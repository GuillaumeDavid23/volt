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
        ChargerNames.readable(station)?.let { return it }
        val town = station.town?.trim()?.ifEmpty { null }?.let(ChargerNames::tidy)
        val head = station.name.substringBefore('/', "").trim()
        val op = ChargerNames.operator(head)
        return when {
            op != null && town != null -> "$op — $town"
            else -> op ?: town
        }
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

package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.Geo
import fr.hexoria.volt.ev.VehicleProfile

/**
 * When the battery reaches no charger along the route, a fast charger near the departure that the car can still
 * reach on a fast (DC) connector, off the route if need be: the one that brings the car closest to the destination.
 * Road distance is taken as the straight line times [ROAD_FACTOR], so the choice stays on the safe side; the route
 * built through it is then planned and checked like any other.
 */
object FirstCharger {
    data class Choice(val station: ChargingStation, val roadKm: Double, val arrivalSocPercent: Double)

    @Suppress("LongParameterList")
    fun pick(
        near: List<ChargingStation>,
        start: Pair<Double, Double>,
        finish: Pair<Double, Double>,
        socPercent: Double,
        profile: VehicleProfile,
        kwhPerKm: Double,
    ): Choice? = near.asSequence()
        .filter {
            it.maxPowerKw >= MIN_KW && it.connectors.any { c -> c != Connector.TYPE2 && c in profile.connectors }
        }
        .map { st ->
            val roadKm = Geo.distanceKm(start.first, start.second, st.lat, st.lon) * ROAD_FACTOR
            Choice(st, roadKm, socPercent - roadKm * kwhPerKm / profile.usableCapacityKwh * PERCENT)
        }
        .filter { it.arrivalSocPercent >= MIN_ARRIVAL_PERCENT }
        .minWithOrNull(
            compareBy<Choice> { Geo.distanceKm(it.station.lat, it.station.lon, finish.first, finish.second).toInt() }
                .thenByDescending { it.station.maxPowerKw },
        )

    /** Radius to look in: what 30 % of a battery covers is far beyond any low-battery case. */
    const val SEARCH_RADIUS_KM = 60.0
    private const val ROAD_FACTOR = 1.35
    private const val MIN_KW = 50.0
    private const val MIN_ARRIVAL_PERCENT = 6.0
    private const val PERCENT = 100.0
}

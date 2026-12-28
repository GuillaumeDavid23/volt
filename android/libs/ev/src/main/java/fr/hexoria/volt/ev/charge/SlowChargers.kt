package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.ChargingStationProvider
import fr.hexoria.volt.ev.Geo
import kotlin.math.roundToInt

/**
 * The chargers a driver may hide ([ChargeChoicePrefs.hideSlow]): under [LIMIT_KW], on what the station gives and not on
 * what the car takes. An unknown power is never called slow. They come back when no faster one can be reached.
 */
object SlowChargers {
    const val LIMIT_KW = 22

    /** The open data and the map rarely place a station at the same point. */
    private const val SAME_PLACE_KM = 0.06

    fun isSlow(station: ChargingStation): Boolean =
        station.maxPowerKw.let { it.isFinite() && it > 0 && it.roundToInt() < LIMIT_KW }

    /** True when every station known at a charger of the map is slow; false when none is known there. */
    fun isSlowPlace(provider: ChargingStationProvider, lat: Double, lon: Double): Boolean {
        val there = provider.stationsNear(lat, lon, SAME_PLACE_KM)
            .filter { Geo.distanceKm(lat, lon, it.lat, it.lon) <= SAME_PLACE_KM }
        return there.isNotEmpty() && there.all(::isSlow)
    }
}

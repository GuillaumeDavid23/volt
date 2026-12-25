package fr.hexoria.volt.ev.nearest

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.fuel.FuelCode
import fr.hexoria.volt.ev.fuel.FuelPrice
import fr.hexoria.volt.ev.fuel.FuelPrices
import fr.hexoria.volt.ev.fuel.FuelStation
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.refuel.FuelNeed
import fr.hexoria.volt.ev.refuel.RefuelAdvisor
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Where the car goes: its GPS bearing (0 = north, clockwise) and speed. */
data class Heading(val bearingDeg: Double, val speedKmh: Double)

/**
 * One of the nearest stops offered at a touch. [ahead] is null when the car is not moving: nothing is in front then.
 * [distanceKm] is a straight line, never a road distance.
 */
data class NearStop<T>(val stop: T, val distanceKm: Double, val ahead: Boolean?)

/**
 * The few nearest chargers or fuel stations, for a quick « la plus proche » (docs/volt/places/NEAREST_STOP.md).
 * Standing, the nearest first. Moving, the ones in front first, so that a station just passed does not come before
 * one a little further on the way; one behind is offered only when there are not enough in front.
 */
object NearestStops {
    /** Below this, the GPS bearing means little and the car may turn anywhere. */
    const val MOVING_KMH = 15.0

    /** Within this of the heading, a stop is in front. */
    const val AHEAD_DEG = 90.0

    /** So close that it is where the car is, in front or not. */
    const val HERE_KM = 0.15

    /** Two entries this close are one place (two sources, or two charge points of one site). */
    const val SAME_PLACE_KM = 0.03

    const val COUNT = 3

    @JvmStatic
    @JvmOverloads
    @Suppress("LongParameterList")
    fun <T> pick(
        candidates: List<T>,
        lat: Double,
        lon: Double,
        heading: Heading?,
        count: Int = COUNT,
        at: (T) -> Pair<Double, Double>,
    ): List<NearStop<T>> {
        val moving = heading != null && heading.speedKmh >= MOVING_KMH && heading.bearingDeg.isFinite()
        val near = candidates.map { c ->
            val (cLat, cLon) = at(c)
            val d = distanceKm(lat, lon, cLat, cLon)
            val ahead = if (!moving) {
                null
            } else {
                d <= HERE_KM || angleDeg(bearingDeg(lat, lon, cLat, cLon), heading!!.bearingDeg) <= AHEAD_DEG
            }
            Triple(NearStop(c, d, ahead), cLat, cLon)
        }.sortedWith(compareBy({ it.first.ahead == false }, { it.first.distanceKm }))
        val out = ArrayList<Triple<NearStop<T>, Double, Double>>()
        for (n in near) {
            if (out.size >= count) break
            if (out.none { distanceKm(it.second, it.third, n.second, n.third) < SAME_PLACE_KM }) out += n
        }
        return out.map { it.first }
    }

    /** [pick] for chargers already kept for the vehicle (connector, reach: the energy rules). */
    @JvmStatic
    @JvmOverloads
    fun chargers(
        stations: List<ChargingStation>,
        lat: Double,
        lon: Double,
        heading: Heading?,
        count: Int = COUNT,
    ): List<NearStop<ChargingStation>> = pick(stations, lat, lon, heading, count) { it.lat to it.lon }

    /** A fuel station with the price of the fuel it would fill the car with, null when the file gives none. */
    data class FuelChoice(val station: FuelStation, val code: FuelCode, val price: FuelPrice?)

    /**
     * The fuel stations within [radiusKm] that sell a fuel [fuel] runs on and are not out of it, nearest first as in
     * [pick]. The car's own fuel is preferred for the price shown; another accepted one only when it is all there is.
     */
    @JvmStatic
    @JvmOverloads
    @Suppress("LongParameterList")
    fun fuel(
        prices: FuelPrices,
        fuel: FuelType,
        lat: Double,
        lon: Double,
        heading: Heading?,
        radiusKm: Double = FUEL_RADIUS_KM,
        count: Int = COUNT,
    ): List<NearStop<FuelChoice>> {
        val codes = accepted(fuel)
        val choices = prices.stationsNear(lat, lon, radiusKm, codes.toSet()).mapNotNull { s ->
            val code = codes.firstOrNull { it in s.prices && !s.isOutOf(it) } ?: return@mapNotNull null
            FuelChoice(s, code, s.prices[code])
        }
        return pick(choices, lat, lon, heading, count) { it.station.lat to it.station.lon }
    }

    /** The fuels a car on [fuel] takes in normal use, its own first. */
    @JvmStatic
    fun accepted(fuel: FuelType): List<FuelCode> = RefuelAdvisor.accepted(
        RefuelAdvisor.Request(fuel, FuelNeed.COMFORT, rangeKm = 0.0, liters = 0.0, l100km = 0.0, secondsPerEuro = 0.0),
    ).map { FuelCode.of(it) }.distinct()

    const val FUEL_RADIUS_KM = 25.0

    private const val EARTH_RADIUS_KM = 6371.0088
    private const val FULL_TURN = 360.0
    private const val HALF_TURN = 180.0

    internal fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_KM * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    internal fun bearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + FULL_TURN) % FULL_TURN
    }

    /** The angle between two bearings, 0 to 180. */
    internal fun angleDeg(a: Double, b: Double): Double {
        val d = abs(((a - b) % FULL_TURN + FULL_TURN) % FULL_TURN)
        return if (d > HALF_TURN) FULL_TURN - d else d
    }
}

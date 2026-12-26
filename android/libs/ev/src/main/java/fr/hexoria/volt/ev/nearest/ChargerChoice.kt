package fr.hexoria.volt.ev.nearest

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.ChargingStationProvider
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.Geo
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.ChargerHours
import fr.hexoria.volt.ev.refuel.LocalTime
import kotlin.math.min

/**
 * Chargers worth proposing around the car, without a route nor a network: the car can plug in and, when its level is
 * known, get there. The order is left to the caller. Road distance is the straight line times [ROAD_FACTOR], an
 * estimate; the access by road is not checked and nothing is known of the availability.
 */
object ChargerChoice {
    /**
     * @param percent the battery level, null when it is not known: nothing is then said of the reach.
     * @param kwhPerKm expected consumption.
     */
    data class Car(val profile: VehicleProfile, val percent: Double?, val kwhPerKm: Double)

    /**
     * @param withinReach false when the level is too low to count on any of them ([stations] are then the nearest ones
     * all the same, to be shown with that warning), null when the level is not known.
     */
    data class Candidates(val stations: List<ChargingStation>, val withinReach: Boolean?)

    /**
     * @param car null when no vehicle was chosen: any charger is then a candidate, and none is said compatible.
     * @param fastFirst true for the planner's « recommended » set (fast chargers, a slow one only when much nearer);
     * false for the nearest chargers by distance, a slow one at 300 m included.
     * @param now to leave out those declared closed when the car gets there; null keeps them all.
     */
    @Suppress("LongParameterList") // the last two have defaults
    fun around(
        provider: ChargingStationProvider,
        lat: Double,
        lon: Double,
        car: Car?,
        fastFirst: Boolean = true,
        now: LocalTime? = null,
    ): Candidates {
        var usable = emptyList<ChargingStation>()
        var reached = emptyList<ChargingStation>()
        for (radiusKm in RADII_KM) {
            usable = provider.stationsNear(lat, lon, radiusKm).filter {
                it.availability != Availability.OUT_OF_SERVICE && it.maxPowerKw <= MAX_PLAUSIBLE_KW &&
                    powerKw(it, car?.profile) >= MIN_KW && !closedThen(it, lat, lon, now)
            }
            reached =
                usable.filter { st -> arrivalPercent(st, lat, lon, car)?.let { it >= MIN_ARRIVAL_PERCENT } ?: true }
            val enough = if (fastFirst) reached.count { powerKw(it, car?.profile) >= FAST_KW } else reached.size
            if (enough >= ENOUGH) break
        }
        val levelKnown = levelOf(car) != null
        if (reached.isEmpty() && usable.isNotEmpty()) return Candidates(onePerSite(usable, car), withinReach = false)
        val sites = onePerSite(reached, car)
        return Candidates(if (fastFirst) preferFast(sites, lat, lon, car) else sites, if (levelKnown) true else null)
    }

    /** Most the car can take at [station], 0 without a common connector. Without a car, what the station gives. */
    fun powerKw(station: ChargingStation, profile: VehicleProfile?): Double {
        if (profile == null) return station.maxPowerKw
        val common = station.connectors intersect profile.connectors
        return when {
            common.isEmpty() -> 0.0
            common.any { it != Connector.TYPE2 } -> min(station.maxPowerKw, profile.dcCurve.peakKw)
            else -> min(station.maxPowerKw, profile.maxAcKw)
        }
    }

    /** Estimated level on arriving, under 0 when the battery falls short; null when the present level is not known. */
    fun arrivalPercent(station: ChargingStation, lat: Double, lon: Double, car: Car?): Double? {
        val level = levelOf(car) ?: return null
        val used = roadKm(station, lat, lon) * car!!.kwhPerKm / car.profile.usableCapacityKwh * PERCENT
        return level - used
    }

    private fun closedThen(station: ChargingStation, lat: Double, lon: Double, now: LocalTime?): Boolean {
        val there = now?.plusSeconds(roadKm(station, lat, lon) / TOWN_KMH * S_PER_H) ?: return false
        return ChargerHours.isOpen(station.hours, there) == false
    }

    fun roadKm(station: ChargingStation, lat: Double, lon: Double): Double =
        Geo.distanceKm(lat, lon, station.lat, station.lon) * ROAD_FACTOR

    /** The battery alone does not say how far a plug-in hybrid goes. */
    private fun levelOf(car: Car?): Double? = car?.percent?.takeUnless { car.profile.plugInHybrid }

    /** Several stations on one car park are one choice: the most powerful for the car. */
    private fun onePerSite(stations: List<ChargingStation>, car: Car?): List<ChargingStation> {
        val kept = ArrayList<ChargingStation>()
        for (st in stations.sortedByDescending { powerKw(it, car?.profile) }) {
            if (kept.none { Geo.distanceKm(it.lat, it.lon, st.lat, st.lon) < SITE_KM }) kept += st
        }
        return kept
    }

    /**
     * Town centres are full of slow points: with enough fast ones, only the nearest slow one stays, and only when it
     * saves [SLOW_SAVES_KM] on all of them. A car that takes no fast charge keeps them all.
     */
    private fun preferFast(
        stations: List<ChargingStation>,
        lat: Double,
        lon: Double,
        car: Car?,
    ): List<ChargingStation> {
        val (fast, slow) = stations.partition { powerKw(it, car?.profile) >= FAST_KW }
        if (fast.size < CHOICES) return stations
        val nearestFastKm = fast.minOf { roadKm(it, lat, lon) }
        val nearestSlow = slow.minByOrNull { roadKm(it, lat, lon) }
            ?.takeIf { roadKm(it, lat, lon) + SLOW_SAVES_KM < nearestFastKm }
        return fast + listOfNotNull(nearestSlow)
    }

    const val CHOICES = 3
    const val FAST_KW = 50.0

    /** Under it, a household socket. */
    private const val MIN_KW = 3.0

    /** Above it the open data wrote watts as kW: such a row is left out, not only unlabelled. */
    const val MAX_PLAUSIBLE_KW = 400.0
    private const val ROAD_FACTOR = 1.35
    private const val TOWN_KMH = 40.0
    private const val S_PER_H = 3600.0
    const val MIN_ARRIVAL_PERCENT = 5.0

    /** Leaves the caller a choice ahead of a car on the move. */
    private const val ENOUGH = 9
    private const val SLOW_SAVES_KM = 2.0
    private const val SITE_KM = 0.15
    private const val PERCENT = 100.0
    private val RADII_KM = listOf(10.0, 30.0, 60.0)
}

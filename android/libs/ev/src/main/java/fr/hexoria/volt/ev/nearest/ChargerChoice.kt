package fr.hexoria.volt.ev.nearest

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargerSummary.PowerClass
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.ChargingStationProvider
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.Geo
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.ChargerHours
import fr.hexoria.volt.ev.charge.SlowChargers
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
     * @param powers the kinds of charge wanted, none for all: the others only when none of these can be reached.
     * @param hideSlow the driver wants no slow charger while a faster one can be reached ([SlowChargers]).
     */
    data class Car(
        val profile: VehicleProfile,
        val percent: Double?,
        val kwhPerKm: Double,
        val hideSlow: Boolean = false,
        val powers: Set<PowerClass> = emptySet(),
    )

    /**
     * @param withinReach false when the level is too low to count on any of them ([stations] are then the nearest ones
     * all the same, to be shown with that warning), null when the level is not known.
     * @param slowBack slow chargers the driver hides are there all the same: no faster one can be reached.
     */
    data class Candidates(
        val stations: List<ChargingStation>,
        val withinReach: Boolean?,
        val slowBack: Boolean = false,
    )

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
            usable = provider.stationsNear(lat, lon, radiusKm)
                .filter { serves(it, car) && !closedThen(it, lat, lon, now) }
            reached =
                usable.filter { st -> arrivalPercent(st, lat, lon, car)?.let { it >= MIN_ARRIVAL_PERCENT } ?: true }
            // The kind of charge wanted is looked for further away before anything else is proposed.
            val shown = wanted(ofPower(reached, car), car)
            val enough = if (fastFirst) shown.count { powerKw(it, car?.profile) >= FAST_KW } else shown.size
            if (enough >= ENOUGH) break
        }
        val levelKnown = levelOf(car) != null
        reached = ofPower(reached, car).ifEmpty { reached }
        if (reached.isEmpty() && usable.isNotEmpty()) {
            return Candidates(onePerSite(usable, car), withinReach = false, wanted(usable, car).size < usable.size)
        }
        val faster = wanted(reached, car)
        val slowBack = faster.isEmpty() && reached.isNotEmpty()
        val sites = onePerSite(confirmedFirst(if (slowBack) reached else faster, car), car)
        val chosen = if (fastFirst) preferFast(sites, lat, lon, car) else sites
        return Candidates(chosen, if (levelKnown) true else null, slowBack)
    }

    /**
     * Chargers to confirm ([ChargingStation.toConfirm]) come after the confirmed ones: left out when [CHOICES]
     * confirmed ones are there, except the fast ones when no confirmed charger is fast.
     */
    internal fun confirmedFirst(stations: List<ChargingStation>, car: Car?): List<ChargingStation> {
        val (doubtful, sure) = stations.partition { it.toConfirm }
        if (doubtful.isEmpty() || sure.size < CHOICES) return stations
        if (sure.any { powerKw(it, car?.profile) >= FAST_KW }) return sure
        return stations.filter { !it.toConfirm || powerKw(it, car?.profile) >= FAST_KW }
    }

    private fun serves(station: ChargingStation, car: Car?): Boolean =
        station.availability != Availability.OUT_OF_SERVICE && station.maxPowerKw <= MAX_PLAUSIBLE_KW &&
            powerKw(station, car?.profile) >= MIN_KW

    private fun ofPower(stations: List<ChargingStation>, car: Car?): List<ChargingStation> =
        if (car == null || car.powers.isEmpty()) {
            stations
        } else {
            stations.filter { PowerClass.of(it.powerForKw(car.profile)) in car.powers }
        }

    private fun wanted(stations: List<ChargingStation>, car: Car?): List<ChargingStation> =
        if (car?.hideSlow == true) stations.filterNot(SlowChargers::isSlow) else stations

    /**
     * The level is low enough for the hidden slow chargers to matter, and no faster one is within reach: a list made
     * from other data (the map's own chargers) must then show them too. Reads the catalogue only for a low level.
     */
    fun needsSlow(provider: ChargingStationProvider, lat: Double, lon: Double, car: Car): Boolean {
        val farthest = RADII_KM.last() * ROAD_FACTOR * car.kwhPerKm / car.profile.usableCapacityKwh * PERCENT
        val level = levelOf(car) ?: return false
        if (level - farthest >= MIN_ARRIVAL_PERCENT) return false
        val found = around(provider, lat, lon, car.copy(hideSlow = true), fastFirst = false)
        return found.slowBack || found.withinReach == false
    }

    /** Most the car can take at [station], 0 without a common connector. Without a car, what the station gives. */
    fun powerKw(station: ChargingStation, profile: VehicleProfile?): Double {
        if (profile == null) return station.maxPowerKw
        return min(station.powerForKw(profile), profile.dcCurve.peakKw)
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

    /** Several stations on one car park are one choice: the most powerful for the car, a confirmed one first. */
    private fun onePerSite(stations: List<ChargingStation>, car: Car?): List<ChargingStation> {
        val kept = ArrayList<ChargingStation>()
        val order = compareBy<ChargingStation> { it.toConfirm }.thenByDescending { powerKw(it, car?.profile) }
        for (st in stations.sortedWith(order)) {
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

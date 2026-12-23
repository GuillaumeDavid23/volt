package fr.hexoria.volt.ev.cost

import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.toll.TollEngine
import fr.hexoria.volt.ev.toll.TollEstimate

/**
 * Indicative prices that fill the tariffs the driver has not given, so a first trip already shows an order of
 * magnitude. Always [Provenance.ESTIMATED] with their source and date; the driver's own price always wins. No fuel
 * default: pump prices vary too much by station and week to make one up.
 */
object TariffDefaults {
    /** 1 August 2026, when the home price below took effect. */
    const val AS_OF_MS = 1_785_535_200_000L

    val HOME = Sourced(
        0.2001,
        Provenance.ESTIMATED,
        "Tarif Bleu EDF option Base 6 kVA TTC au 1er août 2026 (CRE, délibération 2026-147)",
        AS_OF_MS,
    )
    val PUBLIC_AC = Sourced(
        0.30,
        Provenance.ESTIMATED,
        "Ordre de grandeur des bornes AC 22 kW en France, 0,20 à 0,35 €/kWh (Electroverse, avril 2026)",
        AS_OF_MS,
    )
    val PUBLIC_DC = Sourced(
        0.60,
        Provenance.ESTIMATED,
        "Ordre de grandeur des bornes rapides en France, 0,50 à 0,79 €/kWh (Electroverse, avril 2026)",
        AS_OF_MS,
    )

    /**
     * A price as the driver left it in the form prefilled with [shown]: emptied = unknown; untouched = [original]
     * (an indicative value stays a default, not something the driver typed); changed = [Provenance.MANUAL].
     */
    @JvmStatic
    fun typed(original: Sourced<Double>?, shown: Sourced<Double>?, typed: Double?, nowMs: Long): Sourced<Double>? =
        when {
            typed == null || typed < 0 -> null
            shown != null && kotlin.math.abs(typed - shown.value) < SAME_PRICE -> original
            else -> Sourced(typed, Provenance.MANUAL, asOfMs = nowMs)
        }

    private const val SAME_PRICE = 1e-6

    /** [tariffs] with each missing electricity price replaced by its indicative value. */
    @JvmStatic
    fun filled(tariffs: EnergyTariffs): EnergyTariffs = tariffs.copy(
        homeEurPerKwh = tariffs.homeEurPerKwh ?: HOME,
        publicAcEurPerKwh = tariffs.publicAcEurPerKwh ?: PUBLIC_AC,
        publicDcEurPerKwh = tariffs.publicDcEurPerKwh ?: PUBLIC_DC,
    )
}

/** What the map says about a route: length, time (driving), tolled length (null when the map does not say). */
data class RouteFacts(val distanceKm: Double, val totalTimeS: Double, val tolledKm: Double?)

/**
 * Cost of one route as the planning panel shows it: energy the trip uses, plus tolls. Built from what the app knows
 * without network: the route's length and time, its tolled length from the map, the energy model and the planned
 * charging stops. Tolls are never priced from the length alone: a tolled route without a matched tariff is
 * [TollEstimate.Unknown] (A3-6 is the matcher).
 */
object RouteCostQuote {
    /**
     * @param consumedKwh energy the energy model gives for the whole route.
     * @param startKwh energy in the battery at departure; null when unknown, then the trip is taken as covered by
     * the departure energy (valued at the home price) unless stops are planned.
     */
    @JvmStatic
    fun electric(
        consumedKwh: Double,
        startKwh: Double?,
        stops: List<ChargeStopEnergy>,
        tariffs: EnergyTariffs,
        route: RouteFacts,
    ): RouteCost {
        val start = startKwh ?: consumedKwh
        val trip = TripCostEngine.electric(start, consumedKwh, stops, tariffs)
        return RouteCost(
            totalTimeS = route.totalTimeS,
            energy = trip.energyUsed,
            toll = toll(route.tolledKm),
            chargingStops = stops.size,
            chargingTimeS = stops.sumOf { it.durationMin } * SECONDS_PER_MIN,
        )
    }

    /** Null when the vehicle's fuel consumption is unknown: then there is no cost to show, not a zero one. */
    @JvmStatic
    fun fuel(route: RouteFacts, liters100km: Sourced<Double>?, tariffs: EnergyTariffs): RouteCost? {
        val trip = TripCostEngine.fuel(route.distanceKm, liters100km, tariffs) ?: return null
        return RouteCost(totalTimeS = route.totalTimeS, energy = trip.energyUsed, toll = toll(route.tolledKm))
    }

    /** A plug-in hybrid: [energy] is what [fr.hexoria.volt.ev.energy.TripEnergyPlanner] gives, both energies in it. */
    @JvmStatic
    fun plugIn(route: RouteFacts, energy: Money) =
        RouteCost(totalTimeS = route.totalTimeS, energy = energy, toll = toll(route.tolledKm))

    @JvmStatic
    fun toll(tolledKm: Double?): TollEstimate =
        TollEngine(emptyList()).estimate(tolledKm?.let { it > MIN_TOLLED_KM }, emptyList(), null, 0L)

    /** Below this, a "tolled" length is a map artefact (a toll plaza approach), not a tolled stretch. */
    private const val MIN_TOLLED_KM = 0.2
    private const val SECONDS_PER_MIN = 60.0
}

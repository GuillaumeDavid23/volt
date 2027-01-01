package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.toll.TollEstimate
import fr.hexoria.volt.ev.trip.EnergyStatus
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptionId

/**
 * One route as the planner compares it: the [TripOption] every screen already reads (identity, times, stops, levels),
 * with the roads and the money it lacks. Nothing here is copied from another route: an id, a geometry, its stops and
 * its costs go together.
 *
 * @param roads null when the map did not say what the route drives on.
 * @param consumedKwh energy of the route for an electric car, null for the others.
 * @param liters fuel of the route for a car that burns some.
 * @param trafficLostS time lost in the traffic known now and counted in the driving time; null when no source covers
 * the route, which is not « no traffic jam ».
 */
data class RouteFigures(
    val option: TripOption,
    val money: TripMoney,
    val roads: RoadFigures? = null,
    val consumedKwh: Double? = null,
    val liters: Double? = null,
    val trafficLostS: Double? = null,
) {
    val id: TripOptionId get() = option.id
    val totalS: Double get() = option.totalS
    val stopCount: Int get() = option.stopCount
    val distanceKm: Double get() = option.distanceKm

    /** Kept by the reserves of the driver: the only routes ever recommended. */
    val feasible: Boolean get() = option.comparable

    /** Null when the map did not say: a route that may be tolled is not toll-free. */
    val tolled: Boolean?
        get() = when (val t = option.toll) {
            TollInfo.None -> false
            TollInfo.Unknown -> null
            is TollInfo.Tolled -> t.tolledKm > TOLL_NOISE_KM
        }

    /** How far these figures can be trusted, the weakest part first. */
    val confidence: Confidence
        get() = when {
            tolled == null || option.energy == EnergyStatus.NotKept -> Confidence.LOW
            money.total is Money.Unknown -> Confidence.PARTIAL
            !option.checked -> Confidence.ESTIMATED
            else -> Confidence.CHECKED
        }

    companion object {
        /** Under this a tolled length is a map artefact ([fr.hexoria.volt.ev.cost.RouteCostQuote]). */
        const val TOLL_NOISE_KM = 0.2

        /** The toll of [option], known free only when the map says so. */
        fun tollOf(option: TripOption): TollEstimate = when (option.toll) {
            TollInfo.None -> TollEstimate.NoToll
            else -> option.tollPrice ?: TollEstimate.fromMap(null)
        }
    }
}

enum class Confidence {
    /** Built through its stops and checked leg by leg. */
    CHECKED,

    /** Planned on the route without its stops: the detours are not driven yet. */
    ESTIMATED,

    /** A price is missing: no total. */
    PARTIAL,

    /** The map does not say what the route is, or it could not be kept once built. */
    LOW,
}

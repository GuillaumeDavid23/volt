package fr.hexoria.volt.ev.routing

import fr.hexoria.volt.ev.ArrivalEstimate
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.TripConditions

/**
 * Navigation profiles of the routing engine. [settingsValue] is the value the C++ engine reads under
 * [SETTINGS_KEY] (libs/routing/volt_weighting.hpp): keep both lists in sync.
 */
enum class NavigationProfile(val settingsValue: String) {
    INTELLIGENT("intelligent"),
    ECONOMIC("economic"),
    FAST("fast"),
    COMFORT("comfort"),
    ;

    companion object {
        const val SETTINGS_KEY = "VoltNavigationProfile"

        /** Historical engine until the other profiles are validated on the road (Alpha 2 plan, A2-7). */
        val DEFAULT = FAST

        /** Profiles offered behind the experimental routing switch, in display order. */
        val EXPERIMENTAL = listOf(INTELLIGENT, COMFORT, ECONOMIC)

        @JvmStatic
        fun fromSettings(value: String?): NavigationProfile {
            val profile = entries.firstOrNull { it.settingsValue == value }
            return profile ?: DEFAULT
        }
    }
}

/** Why the engine shows a route. Mirrors routing::volt::ChoiceReason. */
enum class RouteReason {
    BEST_WITHOUT_TOLL,
    DIFFERENT_WITHOUT_TOLL,
    TOLL_FASTER,
    TOLL_MORE_COMFORTABLE,
    BEST_WITH_TOLL,
}

/**
 * Toll information. The OSM data says whether a road is tolled, never the price: [Unknown] means the map
 * has no toll tag information worth trusting, [None] that the route has no tolled road in the data.
 */
sealed interface TollInfo {
    data object None : TollInfo

    data class Tolled(val tolledKm: Double, val priceEur: Double? = null) : TollInfo

    data object Unknown : TollInfo
}

/**
 * Traffic on a route. [NoData] is not free flow: the UI must say that traffic is unknown.
 */
sealed interface TrafficInfo {
    data object NoData : TrafficInfo

    /** [delayS] versus the traffic-free ETA, from observations at most [ageS] old. */
    data class Observed(val delayS: Double, val ageS: Long, val coverage: Double) : TrafficInfo
}

/**
 * One route as the route screen, Android Auto and the charge planner show it: the single source of truth for
 * all three. Every figure comes from the engine or a model and says so; nothing is filled with a guess.
 *
 * @param etaS real time estimate from the engine (never a selection penalty).
 * @param energyKwh model estimate for this route, null when the model could not run.
 * @param arrival battery estimate at the destination, null when the battery level is unknown.
 */
data class RouteOption(
    val reason: RouteReason,
    val etaS: Double,
    val distanceM: Double,
    val toll: TollInfo,
    val traffic: TrafficInfo,
    val energyKwh: Double?,
    val arrival: ArrivalEstimate?,
) {
    /** Energy per km, null when unknown or the route is empty. */
    val whPerKm: Double? get() = energyKwh?.takeIf { distanceM > 0 }?.let { it * 1e6 / distanceM }

    companion object {
        /**
         * Builds the option from the engine's route profile and the current battery, if any.
         *
         * @param segments speed profile of the route (distance and real ETA speed per stretch).
         * @param socPercent current state of charge, null when unknown: then no arrival estimate is given.
         */
        @Suppress("LongParameterList")
        fun of(
            reason: RouteReason,
            etaS: Double,
            distanceM: Double,
            toll: TollInfo,
            traffic: TrafficInfo,
            segments: List<RouteSegment>,
            estimator: EnergyConsumptionEstimator,
            usableCapacityKwh: Double,
            socPercent: Double?,
            simulated: Boolean,
            conditions: TripConditions = TripConditions(),
        ): RouteOption {
            val kwh = segments.takeIf { it.isNotEmpty() }?.let { estimator.routeKwh(it, conditions) }
            val arrival = if (kwh != null && socPercent != null && usableCapacityKwh > 0) {
                ArrivalEstimate.of(socPercent - kwh / usableCapacityKwh * 100.0, socPercent, simulated)
            } else {
                null
            }
            return RouteOption(reason, etaS, distanceM, toll, traffic, kwh, arrival)
        }
    }
}

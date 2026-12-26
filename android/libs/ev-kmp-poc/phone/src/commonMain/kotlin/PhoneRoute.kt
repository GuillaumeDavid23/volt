package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.trip.EnergyStatus
import fr.hexoria.volt.ev.trip.RouteWay
import fr.hexoria.volt.ev.trip.TripComparison
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripSheet
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** What sets a route apart; [SHOWN] and [OTHER] when nothing does. */
enum class PhoneRouteTag { FASTEST, FASTEST_NO_TOLL, NO_TOLL, CHEAPEST, FEWEST_STOPS, TOLL, SHOWN, OTHER }

enum class PhoneRouteMotorway { UNKNOWN, NONE, MOSTLY }

enum class PhoneRouteToll { UNKNOWN, NONE, TOLLED }

/** Whether the energy goes to the end of a route with the reserves of the driver. */
enum class PhoneRouteEnergy { KEPT, BELOW_AT_ARRIVAL, BELOW_AT_CHARGER, UNREACHABLE, NOT_KEPT }

/**
 * What a route changes to the one shown, each figure null when it does not matter. A positive figure is more than the
 * route shown: longer, dearer, one more charge.
 */
class PhoneRouteChange internal constructor(c: TripComparison, mine: TripOption, shown: TripOption, tag: TripSheet.Tag?) {
    val minutes: Int? = (-c.minutesSaved).takeIf { c.timeMatters }

    /** Null when the title of the route already says it. */
    val addsToll: Boolean? = when (c.toll) {
        TripComparison.TollChange.ADDS_TOLL -> true
        TripComparison.TollChange.AVOIDS_TOLL -> false
        else -> null
    }.takeUnless { tag in TOLL_TAGS }
    val euros: Double? = c.energyEurMore?.takeIf { c.costMatters }
    val charges: Int? = c.extraStops.takeIf { it != 0 }
    val km: Int? = (mine.distanceKm - shown.distanceKm).roundToInt()
        .takeIf { abs(it) >= max(MIN_KM, shown.distanceKm * MIN_KM_SHARE) }
    val arrivalPoints: Int? = percent(mine)?.let { a -> percent(shown)?.let { a - it } }?.takeIf { abs(it) >= MIN_POINTS }

    private companion object {
        /** Differences too small to choose a route by: the ones of Android. */
        const val MIN_KM = 3.0
        const val MIN_KM_SHARE = 0.1
        const val MIN_POINTS = 5
        val TOLL_TAGS = setOf(TripSheet.Tag.FASTEST_NO_TOLL, TripSheet.Tag.NO_TOLL, TripSheet.Tag.TOLL)
    }
}

/** One of the routes the router proposes for the trip, its charges counted. */
class PhoneRoute internal constructor(
    internal val card: TripSheet.RouteCard,
    shown: TripOption,
    /** A, B, C… in the order of the router. */
    val letter: String,
) {
    internal val option: TripOption = card.option
    val id: String = "${option.id.generation}/${option.variant}"
    val isShown: Boolean = option.id == shown.id
    val tag: PhoneRouteTag = card.tag?.let { PhoneRouteTag.valueOf(it.name) }
        ?: if (isShown) PhoneRouteTag.SHOWN else PhoneRouteTag.OTHER

    /** Two roads at most, the ones the driver recognises the route by. */
    val roads: List<String> = card.roads
    val motorway: PhoneRouteMotorway = when (card.motorway) {
        RouteWay.Motorway.NONE -> PhoneRouteMotorway.NONE
        RouteWay.Motorway.MOSTLY -> PhoneRouteMotorway.MOSTLY
        null -> PhoneRouteMotorway.UNKNOWN
    }

    /** The drive and the charges. */
    val totalS: Double = option.totalS
    val chargeS: Double = option.chargeS
    val charges: Int = option.stopCount
    val km: Int = option.distanceKm.roundToInt()

    /** Null for a car without a battery to plan with. */
    val arrivalPercent: Int? = percent(option)

    /** False for figures worked out before the router built the route through its chargers. */
    val isChecked: Boolean = option.checked
    val hasChargesToPlan: Boolean = !(option.checked && charges == 0 && option.arrivalSocPercent == null)

    /** Null when a price is missing. */
    val euros: Double? = (option.energyCost as? Money.Known)?.eur
    val toll: PhoneRouteToll = when (option.toll) {
        TollInfo.None -> PhoneRouteToll.NONE
        TollInfo.Unknown -> PhoneRouteToll.UNKNOWN
        is TollInfo.Tolled -> PhoneRouteToll.TOLLED
    }
    private val below = option.energy as? EnergyStatus.BelowReserve
    val energy: PhoneRouteEnergy = when {
        below != null -> if (below.atCharger) PhoneRouteEnergy.BELOW_AT_CHARGER else PhoneRouteEnergy.BELOW_AT_ARRIVAL
        option.energy == EnergyStatus.NotKept -> PhoneRouteEnergy.NOT_KEPT
        !option.feasible || option.energy == EnergyStatus.Unreachable -> PhoneRouteEnergy.UNREACHABLE
        else -> PhoneRouteEnergy.KEPT
    }

    /** The level under the reserve, and this reserve, when [energy] says so. */
    val belowPercent: Int = below?.arrivalPercent?.roundToInt()?.coerceAtLeast(0) ?: 0
    val reservePercent: Int = below?.reservePercent?.roundToInt() ?: 0

    /** Null for the route shown, and while its own figures are not known. */
    val change: PhoneRouteChange? = card.vsShown?.let { PhoneRouteChange(it, option, shown, card.tag) }
}

private fun percent(option: TripOption): Int? = option.arrivalSocPercent?.roundToInt()?.coerceAtLeast(0)

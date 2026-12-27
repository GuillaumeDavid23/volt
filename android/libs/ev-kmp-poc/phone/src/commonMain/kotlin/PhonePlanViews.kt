package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.TopUpChoice
import fr.hexoria.volt.ev.charge.ChargePricing
import fr.hexoria.volt.ev.charge.PriceOrigin
import fr.hexoria.volt.ev.charge.Networks
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.trip.FirstCharger
import fr.hexoria.volt.ev.trip.StopReplacement
import kotlin.math.roundToInt

// What the screens read of a trip with charges: figures and states only, the app words them.

/** Where the preparation of the trip is. Only [NONE], [READY] and the last ones let the guidance start. */
enum class PhonePlanState {
    /** Nothing to plan: another car than an electric one, another way to travel, or no route. */
    NONE,
    ROUTING,

    /** The level of the battery must be given first. */
    ASKS_LEVEL,
    LOADING_CHARGERS,
    CHECKING,

    /** The battery does not cover the trip: chargers are searched. */
    SEARCHING,

    /** The router goes through the chargers. */
    FINALIZING,
    READY,
    UNREACHABLE,
    NO_CHARGERS,
    ROUTE_FAILED,
}

enum class PhoneCostKind { UNKNOWN, PUBLISHED, PUBLISHED_WITH_FEES, INDICATIVE, ESTIMATED }

/** A charge of the plan. */
class PhoneStop internal constructor(
    stop: ChargeStop,
    /** Kilometres from the start, on the route shown. */
    val km: Int,
    /** Level on arrival, and the one to leave with. */
    val arrivalPercent: Int,
    val departurePercent: Int,
    val chargeS: Double,
    usableKwh: Double,
    fallbackEurPerKwh: Double?,
    val report: PhoneReport,
    /** Time from the start, earlier charges included; null until the trip is checked. */
    val reachS: Double?,
    /** The driver chose this stop: it is never taken off by itself. */
    val isDrivers: Boolean,
) {
    val station = PhoneStation(stop.stationOnRoute.station)

    /** The router has not checked the way to this charger, by a fast road. */
    val accessToConfirm: Boolean = stop.stationOnRoute.accessToConfirm
    val detourKm: Int = stop.stationOnRoute.detourKm.roundToInt()
    val closedThen: Boolean = stop.closedThen
    val hours: PhoneHours? = stop.arrivalAt?.let { PhoneHours(stop.stationOnRoute.station.hours, it) }

    val costKind: PhoneCostKind
    val euros: Double

    init {
        val price: ChargePricing.Price? = stop.price
        val perKwh = price?.eurPerKwh ?: fallbackEurPerKwh
        val kwh = (departurePercent - arrivalPercent).coerceAtLeast(0) / 100.0 * usableKwh
        euros = perKwh?.let { kwh / ChargeStopEnergy.DC_EFFICIENCY * it } ?: 0.0
        costKind = when {
            perKwh == null -> PhoneCostKind.UNKNOWN
            price == null || price.origin == PriceOrigin.ESTIMATED -> PhoneCostKind.ESTIMATED
            !price.known -> PhoneCostKind.INDICATIVE
            price.partial -> PhoneCostKind.PUBLISHED_WITH_FEES
            else -> PhoneCostKind.PUBLISHED
        }
    }
}

/** A short charge that only keeps the reserve on arrival: the driver may do without. */
class PhoneTopUp internal constructor(choice: TopUpChoice) {
    val name: String? = PhoneStation(choice.stop.stationOnRoute.station).name
    val kept: Boolean = choice.kept
    val optional: Boolean = choice.optional
    val kmBeforeArrival: Double = choice.kmBeforeArrival
    val extraS: Double = choice.extraS
    val withPercent: Int = choice.arrivalWithPercent.roundToInt()
    val withoutPercent: Int = choice.arrivalWithoutPercent.roundToInt()
}

/** A charger to reach first, when no plan leaves from this level. */
class PhoneFirstCharger internal constructor(internal val choice: FirstCharger.Choice) {
    val station = PhoneStation(choice.station)
    val km: Int = choice.roadKm.roundToInt()
}

/** A charger that can take the place of another one of the plan. */
class PhoneReplacement internal constructor(internal val choice: StopReplacement.Choice, internal val replacedId: String) {
    val station = PhoneStation(choice.station.station)

    /** Against the trip shown; under zero when faster. */
    val extraS: Double = choice.extraS
    val euros: Double? = (choice.price as? Money.Known)?.eur
    val detourKm: Int = choice.station.detourKm.roundToInt()

    /** The other charges of the trip stay as they are. */
    val keepsOthers: Boolean = choice.keepsOthers
    val closedThen: Boolean = choice.closedThen
    val needsTeslaApp: Boolean = Networks.isTesla(choice.station.station.network)
}

/** The trip with its charges. */
class PhonePlan internal constructor(
    val state: PhonePlanState,
    val stops: List<PhoneStop>,
    /** Level at the destination; null until the trip is checked. */
    val arrivalPercent: Int?,
    val departurePercent: Int?,
    val reservePercent: Int,
    /** Time at the chargers, to add to the one of the router. */
    val chargeS: Double,
    /** The trip starts from a full battery the driver asked to suppose. */
    val assumesFull: Boolean,
    /** The first charger is reached under the usual margin. */
    val lowFirstLegPercent: Int?,
    /** Some margins are not kept. */
    val isTight: Boolean,
    val topUp: PhoneTopUp?,
    val firstCharger: PhoneFirstCharger?,
    /** The charger the driver chose leads nowhere: the one before is back. */
    val replacementReverted: Boolean,
) {
    val isWorking: Boolean = state in WORKING
    val canStart: Boolean = !isWorking && state != PhonePlanState.ASKS_LEVEL

    internal companion object {
        val WORKING = setOf(
            PhonePlanState.ROUTING,
            PhonePlanState.LOADING_CHARGERS,
            PhonePlanState.CHECKING,
            PhonePlanState.SEARCHING,
            PhonePlanState.FINALIZING,
        )
    }
}

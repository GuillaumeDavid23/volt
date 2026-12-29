package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.ChargePricing
import fr.hexoria.volt.ev.cost.ElectricTripCost
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.cost.TripCostEngine
import fr.hexoria.volt.ev.energy.TripEnergyOutlook
import fr.hexoria.volt.ev.energy.TripEnergyPlanner
import fr.hexoria.volt.ev.energy.WeatherField
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.refuel.LocalTime
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.toll.TollEstimate
import fr.hexoria.volt.ev.trip.EnergyStatus
import fr.hexoria.volt.ev.trip.RouteValidation
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptionId
import kotlin.math.max

/**
 * One route of the router with everything needed to work it out again: its own geometry, chargers, roads and toll.
 *
 * @param stations chargers along this route, those the driver excluded or that are out of service already left out.
 * @param toll what [variant] costs in tolls, null while nobody looked.
 */
@Suppress("LongParameterList")
class RoadChoice(
    val id: TripOptionId,
    val variant: RouteVariant,
    val segments: List<RouteSegment>,
    val stations: List<StationOnRoute> = emptyList(),
    val roads: RoadFigures? = null,
    val toll: TollEstimate? = null,
    val trafficLostS: Double? = null,
) {
    /** Never « free » because nobody looked: only the map says a route has no toll. */
    val tollEstimate: TollEstimate
        get() = when (variant.toll) {
            TollInfo.None -> TollEstimate.NoToll
            TollInfo.Unknown -> TollEstimate.fromMap(null)
            is TollInfo.Tolled -> toll ?: TollEstimate.fromMap(true)
        }
}

/** A charging plan of one route, with the figures the planner compares. */
data class StudiedPlan(val figures: RouteFigures, val plan: ChargePlan, val cost: ElectricTripCost?)

/**
 * Works out a route for an electric car: the plan of [EVRoutePlanner] validated by [RouteValidation], as every card of
 * the app, then its money. The energy counted is the one the battery really loses between the level at the start, the
 * charges and the level on arrival: the cost, the stops and the arrival can never tell different stories.
 */
class ElectricStudy(
    val vehicle: VehicleProfile,
    val estimator: EnergyConsumptionEstimator,
    val startPercent: Double,
    val prefs: PlannerPreferences,
    val tariffs: EnergyTariffs,
) {
    private val planner = EVRoutePlanner(vehicle, estimator)
    private val pricing = prefs.pricing ?: ChargePricing(fallback = tariffs)

    /** The same car leaving at [departMs], [clock] at the chargers, with the forecast of those hours. */
    fun at(departMs: Long, weather: WeatherField? = estimator.environment.weather, clock: LocalTime? = null) =
        ElectricStudy(
            vehicle,
            estimator.withEnvironment(estimator.environment.copy(departureMs = departMs, weather = weather)),
            startPercent,
            prefs.leavingAt(clock),
            tariffs,
        )

    /**
     * @param with preferences of a charging strategy, those of the driver otherwise.
     * @param segments the same road driven otherwise ([SpeedStudy]), [etaS] is then its driving time.
     */
    fun study(
        road: RoadChoice,
        with: PlannerPreferences = prefs,
        segments: List<RouteSegment> = road.segments,
        etaS: Double = road.variant.facts.totalTimeS,
        stations: List<StationOnRoute> = road.stations,
    ): StudiedPlan {
        val validated = RouteValidation.validate(segments, startPercent, vehicle, estimator, with) {
            planner.plan(segments, startPercent, stations, it)
        }
        val plan = validated.plan
        val arrival = validated.check?.arrivalSocPercent ?: plan.arrivalSocPercent
        val cost = if (validated.status == EnergyStatus.Unreachable) null else cost(plan, arrival)
        val option = TripOption.estimate(
            road.id,
            road.variant.active,
            plan,
            segments,
            cost?.energyUsed ?: Money.unknown(TripCostEngine.MISSING_ENERGY),
            road.variant.toll,
            validation = validated,
            etaS = etaS,
        ).copy(tollPrice = road.tollEstimate)
        val money = cost?.let { TripMoney.electric(it, road.tollEstimate) }
            ?: TripMoney(option.energyCost, road.tollEstimate)
        return StudiedPlan(
            RouteFigures(option, money, road.roads, cost?.consumedKwh, trafficLostS = road.trafficLostS),
            plan,
            cost,
        )
    }

    private fun cost(plan: ChargePlan, arrivalPercent: Double): ElectricTripCost {
        val charged = plan.stops.sumOf { it.departureSocPercent - it.arrivalSocPercent }
        val used = kwh(max(0.0, startPercent + charged - arrivalPercent))
        val stops = plan.stops.map {
            val stored = kwh(max(0.0, it.departureSocPercent - it.arrivalSocPercent))
            pricing.stop(it.stationOnRoute.station, stored, it.chargeTimeS)
        }
        return TripCostEngine.electric(kwh(startPercent), used, stops, tariffs)
    }

    private fun kwh(percent: Double) = percent / FULL * vehicle.usableCapacityKwh

    private companion object {
        const val FULL = 100.0
    }
}

/** The same for a car that burns fuel, plug-in hybrids included: no charge is planned on the way. */
class FuelStudy(
    private val planner: TripEnergyPlanner,
    private val tank: Sourced<Double>? = null,
    private val batteryPercent: Double? = null,
) {
    class Studied(val figures: RouteFigures, val outlook: TripEnergyOutlook)

    fun study(
        road: RoadChoice,
        segments: List<RouteSegment> = road.segments,
        etaS: Double = road.variant.facts.totalTimeS,
    ): Studied {
        val outlook = planner.outlook(segments, tank, batteryPercent)
        val option = TripOption.drive(road.id, road.variant, outlook.cost)
            .copy(tollPrice = road.tollEstimate, driveS = etaS)
        val money = TripMoney(outlook.cost, road.tollEstimate)
        val figures = RouteFigures(
            option,
            money,
            road.roads,
            liters = outlook.fuel?.liters,
            trafficLostS = road.trafficLostS,
        )
        return Studied(figures, outlook)
    }
}

package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.TripConditions
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import kotlin.math.max

/** What the driver has to give before a figure can be shown. A screen asks for it instead of showing a guess. */
enum class MissingFigure { CONSUMPTION, ENERGY_PRICE, FUEL_LEVEL, BATTERY_LEVEL, BATTERY_CAPACITY }

/** Electric part of a trip. [arrivalPercent] is null when the level at the start is unknown. */
data class BatteryUse(val kwh: Double, val arrivalPercent: Double?)

enum class RefuelNeed { NOT_NEEDED, NEEDED, UNKNOWN }

/**
 * Fuel part of a trip.
 *
 * @param prudentLiters [liters] widened by the uncertainty of the model: what the refuel advice is based on.
 * @param level fuel in the tank now, with its provenance; null when unknown.
 * @param arrivalLiters what is left at the destination, never below 0; null when [level] is unknown.
 * @param prudentL100km prudent consumption of the kilometres the engine drives, those on the battery left out.
 * @param rangeKm distance the tank covers from here: this route, then mixed driving. Prudent.
 * @param refuelWithinKm when [refuel] is NEEDED: how far the car may go before the reserve
 * ([TripEnergyOutlook.RESERVE_KM]).
 */
data class FuelUse(
    val fuel: FuelType,
    val liters: Double,
    val prudentLiters: Double,
    val averageL100km: Double,
    val prudentL100km: Double,
    val level: Sourced<Double>?,
    val arrivalLiters: Double?,
    val rangeKm: Double?,
    val refuel: RefuelNeed,
    val refuelWithinKm: Double?,
)

/**
 * Energy of one trip for the selected vehicle, whatever drives it: the only result phone, Android Auto and iPhone
 * read. [battery] is null for a vehicle without a traction battery and [fuel] for one without an engine, so a screen
 * shows what is there and never a battery for a diesel. Both can be set for a plug-in hybrid.
 *
 * Every figure of the trip is [Provenance.ESTIMATED]; only levels, prices and consumptions carry their own origin.
 */
data class TripEnergyOutlook(
    val powertrain: Powertrain,
    val distanceKm: Double,
    val battery: BatteryUse?,
    val fuel: FuelUse?,
    val cost: Money,
    val missing: Set<MissingFigure>,
    /** The whole route is driven on the battery. */
    val fuelFree: Boolean = false,
) {
    companion object {
        /** Distance kept in the tank when advising a refuel. */
        const val RESERVE_KM = 50.0

        /** Battery a plug-in hybrid keeps for itself: it never drives down to 0 %. VoltNav's choice. */
        const val PLUG_IN_FLOOR_PERCENT = 15.0

        /** Whether a plug-in hybrid at [batteryPercent] drives on its battery; false with an unknown level. */
        @JvmStatic
        fun onBattery(batteryPercent: Double?): Boolean = (batteryPercent ?: 0.0) > PLUG_IN_FLOOR_PERCENT
    }
}

/**
 * Computes [TripEnergyOutlook].
 *
 * @param electric estimator of the vehicle's battery side, null when it has none or its figures are unknown.
 * @param usableKwh capacity behind [electric].
 */
class TripEnergyPlanner(
    private val vehicle: GarageVehicle,
    private val environment: EnergyEnvironment,
    private val electric: EnergyConsumptionEstimator? = null,
    private val usableKwh: Double? = null,
    private val tariffs: EnergyTariffs = vehicle.tariffs,
    private val conditions: TripConditions = TripConditions(),
) {
    private val model: FuelModel? = FuelModel.forVehicle(vehicle)

    /** [segments] ahead of the car, with the level(s) it has now. */
    fun outlook(
        segments: List<RouteSegment>,
        fuelLevel: Sourced<Double>? = null,
        batteryPercent: Double? = null,
    ): TripEnergyOutlook {
        val km = segments.sumOf { it.lengthKm }
        val missing = mutableSetOf<MissingFigure>()
        if (vehicle.powertrain.hasBattery && (electric == null || usableKwh == null)) {
            missing += MissingFigure.BATTERY_CAPACITY
        } else if (vehicle.powertrain.hasBattery && batteryPercent == null) {
            missing += MissingFigure.BATTERY_LEVEL
        }
        val (electricPart, fuelPart) = split(segments, batteryPercent)
        val battery = battery(electricPart, batteryPercent)
        val burns = vehicle.powertrain.burnsFuel
        val fuel = if (burns) fuel(fuelPart, km, fuelLevel, missing) else null
        val fuelFree = !burns || (fuelPart.isEmpty() && segments.isNotEmpty())
        val cost = cost(battery, fuel, fuelFree)
        if (cost is Money.Unknown && MissingFigure.CONSUMPTION !in missing) missing += MissingFigure.ENERGY_PRICE
        return TripEnergyOutlook(vehicle.powertrain, km, battery, fuel, cost, missing, fuelFree)
    }

    /** How far a plug-in hybrid goes along [segments] before its engine takes over; null when a figure is missing. */
    fun electricKm(segments: List<RouteSegment>, batteryPercent: Double?): Double? {
        if (vehicle.powertrain != Powertrain.PLUG_IN_HYBRID) return null
        if (electric == null || usableKwh == null || batteryPercent == null) return null
        return split(segments, batteryPercent).first.sumOf { it.lengthKm }
    }

    /**
     * Kilometres driven on the battery, then on fuel. A plug-in hybrid uses its battery first; with an unknown level
     * everything is counted on fuel, the dearer case.
     */
    private fun split(
        segments: List<RouteSegment>,
        batteryPercent: Double?,
    ): Pair<List<RouteSegment>, List<RouteSegment>> {
        if (!vehicle.powertrain.burnsFuel) return segments to emptyList()
        val estimator = electric.takeIf { vehicle.powertrain.hasBattery }
        val usable = (batteryPercent ?: 0.0) - TripEnergyOutlook.PLUG_IN_FLOOR_PERCENT
        if (estimator == null || usableKwh == null || usable <= 0) return emptyList<RouteSegment>() to segments
        var left = usable / PERCENT * usableKwh
        val onBattery = segments.takeWhile {
            left -= estimator.segmentKwh(it, conditions)
            left >= 0
        }
        return onBattery to segments.drop(onBattery.size)
    }

    private fun battery(segments: List<RouteSegment>, percent: Double?): BatteryUse? {
        if (!vehicle.powertrain.hasBattery) return null
        val estimator = electric ?: return null
        val capacity = usableKwh ?: return null
        val kwh = estimator.routeKwh(segments, conditions)
        return BatteryUse(kwh, percent?.let { it - kwh / capacity * PERCENT })
    }

    private fun fuel(
        segments: List<RouteSegment>,
        tripKm: Double,
        level: Sourced<Double>?,
        missing: MutableSet<MissingFigure>,
    ): FuelUse? {
        val engine = model
        if (engine == null) {
            // All of it on the battery: what the engine burns is not needed yet.
            if (segments.isNotEmpty() || tripKm == 0.0) missing += MissingFigure.CONSUMPTION
            return null
        }
        val known = level?.takeIf { it.provenance.usableInCalculations }
        if (known == null) missing += MissingFigure.FUEL_LEVEL
        val liters = engine.liters(segments, environment, conditions)
        val sky = segments.firstOrNull()?.let { environment.resolve(it, conditions).second }
        val prudence = 1 + engine.uncertainty(sky ?: WeatherSource.SEASONAL_DEFAULT)
        val fuelledKm = segments.sumOf { it.lengthKm }
        val use = FuelUse(
            fuel = engine.fuel,
            liters = liters,
            prudentLiters = liters * prudence,
            averageL100km = if (tripKm > 0) liters / tripKm * PERCENT else 0.0,
            prudentL100km = prudence * if (fuelledKm > 0) liters / fuelledKm * PERCENT else engine.mixedL100km,
            level = known,
            arrivalLiters = null,
            rangeKm = null,
            refuel = RefuelNeed.UNKNOWN,
            refuelWithinKm = null,
        )
        return if (known == null) use else withLevel(use, known.value, Reach(engine, segments, tripKm, prudence))
    }

    private fun withLevel(use: FuelUse, level: Double, reach: Reach): FuelUse {
        val reserve = TripEnergyOutlook.RESERVE_KM * reach.mixedPerKm
        val short = level - use.prudentLiters < reserve
        val beforeReserve = reach.km(level - reserve, use.prudentLiters).coerceAtMost(reach.tripKm)
        return use.copy(
            arrivalLiters = max(0.0, level - use.liters),
            rangeKm = reach.km(level, use.prudentLiters),
            refuel = if (short) RefuelNeed.NEEDED else RefuelNeed.NOT_NEEDED,
            refuelWithinKm = beforeReserve.takeIf { short },
        )
    }

    /** How far a quantity of fuel goes: along the [fuelled] part of the trip, then in mixed driving. */
    private inner class Reach(
        private val engine: FuelModel,
        private val fuelled: List<RouteSegment>,
        val tripKm: Double,
        private val prudence: Double,
    ) {
        val mixedPerKm = engine.mixedL100km * prudence / PERCENT

        fun km(available: Double, wholeTrip: Double): Double = if (available >= wholeTrip) {
            tripKm + (available - wholeTrip) / mixedPerKm
        } else {
            tripKm - fuelled.sumOf { it.lengthKm } + kmWith(engine, fuelled, max(0.0, available) / prudence)
        }
    }

    /** Distance along [segments] that [liters] cover: found by halving, the model is not linear along a route. */
    private fun kmWith(engine: FuelModel, segments: List<RouteSegment>, liters: Double): Double {
        var low = 0
        var high = segments.size
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (engine.liters(segments.take(mid), environment, conditions) <= liters) low = mid else high = mid - 1
        }
        return segments.take(low).sumOf { it.lengthKm }
    }

    private fun cost(battery: BatteryUse?, fuel: FuelUse?, fuelFree: Boolean): Money {
        val electricity = battery?.takeIf { it.kwh > 0 }?.let { priced(it.kwh, tariffs.homeKwhPrice()) } ?: Money.ZERO
        val liquid = when {
            fuel != null && fuel.liters > 0 -> priced(fuel.liters, tariffs.fuelLiterPrice())
            !fuelFree && fuel == null -> Money.unknown(CONSUMPTION)
            else -> Money.ZERO
        }
        return electricity + liquid
    }

    private fun priced(amount: Double, unit: Money): Money = when (unit) {
        is Money.Known -> Money.of(amount * unit.eur, Money.weakest(unit.provenance, Provenance.ESTIMATED))
        is Money.Unknown -> unit
    }

    companion object {
        const val CONSUMPTION = "fuel consumption"
        private const val PERCENT = 100.0
    }
}

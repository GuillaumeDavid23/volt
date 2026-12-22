package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.TripConditions
import fr.hexoria.volt.ev.garage.FuelSpec
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.HybridKind
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.garage.VehicleKind
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Figures of an engine family, sources in docs/volt/ENERGY_MODEL.md §12.
 *
 * @param litersPerKwh fuel for one more kWh at the crankshaft (slope of the Willans line).
 * @param idleLitersPerH fuel to turn the engine against its own friction at [IDLE_RPM], with no load.
 * @param motorwayRpm engine speed at 130 km/h in top gear.
 */
internal enum class EngineFamily(val litersPerKwh: Double, val idleLitersPerH: Double, val motorwayRpm: Double) {
    SPARK(0.264, 0.606, 2800.0),
    DIESEL(0.220, 0.644, 2300.0),
}

/**
 * Litres burnt on a route by a combustion or hybrid vehicle. Not the electric model converted: an engine spends fuel
 * to turn (so slow driving is expensive), burns nothing when the car drives it downhill, heats the cabin for free and
 * costs more while it is cold. A full hybrid stops its engine at low power and recovers braking.
 *
 * The shape comes from published orders of magnitude; the level comes from [averageL100km], the consumption of this
 * vehicle: the model is scaled so that [ReferenceMix] gives that figure. Without one there is no model at all
 * ([forVehicle] returns null) rather than a made-up vehicle.
 */
class FuelModel internal constructor(
    val fuel: FuelType,
    val averageL100km: Sourced<Double>,
    private val hybrid: HybridKind?,
    private val engine: EngineFamily,
    private val road: RoadLoad,
    private val learned: Double = 1.0,
) {
    private val scale = averageL100km.value * ReferenceMix.TRIP_KM / PER_100_KM /
        rawLiters(ReferenceMix.SEGMENTS.map { it to ReferenceMix.CONDITIONS }, coldEngine = true)

    /** The same vehicle with what was learned on its own refuels ([fr.hexoria.volt.ev.range.LearnedFuel]). */
    fun withLearned(factor: Double) = FuelModel(fuel, averageL100km, hybrid, engine, road, factor)

    /** Mixed consumption, learned part included: what a distance outside the route is counted at. */
    val mixedL100km: Double get() = averageL100km.value * learned

    /** Litres for [segments]; [EnergyEnvironment.cabinCold] says whether the engine starts cold too. */
    fun liters(
        segments: List<RouteSegment>,
        environment: EnergyEnvironment,
        conditions: TripConditions = TripConditions(),
    ): Double = rawLiters(segments.map { it to environment.resolve(it, conditions).first }, environment.cabinCold) *
        scale * learned

    /** How far [liters] may be off, as a share: the vehicle figure and the weather, in quadrature. */
    fun uncertainty(weather: WeatherSource): Double {
        val vehicle = when {
            averageL100km.provenance == Provenance.ESTIMATED -> CATALOGUE_SHARE
            hybrid == HybridKind.UNKNOWN -> UNKNOWN_HYBRID_SHARE
            else -> DRIVER_FIGURE_SHARE
        }
        val sky = if (weather == WeatherSource.SEASONAL_DEFAULT) UNKNOWN_WEATHER_SHARE else WEATHER_SHARE
        return sqrt(vehicle * vehicle + sky * sky)
    }

    private fun rawLiters(route: List<Pair<RouteSegment, SegmentConditions>>, coldEngine: Boolean): Double =
        when (hybrid) {
            HybridKind.FULL -> hybridLiters(route)

            // Nobody said which hybrid it is: halfway between the two rather than the flattering one.
            HybridKind.UNKNOWN -> (hybridLiters(route) + engineLiters(route)) / 2

            HybridKind.MILD, null -> engineLiters(route)
        } + if (coldEngine) coldStartLiters(route) else 0.0

    private fun engineLiters(route: List<Pair<RouteSegment, SegmentConditions>>): Double = route.sumOf { (s, c) ->
        val v = speedMps(s)
        val hours = s.lengthKm / (v * PhysicsEnergyModel.KMH_PER_MPS)
        // Speed regained after a slowdown comes from the slope first. Further downhill the wheels turn the engine:
        // injection stops once they give more than its friction.
        val wheel = (road.wheelWork(s, v, c).total + road.kineticJ(s, v)) / PhysicsEnergyModel.J_PER_KWH
        val crank = if (wheel >= 0) wheel / TRANSMISSION else wheel * TRANSMISSION
        max(0.0, frictionLitersPerH(s.speedKmh) * hours + perKwh * (crank + accessoryKw(c) * hours))
    }

    private fun hybridLiters(route: List<Pair<RouteSegment, SegmentConditions>>): Double {
        var stored = 0.0
        return route.sumOf { (s, c) ->
            val v = speedMps(s)
            val hours = s.lengthKm / (v * PhysicsEnergyModel.KMH_PER_MPS)
            val kinetic = road.kineticJ(s, v) / PhysicsEnergyModel.J_PER_KWH
            val wheel = road.wheelWork(s, v, c).total / PhysicsEnergyModel.J_PER_KWH + kinetic
            val braking = kinetic * PhysicsEnergyModel.REGEN_BRAKING_SHARE + max(0.0, -wheel)
            stored = min(HYBRID_BUFFER_KWH, stored + braking * HYBRID_REGEN)
            val demand = max(0.0, wheel) / TRANSMISSION + accessoryKw(c) * hours
            val fromBattery = min(stored, demand)
            stored -= fromBattery
            val crank = demand - fromBattery
            // Under this power the engine runs part of the time, at a good load, and the battery does the rest. In the
            // cold it also runs to heat the cabin.
            val heating = ((ALWAYS_OFF_C - c.outsideTempC) / (ALWAYS_OFF_C - ALWAYS_ON_C)).coerceIn(0.0, 1.0)
            val running = max(crank / hours / HYBRID_LOAD_KW, heating * HEATING_RUN_SHARE).coerceAtMost(1.0)
            perKwh * crank * (1 + HYBRID_STORAGE_LOSS * (1 - running)) +
                frictionLitersPerH(max(s.speedKmh, HYBRID_ENGINE_KMH)) * hours * running
        }
    }

    /** Extra fuel of a cold engine, spread over the first [WARM_UP_KM]. */
    private fun coldStartLiters(route: List<Pair<RouteSegment, SegmentConditions>>): Double {
        val outside = route.firstOrNull()?.second?.outsideTempC ?: return 0.0
        val full = COLD_START_LITERS + COLD_START_PER_C * max(0.0, WARM_C - outside)
        return full * energyPerLiter * min(1.0, route.sumOf { it.first.lengthKm } / WARM_UP_KM)
    }

    private fun frictionLitersPerH(speedKmh: Double): Double {
        val share = ((speedKmh - TOWN_KMH) / (MOTORWAY_KMH - TOWN_KMH)).coerceAtLeast(0.0)
        val rpm = TOWN_RPM + (engine.motorwayRpm - TOWN_RPM) * share
        return engine.idleLitersPerH * energyPerLiter * rpm / IDLE_RPM
    }

    /** Alternator load, and the air conditioning compressor in the heat; heating uses heat the engine wastes. */
    private fun accessoryKw(c: SegmentConditions): Double {
        val hot = if (c.hvacOn) max(0.0, c.outsideTempC - PhysicsEnergyModel.COOLING_ABOVE_C) else 0.0
        return VehicleEnergyParams.DEFAULT_BASE_AUX_KW / ALTERNATOR + hot * PhysicsEnergyModel.COOLING_KW_PER_C
    }

    /** Litres of this fuel that carry the energy of one litre of the family's base fuel. */
    private val energyPerLiter: Double get() = baseMjPerLiter / mjPerLiter(fuel)
    private val baseMjPerLiter: Double get() = if (engine == EngineFamily.DIESEL) DIESEL_MJ else PETROL_MJ
    private val perKwh: Double get() = engine.litersPerKwh * energyPerLiter

    private fun speedMps(s: RouteSegment) =
        max(s.speedKmh, PhysicsEnergyModel.MIN_SPEED_KMH) / PhysicsEnergyModel.KMH_PER_MPS

    /** The driving a « mean consumption » stands for: 15 km in mixed traffic from a cold start. */
    internal object ReferenceMix {
        const val TRIP_KM = 15.0
        val CONDITIONS = SegmentConditions(outsideTempC = 12.0)
        val SEGMENTS = listOf(28.0 to 0.15, 45.0 to 0.20, 70.0 to 0.30, 90.0 to 0.15, 120.0 to 0.20)
            .map { (kmh, share) -> RouteSegment(TRIP_KM * share, kmh) }
    }

    companion object {
        private const val PER_100_KM = 100.0

        const val PETROL_MJ = 32.0
        const val DIESEL_MJ = 36.0
        const val E85_MJ = 25.0
        const val LPG_MJ = 24.0

        /** Commission report on 2021 cars: real consumption over the WLTP figure. */
        const val REAL_OVER_WLTP_PETROL = 1.237
        const val REAL_OVER_WLTP_DIESEL = 1.181

        private const val DRIVER_FIGURE_SHARE = 0.10
        private const val CATALOGUE_SHARE = 0.18
        private const val UNKNOWN_HYBRID_SHARE = 0.14
        private const val WEATHER_SHARE = 0.03
        private const val UNKNOWN_WEATHER_SHARE = 0.06

        private const val TRANSMISSION = 0.92
        private const val ALTERNATOR = 0.67
        private const val IDLE_RPM = 750.0
        private const val TOWN_RPM = 1300.0
        private const val TOWN_KMH = 35.0
        private const val MOTORWAY_KMH = 130.0

        private const val WARM_C = 25.0

        /** Distance over which a cold engine warms up. */
        const val WARM_UP_KM = 5.2

        private const val COLD_START_LITERS = 0.05
        private const val COLD_START_PER_C = 0.0033

        private const val HYBRID_BUFFER_KWH = 0.6
        private const val HYBRID_REGEN = 0.6
        private const val HYBRID_LOAD_KW = 12.0
        private const val HYBRID_STORAGE_LOSS = 0.25
        private const val HYBRID_ENGINE_KMH = 60.0
        private const val ALWAYS_OFF_C = 20.0
        private const val ALWAYS_ON_C = -7.0
        private const val HEATING_RUN_SHARE = 0.5

        private const val PLAUSIBLE_MIN = 1.5
        private const val PLAUSIBLE_MAX = 40.0

        @JvmStatic
        fun mjPerLiter(fuel: FuelType): Double = when (fuel) {
            FuelType.DIESEL -> DIESEL_MJ
            FuelType.E85 -> E85_MJ
            FuelType.LPG -> LPG_MJ
            FuelType.SP95, FuelType.SP95_E10, FuelType.SP98 -> PETROL_MJ
        }

        /**
         * The real mixed consumption to scale on: the driver's or a measured one as it is, a catalogue (WLTP) one
         * raised by the gap seen on the road. For a plug-in hybrid only the driver can say what it burns once its
         * battery is empty: the official figure assumes a charge every day.
         */
        @JvmStatic
        fun realAverage(powertrain: Powertrain, spec: FuelSpec): Sourced<Double>? {
            val given = spec.consumptionL100km?.takeIf {
                it.provenance.usableInCalculations && it.value in PLAUSIBLE_MIN..PLAUSIBLE_MAX
            } ?: return null
            if (given.provenance == Provenance.MANUAL || given.provenance == Provenance.MEASURED) return given
            if (powertrain == Powertrain.PLUG_IN_HYBRID) return null
            val gap = if (spec.fuel == FuelType.DIESEL) REAL_OVER_WLTP_DIESEL else REAL_OVER_WLTP_PETROL
            return Sourced.estimated(given.value * gap, "WLTP x $gap (${given.source ?: "catalogue"})")
        }

        /** Null for an electric car and as long as the consumption of the vehicle is unknown. */
        @JvmStatic
        fun forVehicle(vehicle: GarageVehicle): FuelModel? {
            val spec = vehicle.fuel ?: return null
            val average = realAverage(vehicle.powertrain, spec) ?: return null
            val hybrid = when (vehicle.powertrain) {
                Powertrain.PLUG_IN_HYBRID -> HybridKind.FULL
                Powertrain.HYBRID -> vehicle.hybridKind()
                else -> null
            }
            val body = Body.of(vehicle)
            val engine = if (spec.fuel == FuelType.DIESEL) EngineFamily.DIESEL else EngineFamily.SPARK
            val road = RoadLoad(vehicle.massKg?.value ?: body.massKg, body.cdA, VehicleEnergyParams.CLASS_CRR)
            return FuelModel(spec.fuel, average, hybrid, engine, road).withLearned(vehicle.learnedFuel.effectiveFactor)
        }
    }

    /** Body figures when the vehicle's own are unknown: orders of magnitude per class, corrected by the scale. */
    private class Body(val massKg: Double, val cdA: Double) {
        companion object {
            private const val CAR_KG = 1400.0
            private const val VAN_KG = 2000.0
            private const val CAMPER_KG = 3000.0
            private const val VAN_CDA = 1.3
            private const val CAMPER_CDA = 2.4

            fun of(vehicle: GarageVehicle) = when (vehicle.kind) {
                VehicleKind.CAR -> Body(CAR_KG, VehicleEnergyParams.CLASS_CDA)
                VehicleKind.VAN -> Body(VAN_KG, VAN_CDA)
                VehicleKind.CAMPER -> Body(CAMPER_KG, CAMPER_CDA)
            }
        }
    }
}

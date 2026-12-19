package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.RouteSegment
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * Energy of one route segment from physics (docs/volt/ENERGY_MODEL.md §3), battery side, in Wh with its causes:
 *  - wheel work: rolling m·g·Crr(T, rain) + air ½·ρ(T)·Cd·A·(v + headwind)² + grade m·g·Δh;
 *  - through the drivetrain (÷ η) when the wheels pull, through regeneration (× η_regen, capped by
 *    [VehicleEnergyParams.maxRegenKw]) when they brake;
 *  - slowdowns and restarts estimated from the speed of the segment (villages, junctions, towns);
 *  - auxiliaries over the segment time: base load, heating (heat pump or resistive) or air conditioning, and the
 *    cabin warm-up on the first segment of a trip;
 *  - cold battery: extra internal losses and less regeneration.
 * Nothing in it is fitted on a trip: every constant is an order of magnitude from published data, listed in the doc.
 */
class PhysicsEnergyModel(val params: VehicleEnergyParams) {
    /** Energy of [segment] under [c]; [EnergyContributions.totalWh] can be negative on a long descent. */
    fun segment(segment: RouteSegment, c: SegmentConditions): EnergyContributions {
        val lengthM = segment.lengthKm * M_PER_KM
        val v = max(segment.speedKmh, MIN_SPEED_KMH) / KMH_PER_MPS
        val hours = segment.lengthKm / max(segment.speedKmh, MIN_SPEED_KMH)
        val m = params.totalMassKg
        val batteryTemp = c.batteryTempC ?: (c.outsideTempC + PARKED_BATTERY_OFFSET_C)

        // Wheel work in J, split by cause.
        val rollRef = m * G * params.crr * lengthM
        val rollCold = rollRef * coldTyreFactor(c.outsideTempC) - rollRef
        val aeroRef = aero(REFERENCE_AIR_DENSITY, v) * lengthM
        val density = airDensity(c.outsideTempC)
        val work = WheelWork(
            reference = rollRef + aeroRef,
            cold = rollCold + aero(density, v) * lengthM - aeroRef,
            wind = (aero(density, v + headwindMps(segment.headingDeg, c)) - aero(density, v)) * lengthM,
            weather = (rollRef + rollCold) * (weatherFactor(c) - 1),
            grade = m * G * segment.elevationDeltaM,
        )
        val traction = if (work.total >= 0) pulling(work, batteryTemp) else braking(work, batteryTemp, hours)
        // Drivetrain losses that do not scale with the wheel work: counted with the speed (driving) part.
        val idle = EnergyContributions(speedWh = params.driveLossKw * hours * WH_PER_KWH)
        return traction + idle + slowdowns(segment, v, batteryTemp) + auxiliaries(c, hours, segment.startS == 0.0)
    }

    /** Work at the wheels over a segment, J, by cause. */
    private class WheelWork(
        val reference: Double,
        val cold: Double,
        val wind: Double,
        val weather: Double,
        val grade: Double,
    ) {
        val total: Double get() = reference + cold + wind + weather + grade
    }

    private fun pulling(w: WheelWork, batteryTemp: Double): EnergyContributions {
        val eta = params.drivetrainEfficiency
        val batteryLoss = w.total / eta * coldBatteryLoss(batteryTemp)
        return EnergyContributions(
            speedWh = wh(w.reference / eta),
            tempWh = wh(w.cold / eta + batteryLoss),
            windWh = wh(w.wind / eta),
            weatherWh = wh(w.weather / eta),
            elevationWh = wh(max(w.grade, 0.0) / eta),
            regenWh = wh(min(w.grade, 0.0) / eta),
        )
    }

    private fun braking(w: WheelWork, batteryTemp: Double, hours: Double): EnergyContributions {
        // The descent pays for the resistances; what is left is regenerated, less the losses and the power cap.
        val eta = params.regenEfficiency
        val derated = eta * regenDerating(batteryTemp)
        val recovered = -w.total * derated
        val cap = params.maxRegenKw * regenDerating(batteryTemp) * hours * J_PER_KWH
        val lost = max(0.0, recovered - cap)
        return EnergyContributions(
            speedWh = wh(w.reference * eta),
            tempWh = wh(w.cold * eta - w.total * (eta - derated)),
            windWh = wh(w.wind * eta),
            weatherWh = wh(w.weather * eta),
            regenWh = wh(w.grade * eta + lost),
        )
    }

    /** Kinetic energy spent again after each slowdown, partly recovered by regeneration while braking. */
    private fun slowdowns(segment: RouteSegment, v: Double, batteryTemp: Double): EnergyContributions {
        val pattern = Slowdowns.of(segment.speedKmh)
        val events = segment.lengthKm * pattern.perKm
        if (events <= 0) return EnergyContributions()
        val peak = min(v * pattern.peakOverAverage, MAX_PEAK_MPS)
        val low = v * pattern.lowOverAverage
        val kinetic = HALF * params.totalMassKg * ROTATING_MASS_FACTOR * (peak * peak - low * low) * events
        val back = kinetic * params.regenEfficiency * regenDerating(batteryTemp) * REGEN_BRAKING_SHARE
        return EnergyContributions(urbanWh = wh(kinetic / params.drivetrainEfficiency), regenWh = -wh(back))
    }

    private fun auxiliaries(c: SegmentConditions, hours: Double, tripStart: Boolean): EnergyContributions {
        var kw = params.baseAuxKw
        if (c.hvacOn) kw += hvacKw(c.outsideTempC)
        var kwh = kw * hours
        val warmUp = c.cabinWarmUp && tripStart
        if (warmUp && c.hvacOn && c.outsideTempC < CABIN_C) {
            kwh += params.warmUpKwhPerC * (CABIN_C - c.outsideTempC) / heaterCop(c.outsideTempC)
        }
        return EnergyContributions(auxWh = kwh * WH_PER_KWH)
    }

    /** Electric power of the climate control at [outsideC], kW. */
    fun hvacKw(outsideC: Double): Double = when {
        outsideC < HEATING_BELOW_C ->
            min(params.heaterMaxKw, params.heatLossKwPerC * (CABIN_C - outsideC)) / heaterCop(outsideC)

        outsideC > COOLING_ABOVE_C -> COOLING_KW_PER_C * (outsideC - COOLING_ABOVE_C)

        else -> 0.0
    }

    /**
     * Heat per electric kWh: about 2.5 at 7 °C for a heat pump, falling towards 1.3 in hard frost. Unknown heater:
     * the mean electric power of the two, so the COP that gives it (2 / (1 + 1 / COP)).
     */
    private fun heaterCop(outsideC: Double): Double {
        val pump = (HEAT_PUMP_COP_AT_0 + HEAT_PUMP_COP_PER_C * outsideC).coerceIn(MIN_COP, MAX_COP)
        return when (params.heater) {
            HeaterKind.RESISTIVE -> 1.0
            HeaterKind.HEAT_PUMP -> pump
            HeaterKind.UNKNOWN -> 2 / (1 + 1 / pump)
        }
    }

    private fun aero(density: Double, airSpeed: Double) = HALF * density * params.cdA * airSpeed * abs(airSpeed)

    private fun headwindMps(headingDeg: Double, c: SegmentConditions): Double {
        if (!headingDeg.isFinite() || !c.windFromDeg.isFinite() || c.windSpeedMps <= 0) return 0.0
        // Wind blowing from where the car heads is a headwind. Forecasts give it at 10 m; the car sits lower.
        return c.windSpeedMps * WIND_AT_CAR_HEIGHT * cos(Math.toRadians(c.windFromDeg - headingDeg))
    }

    private fun weatherFactor(c: SegmentConditions): Double = when {
        c.snow -> SNOW_ROLLING_FACTOR
        c.precipitationMmH >= WET_ROAD_MM_H -> WET_ROLLING_FACTOR
        else -> 1.0
    }

    companion object {
        const val G = 9.81
        const val M_PER_KM = 1000.0
        const val KMH_PER_MPS = 3.6
        const val J_PER_KWH = 3_600_000.0
        const val WH_PER_KWH = 1000.0
        const val HALF = 0.5
        const val MIN_SPEED_KMH = 5.0

        /** Dry air at 20 °C and sea level, kg/m³: the reference the speed contribution is computed at. */
        const val REFERENCE_AIR_DENSITY = 1.204
        const val REFERENCE_TEMP_C = 20.0

        /** Rolling resistance grows when tyres are cold: about +0.6 % per °C under 20 °C (order of magnitude). */
        const val TYRE_COLD_PER_C = 0.006
        const val WET_ROAD_MM_H = 0.2
        const val WET_ROLLING_FACTOR = 1.15
        const val SNOW_ROLLING_FACTOR = 1.3

        /** Logarithmic wind profile: the wind at about 1 m is about 0.7 times the one at 10 m on open land. */
        const val WIND_AT_CAR_HEIGHT = 0.7

        /** Pack temperature unknown: a parked car's battery is a little above the air (BMS, last drive). */
        const val PARKED_BATTERY_OFFSET_C = 5.0

        /** Battery internal losses: +0.5 % of the traction energy per °C under 20 °C, at most 15 %. */
        const val BATTERY_LOSS_PER_C = 0.005
        const val MAX_BATTERY_LOSS = 0.15

        /** A cold pack accepts less charge: regeneration −2 % per °C under 10 °C, at least half kept. */
        const val REGEN_DERATE_PER_C = 0.02
        const val REGEN_DERATE_BELOW_C = 10.0
        const val MIN_REGEN_SHARE = 0.5

        const val CABIN_C = 21.0
        const val HEATING_BELOW_C = 16.0
        const val COOLING_ABOVE_C = 24.0
        const val COOLING_KW_PER_C = 0.12
        const val HEAT_PUMP_COP_AT_0 = 2.0
        const val HEAT_PUMP_COP_PER_C = 0.07
        const val MIN_COP = 1.3
        const val MAX_COP = 3.0

        const val MAX_PEAK_MPS = 36.0
        const val ROTATING_MASS_FACTOR = 1.05

        /** Share of braking done by regeneration rather than by the friction brakes. */
        const val REGEN_BRAKING_SHARE = 0.75

        @JvmStatic
        fun airDensity(tempC: Double): Double = SEA_LEVEL_PA / (AIR_GAS_CONSTANT * (tempC + KELVIN))

        @JvmStatic
        fun coldTyreFactor(tempC: Double) = 1 + TYRE_COLD_PER_C * max(0.0, REFERENCE_TEMP_C - tempC)

        @JvmStatic
        fun coldBatteryLoss(batteryC: Double) =
            min(MAX_BATTERY_LOSS, BATTERY_LOSS_PER_C * max(0.0, REFERENCE_TEMP_C - batteryC))

        @JvmStatic
        fun regenDerating(batteryC: Double) =
            max(MIN_REGEN_SHARE, 1 - REGEN_DERATE_PER_C * max(0.0, REGEN_DERATE_BELOW_C - batteryC))

        private const val SEA_LEVEL_PA = 101_325.0
        private const val AIR_GAS_CONSTANT = 287.05
        private const val KELVIN = 273.15

        private fun wh(joules: Double) = joules / J_PER_KWH * WH_PER_KWH
    }
}

/**
 * Slowdowns by router speed, since the route carries no junction list: how many per km, and between which speeds
 * (relative to the segment average). Towns stop at junctions and lights, villages and roundabouts slow down to about
 * a third, open roads and motorways only ease off. Orders of magnitude, documented in docs/volt/ENERGY_MODEL.md §3.4.
 */
enum class Slowdowns(val belowKmh: Double, val perKm: Double, val peakOverAverage: Double, val lowOverAverage: Double) {
    TOWN(35.0, 2.0, 1.4, 0.0),
    VILLAGE(55.0, 1.0, 1.3, 0.3),
    ROAD(75.0, 0.4, 1.2, 0.5),
    EXPRESS(95.0, 0.15, 1.15, 0.5),
    MOTORWAY(Double.MAX_VALUE, 0.05, 1.1, 0.7),
    ;

    companion object {
        @JvmStatic
        fun of(speedKmh: Double): Slowdowns = entries.first { speedKmh < it.belowKmh }
    }
}

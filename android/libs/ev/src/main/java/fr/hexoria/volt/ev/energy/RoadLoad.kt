package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.RouteSegment
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min

/** Work at the wheels over a segment, J, by cause. */
internal class WheelWork(
    val reference: Double,
    val cold: Double,
    val wind: Double,
    val weather: Double,
    val grade: Double,
) {
    val total: Double get() = reference + cold + wind + weather + grade
}

/**
 * What the road asks of a vehicle whatever drives it (docs/volt/ENERGY_MODEL.md §3): rolling, air, climbs, rain and
 * wind, and the speed regained after slowdowns. [PhysicsEnergyModel] turns it into kWh, [FuelModel] into litres.
 */
internal open class RoadLoad(private val massKg: Double, private val cdA: Double, private val crr: Double) {
    fun wheelWork(segment: RouteSegment, v: Double, c: SegmentConditions): WheelWork {
        val lengthM = segment.lengthKm * PhysicsEnergyModel.M_PER_KM
        val rollRef = massKg * PhysicsEnergyModel.G * crr * lengthM
        val rollCold = rollRef * PhysicsEnergyModel.coldTyreFactor(c.outsideTempC) - rollRef
        val aeroRef = aero(PhysicsEnergyModel.REFERENCE_AIR_DENSITY, v) * lengthM
        val density = PhysicsEnergyModel.airDensity(c.outsideTempC)
        return WheelWork(
            reference = rollRef + aeroRef,
            cold = rollCold + aero(density, v) * lengthM - aeroRef,
            wind = (aero(density, v + headwindMps(segment.headingDeg, c)) - aero(density, v)) * lengthM,
            weather = (rollRef + rollCold) * (weatherFactor(c) - 1),
            grade = massKg * PhysicsEnergyModel.G * segment.elevationDeltaM,
        )
    }

    /** Kinetic energy regained after the slowdowns of [segment] ([Slowdowns]), J at the wheels. */
    open fun kineticJ(segment: RouteSegment, v: Double): Double {
        val pattern = Slowdowns.of(segment.speedKmh)
        val peak = min(v * pattern.peakOverAverage, PhysicsEnergyModel.MAX_PEAK_MPS)
        val low = v * pattern.lowOverAverage
        val events = segment.lengthKm * pattern.perKm
        return PhysicsEnergyModel.HALF * massKg * PhysicsEnergyModel.ROTATING_MASS_FACTOR *
            (peak * peak - low * low) * events
    }

    private fun aero(density: Double, airSpeed: Double) =
        PhysicsEnergyModel.HALF * density * cdA * airSpeed * abs(airSpeed)

    private fun headwindMps(headingDeg: Double, c: SegmentConditions): Double {
        if (!headingDeg.isFinite() || !c.windFromDeg.isFinite() || c.windSpeedMps <= 0) return 0.0
        // Wind blowing from where the car heads is a headwind. Forecasts give it at 10 m; the car sits lower.
        return c.windSpeedMps * PhysicsEnergyModel.WIND_AT_CAR_HEIGHT * cos(Math.toRadians(c.windFromDeg - headingDeg))
    }

    private fun weatherFactor(c: SegmentConditions): Double = when {
        c.snow -> PhysicsEnergyModel.SNOW_ROLLING_FACTOR
        c.precipitationMmH >= PhysicsEnergyModel.WET_ROAD_MM_H -> PhysicsEnergyModel.wetRolling(c.precipitationMmH)
        else -> 1.0
    }
}

package fr.hexoria.volt.ev.energy

/** Versions of VoltNav's energy engine, recorded with every prediction and every learned factor. */
object EnergyEngine {
    /**
     * Physical model per route segment (docs/volt/ENERGY_MODEL.md). 2.1 (Alpha 4.5.3): light-load drivetrain losses
     * fitted on WLTP and drivetrain efficiency 0.89. Factors learned against 2.0 partly compensated what 2.0 missed, so
     * they are not applied on 2.1 ([fr.hexoria.volt.ev.range.LearnedConsumption.forEngine]).
     * 2.2 (6.2): the same physics, more in heavy rain; what is learned is now compared with the energy
     * of the road really driven (weather, wind, climbs, stops), not of a flat calm one.
     */
    const val VERSION = "energy-2.2"

    /** Its windows still say how the level falls, and start the learning on the cautious side. */
    const val PREVIOUS_VERSION = "energy-2.1"

    /** Alpha 1-3 model: reference consumption scaled by a speed curve, no weather, no aux. */
    const val LEGACY_VERSION = "energy-1"
}

/**
 * Energy of a stretch split by cause, in Wh at the battery. The parts add up to [totalWh]: costs are positive, what
 * the car gets back (descents, braking by regeneration) is negative in [regenWh], and so is a tailwind in [windWh].
 *
 * @param speedWh rolling and air resistance at the segment speed in reference conditions (20 °C, dry, no wind).
 * @param elevationWh climbs (potential energy through the drivetrain).
 * @param regenWh descents and braking given back (negative), net of regeneration losses and limits.
 * @param auxWh base electrical load, heating or air conditioning, and the cabin warm-up at departure.
 * @param tempWh cold: denser air, harder tyres, battery internal losses and regeneration derating.
 * @param windWh wind along the heading (negative with a tailwind).
 * @param weatherWh rain or snow on the road (rolling penalty).
 * @param urbanWh accelerations after slowdowns and stops (junctions, villages, towns).
 * @param calibrationWh correction learned on this vehicle's trips (0 until learned).
 */
data class EnergyContributions(
    val speedWh: Double = 0.0,
    val elevationWh: Double = 0.0,
    val regenWh: Double = 0.0,
    val auxWh: Double = 0.0,
    val tempWh: Double = 0.0,
    val windWh: Double = 0.0,
    val weatherWh: Double = 0.0,
    val urbanWh: Double = 0.0,
    val calibrationWh: Double = 0.0,
) {
    val totalWh: Double
        get() = speedWh + elevationWh + regenWh + auxWh + tempWh + windWh + weatherWh + urbanWh + calibrationWh

    operator fun plus(o: EnergyContributions) = EnergyContributions(
        speedWh + o.speedWh,
        elevationWh + o.elevationWh,
        regenWh + o.regenWh,
        auxWh + o.auxWh,
        tempWh + o.tempWh,
        windWh + o.windWh,
        weatherWh + o.weatherWh,
        urbanWh + o.urbanWh,
        calibrationWh + o.calibrationWh,
    )

    /** Named parts, for the lab screen and exports. */
    fun asMap(): Map<String, Double> = linkedMapOf(
        "speed_wh" to speedWh,
        "elevation_wh" to elevationWh,
        "regen_wh" to regenWh,
        "aux_wh" to auxWh,
        "temp_wh" to tempWh,
        "wind_wh" to windWh,
        "weather_wh" to weatherWh,
        "urban_wh" to urbanWh,
        "calibration_wh" to calibrationWh,
    )
}

/**
 * Physical conditions of one segment, already resolved (forecast, measure or default).
 *
 * @param windSpeedMps wind at 10 m, as forecasts give it; [windFromDeg] where it blows from (0 = north).
 * @param precipitationMmH rain or snow; [snow] true when it falls as snow or lies on the road.
 * @param batteryTempC pack temperature; null when unknown (estimated from the outside temperature then).
 * @param cabinWarmUp the cabin starts cold: the warm-up energy is added to the first segment of the trip.
 * @param packTempC battery temperature for what was learned on this car, read (even unvalidated) or estimated; the
 * physics only uses [batteryTempC].
 */
data class SegmentConditions(
    val outsideTempC: Double,
    val windSpeedMps: Double = 0.0,
    val windFromDeg: Double = Double.NaN,
    val precipitationMmH: Double = 0.0,
    val snow: Boolean = false,
    val batteryTempC: Double? = null,
    val hvacOn: Boolean = true,
    val cabinWarmUp: Boolean = false,
    val packTempC: Double? = null,
)

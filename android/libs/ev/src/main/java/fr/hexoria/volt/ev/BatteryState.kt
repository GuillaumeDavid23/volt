package fr.hexoria.volt.ev

/** Where a value comes from. The UI must show the difference to the driver. */
enum class DataOrigin {
    /** Read from the vehicle (OBD2). */
    MEASURED,

    /** Computed by Volt from a model. */
    ESTIMATED,

    /** Produced by the test simulator, never a real measure. */
    SIMULATED,

    /** Typed by the driver from the dashboard: a fallback, never shown as measured. */
    MANUAL,
}

/**
 * Which kind of source produced a reading. Several can coexist; [PriorityVehicleDataProvider] picks one.
 *
 * @param usableForCalculations whether range, planning and arrival estimates may use it. The car host (Android Auto
 * CarInfo) stays display-only until its values are checked against the dashboard.
 */
enum class TelemetrySource(val usableForCalculations: Boolean, val maxAgeMs: Long) {
    OBD2(true, BatteryState.DEFAULT_MAX_AGE_MS),
    CAR_HOST(false, BatteryState.DEFAULT_MAX_AGE_MS),

    /** A typed value goes stale after [BatteryState.MANUAL_MAX_AGE_MS]; the driver is asked to type it again. */
    MANUAL(true, BatteryState.MANUAL_MAX_AGE_MS),
    SIMULATOR(true, BatteryState.DEFAULT_MAX_AGE_MS),
    UNKNOWN(true, BatteryState.DEFAULT_MAX_AGE_MS),
}

/**
 * Battery snapshot. Every nullable field means "not available": never fill it with a guess.
 *
 * @param timestampMs wall-clock time of the reading, used to detect stale data.
 */
data class BatteryState(
    val socPercent: Double,
    val timestampMs: Long,
    val origin: DataOrigin,
    val energyKwh: Double? = null,
    val sohPercent: Double? = null,
    val packVoltageV: Double? = null,
    val packCurrentA: Double? = null,
    val batteryTempC: Double? = null,
    val outsideTempC: Double? = null,
    val source: TelemetrySource = TelemetrySource.UNKNOWN,
) {
    init {
        require(socPercent in 0.0..100.0) { "SoC out of range: $socPercent" }
    }

    fun ageMs(nowMs: Long): Long = nowMs - timestampMs

    fun isStale(nowMs: Long, maxAgeMs: Long = source.maxAgeMs): Boolean = ageMs(nowMs) > maxAgeMs

    /** Energy left in kWh: measured value if any, otherwise SoC times usable capacity. */
    fun availableEnergyKwh(usableCapacityKwh: Double): Double = energyKwh ?: (socPercent / 100.0 * usableCapacityKwh)

    companion object {
        const val DEFAULT_MAX_AGE_MS = 2 * 60 * 1000L

        /** A manual entry describes the battery at one moment; after 30 min of driving it no longer does. */
        const val MANUAL_MAX_AGE_MS = 30 * 60 * 1000L
    }
}

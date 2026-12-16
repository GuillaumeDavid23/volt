package fr.hexoria.volt.ev

/** Where a value comes from. The UI must show the difference to the driver. */
enum class DataOrigin {
    /** Read from the vehicle (OBD2). */
    MEASURED,

    /** Computed by Volt from a model. */
    ESTIMATED,

    /** Produced by the test simulator, never a real measure. */
    SIMULATED,
}

/**
 * Which kind of source produced a reading. Several can coexist; [PriorityVehicleDataProvider] picks one.
 *
 * @param usableForCalculations whether range, planning and arrival estimates may use it. The car host (Android Auto
 * CarInfo) stays display-only until its values are checked against the dashboard.
 */
enum class TelemetrySource(val usableForCalculations: Boolean) {
    OBD2(true),
    CAR_HOST(false),
    MANUAL(true),
    SIMULATOR(true),
    UNKNOWN(true),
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

    fun isStale(nowMs: Long, maxAgeMs: Long = DEFAULT_MAX_AGE_MS): Boolean = ageMs(nowMs) > maxAgeMs

    /** Energy left in kWh: measured value if any, otherwise SoC times usable capacity. */
    fun availableEnergyKwh(usableCapacityKwh: Double): Double = energyKwh ?: (socPercent / 100.0 * usableCapacityKwh)

    companion object {
        const val DEFAULT_MAX_AGE_MS = 2 * 60 * 1000L
    }
}

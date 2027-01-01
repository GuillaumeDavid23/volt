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

/** How far a reading has been checked. Shown to the driver; only [UNVERIFIED] never reaches calculations. */
enum class DataTrust {
    /** Decoding validated on the car and documented (`PidConfidence.VEHICLE_VALIDATED`). */
    VALIDATED_ON_VEHICLE,

    /** Driver compared it with the dashboard in the OBD lab: provisional, for this vehicle setup only. */
    APPROVED_BY_DRIVER,

    /** Typed by the driver. */
    TYPED_BY_DRIVER,

    /** Computed by VoltNav from the last reliable level and the distance driven since: never a measure. */
    ESTIMATED,

    /** Simulator. */
    SIMULATED,

    /** Nothing checked. */
    UNVERIFIED,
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

    /**
     * [SocEstimator]: last reliable level minus the energy of the distance driven since. Its validity ends when its
     * uncertainty grows too large ([BatteryState.validUntilMs]), not after a fixed age.
     */
    ESTIMATE(true, BatteryState.ESTIMATE_MAX_AGE_MS),

    /** Source not declared by its producer: shown, never used in calculations. Every Volt provider sets its own. */
    UNKNOWN(false, BatteryState.DEFAULT_MAX_AGE_MS),
}

/**
 * Battery snapshot. Every nullable field means "not available": never fill it with a guess.
 *
 * @param timestampMs wall-clock time of the reading, used to detect stale data.
 * @param validUntilMs optional earlier end of validity set by the producer (a manual entry while driving).
 * @param trust how far the value was checked; [DataTrust.APPROVED_BY_DRIVER] values disappear when approval is revoked.
 * @param vehicleId producer's vehicle setup (OBD profile and decoder version), or null.
 * @param uncertaintyPoints estimated error of [socPercent] in SoC points (estimates only); grows with time and
 * distance.
 * @param unseenPoints estimates only: the part of [uncertaintyPoints] that does not come from a drive followed by GPS
 * (the first reading, time without positions, parked). It alone ends the estimate; null when not told apart.
 * @param capacity estimates only: the [BatteryCapacity] of the reliable reading the estimate started from, so its
 * points keep the same kWh value ([BatteryCapacity.of]). Never a measure of its own.
 * @param sourceAtMs estimates only: time of the reliable reading the value was carried from. [timestampMs] is when
 * the estimate was computed; reading it again from a cache never makes the level newer ([sourceTimeMs]).
 * @param toConfirm the car probably charged since and nobody told: this is the level it has if it did not, the lowest
 * it can be. Or it stood for long with VoltNav closed ([SocEstimator.Stood]). Used and shown as to be confirmed, until
 * the driver or the car tells the level.
 * @param packTempReadingC battery temperature as the car answers it, even when its decoding is not validated
 * ([batteryTempC] is): only good to compare trips of the same car, never shown as a checked measure.
 */
data class BatteryState(
    val socPercent: Double,
    val timestampMs: Long,
    val origin: DataOrigin,
    val energyKwh: Double? = null,
    val sohPercent: Double? = null,
    /** [sohPercent] was given by the driver, not read on the car. */
    val sohGiven: Boolean = false,
    val packVoltageV: Double? = null,
    val packCurrentA: Double? = null,
    val batteryTempC: Double? = null,
    val outsideTempC: Double? = null,
    val source: TelemetrySource = TelemetrySource.UNKNOWN,
    val validUntilMs: Long? = null,
    val trust: DataTrust = DataTrust.UNVERIFIED,
    val vehicleId: String? = null,
    val uncertaintyPoints: Double? = null,
    val capacity: BatteryCapacity? = null,
    val sourceAtMs: Long? = null,
    val packTempReadingC: Double? = null,
    val unseenPoints: Double? = null,
    val toConfirm: Boolean = false,
) {
    init {
        require(socPercent in 0.0..100.0) { "SoC out of range: $socPercent" }
    }

    /** How far [socPercent] may be off, in points: a typed level is read on a rounded gauge. 0 when the car says it. */
    val errorPoints: Double
        get() = uncertaintyPoints ?: if (origin == DataOrigin.MANUAL) MANUAL_ERROR_POINTS else 0.0

    fun ageMs(nowMs: Long): Long = nowMs - timestampMs

    /** When the level was last read from the car or typed: what the driver is shown as the level's time. */
    val sourceTimeMs: Long get() = sourceAtMs ?: timestampMs

    /**
     * Too old for calculations: older than [maxAgeMs], past [validUntilMs], or dated in the future by more than
     * [CLOCK_SKEW_MS] (system clock moved back, or a bad timestamp): an age that cannot be trusted is never "fresh".
     */
    fun isStale(nowMs: Long, maxAgeMs: Long = source.maxAgeMs): Boolean {
        val age = ageMs(nowMs)
        return age > maxAgeMs || age < -CLOCK_SKEW_MS || (validUntilMs != null && nowMs > validUntilMs)
    }

    /** Whether range, planning and arrival estimates may use this reading at [nowMs]. */
    fun usableAt(nowMs: Long): Boolean = source.usableForCalculations && !isStale(nowMs)

    /** Energy left in kWh for a vehicle of [nominalUsableKwh]: the one rule of [BatteryCapacity.availableKwh]. */
    fun availableEnergyKwh(nominalUsableKwh: Double): Double =
        BatteryCapacity.of(nominalUsableKwh, this).availableKwh(this)

    companion object {
        const val MANUAL_ERROR_POINTS = 2.0
        const val DEFAULT_MAX_AGE_MS = 2 * 60 * 1000L

        /**
         * A manual entry describes the battery at one moment: parked, it holds 30 min; driving shortens it
         * ([ManualVehicleDataProvider.setDriving]).
         */
        const val MANUAL_MAX_AGE_MS = 30 * 60 * 1000L

        /** Hard cap for an estimate; its uncertainty usually ends it earlier. */
        const val ESTIMATE_MAX_AGE_MS = 6 * 60 * 60 * 1000L

        /** Tolerated difference between the producer's clock and ours (the phone clock is the only one today). */
        const val CLOCK_SKEW_MS = 5_000L
    }
}

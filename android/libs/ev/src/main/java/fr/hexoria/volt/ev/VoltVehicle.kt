package fr.hexoria.volt.ev

import kotlin.math.roundToInt

/** See [VoltVehicle.telemetryStatus]. */
enum class TelemetryStatus {
    /** No adapter or simulator configured: VoltNav has no battery level. */
    NO_SOURCE,

    /** A source is configured but has not produced a trusted battery level yet. */
    WAITING,

    /** Fresh measure from the car. */
    LIVE_MEASURED,

    /** Fresh value from the simulator, never a measure. */
    LIVE_SIMULATED,

    /** Value typed by the driver, less than [BatteryState.MANUAL_MAX_AGE_MS] old. */
    MANUAL,

    /** Last value too old: shown with its age and a "?", estimates that depend on it are hidden. */
    STALE,
}

/**
 * Process-wide vehicle state shared by the phone UI and Android Auto.
 * The app picks the provider (OBD adapter or simulator) at startup; screens only read from here.
 */
object VoltVehicle {
    @JvmStatic
    var profile: VehicleProfile = VehicleProfile.PEUGEOT_E208_2020
        private set

    @JvmStatic
    var estimator = EnergyConsumptionEstimator(profile)
        private set

    @JvmStatic
    var provider: VehicleDataProvider? = null
        private set

    @JvmStatic
    fun use(newProvider: VehicleDataProvider?, newProfile: VehicleProfile = profile) {
        provider?.stop()
        if (newProfile != profile) {
            profile = newProfile
            estimator = EnergyConsumptionEstimator(newProfile, estimator.correctionFactor)
        }
        provider = newProvider
        newProvider?.start()
    }

    /** Restores the learned consumption factor saved from earlier trips. */
    @JvmStatic
    fun restoreCorrectionFactor(factor: Double) {
        estimator = EnergyConsumptionEstimator(profile, factor)
    }

    /**
     * Where the battery level shown to the driver comes from right now. Every consumer (range, planner, arrival
     * estimate, phone UI, Android Auto) reads [freshBattery]; this only names the situation for the UI.
     */
    @JvmStatic
    @JvmOverloads
    fun telemetryStatus(nowMs: Long = System.currentTimeMillis()): TelemetryStatus {
        val source = provider ?: return TelemetryStatus.NO_SOURCE
        source.refresh()
        val battery = source.lastBattery ?: return TelemetryStatus.WAITING
        if (!battery.source.usableForCalculations) return TelemetryStatus.WAITING
        return when {
            battery.isStale(nowMs) -> TelemetryStatus.STALE
            battery.origin == DataOrigin.SIMULATED -> TelemetryStatus.LIVE_SIMULATED
            battery.origin == DataOrigin.MANUAL -> TelemetryStatus.MANUAL
            else -> TelemetryStatus.LIVE_MEASURED
        }
    }

    /**
     * Last battery reading usable for calculations, or null when none, stale ([BatteryState.isStale]) or from a
     * source that is display-only ([TelemetrySource.usableForCalculations]).
     */
    @JvmStatic
    @JvmOverloads
    fun freshBattery(nowMs: Long = System.currentTimeMillis()): BatteryState? {
        val source = provider ?: return null
        source.refresh()
        return source.lastBattery?.takeIf { it.usableAt(nowMs) }
    }

    /**
     * Estimated SoC at arrival for the remaining part of a route, or null without fresh battery data or with
     * inputs that are not usable numbers. The result is negative when the battery runs out before arrival.
     */
    @JvmStatic
    @JvmOverloads
    fun arrivalSocPercent(remainingKm: Double, remainingS: Double, nowMs: Long = System.currentTimeMillis()): Double? {
        val battery = freshBattery(nowMs) ?: return null
        if (!isUsable(remainingKm) || !isUsable(remainingS)) return null
        if (remainingKm == 0.0 || remainingS == 0.0) return battery.socPercent
        val avgSpeed = remainingKm / (remainingS / 3600)
        val kwh = estimator.segmentKwh(RouteSegment(remainingKm, avgSpeed))
        return (battery.socPercent - kwh / profile.usableCapacityKwh * 100).takeIf { it.isFinite() }
    }

    /**
     * What the navigation screens may show about the destination, or null without fresh battery data.
     *
     * @param chargingStopsAhead charging stops planned by Volt are still ahead on the route; the arrival SoC then
     * depends on charging and is not estimated.
     */
    @JvmStatic
    @JvmOverloads
    fun arrivalEstimate(
        remainingKm: Double,
        remainingS: Double,
        chargingStopsAhead: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): ArrivalEstimate? {
        val battery = freshBattery(nowMs) ?: return null
        val simulated = battery.origin == DataOrigin.SIMULATED
        if (chargingStopsAhead) return ArrivalEstimate.ChargingPlanned(simulated)
        val arrival = arrivalSocPercent(remainingKm, remainingS, nowMs) ?: return null
        return ArrivalEstimate.of(arrival, battery.socPercent, simulated)
    }

    /** Estimated range in km at a typical mixed speed, or null without fresh battery data. */
    @JvmStatic
    @JvmOverloads
    fun rangeKm(nowMs: Long = System.currentTimeMillis()): Double? {
        val battery = freshBattery(nowMs) ?: return null
        val kwhPer100 = estimator.segmentKwh(RouteSegment(100.0, RANGE_SPEED_KMH))
        return battery.availableEnergyKwh(profile.usableCapacityKwh) / kwhPer100 * 100
    }

    /**
     * Short label for small screens: "62 %", "62 % → 18 %", "62 % → ⚠ 8 %" (low), "62 % → ⚠ −12 %" (battery runs
     * out) or "62 % → ⚡" (charging planned). Simulated data gets a "SIM" tag, a stale reading is shown with "?" and
     * no arrival, so it can never pass for a live measure.
     */
    @JvmStatic
    @JvmOverloads
    fun shortLabel(arrival: ArrivalEstimate? = null, nowMs: Long = System.currentTimeMillis()): String? {
        provider?.refresh()
        val battery = provider?.lastBattery ?: return null
        val stale = !battery.usableAt(nowMs)
        val now = "${battery.socPercent.roundToInt()} %" + if (stale) " ?" else ""
        val tag = when (battery.origin) {
            DataOrigin.SIMULATED -> "SIM "
            DataOrigin.MANUAL -> "✎ "
            else -> ""
        }
        val suffix = if (stale || arrival == null) "" else arrivalSuffix(arrival)
        return tag + now + suffix
    }

    private fun arrivalSuffix(arrival: ArrivalEstimate): String = when (arrival) {
        is ArrivalEstimate.ChargingPlanned -> " → ⚡"
        is ArrivalEstimate.Ok -> " → ${percent(arrival.socPercent)}"
        is ArrivalEstimate.Low -> " → ⚠ ${percent(arrival.socPercent)}"
        is ArrivalEstimate.Insufficient -> " → ⚠ ${percent(arrival.socPercent)}"
    }

    /** Whole percent with a real minus sign, so a deficit never reads as 0 %. */
    @JvmStatic
    fun percent(value: Double): String {
        val rounded = value.roundToInt()
        return if (value < 0 && rounded == 0) {
            "−0 %"
        } else if (rounded < 0) {
            "−${-rounded} %"
        } else {
            "$rounded %"
        }
    }

    private fun isUsable(value: Double) = value.isFinite() && value >= 0

    private const val RANGE_SPEED_KMH = 80.0
}

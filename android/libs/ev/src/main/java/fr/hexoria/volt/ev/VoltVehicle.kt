package fr.hexoria.volt.ev

import kotlin.math.roundToInt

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

    /** Last battery reading, or null when none or older than [BatteryState.DEFAULT_MAX_AGE_MS]. */
    @JvmStatic
    @JvmOverloads
    fun freshBattery(nowMs: Long = System.currentTimeMillis()): BatteryState? =
        provider?.lastBattery?.takeUnless { it.isStale(nowMs) }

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
     * Short label for small screens: "62 %", "62 % → ≈ 18 %", "62 % → ⚠ ≈ 8 %" (low), "62 % → ⚠ ≈ −12 %"
     * (battery runs out) or "62 % → ⚡" (charging planned). Simulated data gets a "SIM" tag, a stale reading is
     * shown with "?" and no arrival, so it can never pass for a live measure.
     */
    @JvmStatic
    @JvmOverloads
    fun shortLabel(arrival: ArrivalEstimate? = null, nowMs: Long = System.currentTimeMillis()): String? {
        val battery = provider?.lastBattery ?: return null
        val stale = battery.isStale(nowMs)
        val now = "${battery.socPercent.roundToInt()} %" + if (stale) " ?" else ""
        val tag = if (battery.origin == DataOrigin.SIMULATED) "SIM " else ""
        val suffix = if (stale || arrival == null) "" else arrivalSuffix(arrival)
        return tag + now + suffix
    }

    private fun arrivalSuffix(arrival: ArrivalEstimate): String = when (arrival) {
        is ArrivalEstimate.ChargingPlanned -> " → ⚡"

        // "≈": the arrival level is always an estimate, even from a measured starting level.
        is ArrivalEstimate.Ok -> " → ≈ ${percent(arrival.socPercent)}"

        is ArrivalEstimate.Low -> " → ⚠ ≈ ${percent(arrival.socPercent)}"

        is ArrivalEstimate.Insufficient -> " → ⚠ ≈ ${percent(arrival.socPercent)}"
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

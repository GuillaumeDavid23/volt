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

    /** Estimated SoC at arrival for the remaining part of a route, or null without fresh battery data. */
    @JvmStatic
    @JvmOverloads
    fun arrivalSocPercent(remainingKm: Double, remainingS: Double, nowMs: Long = System.currentTimeMillis()): Double? {
        val battery = freshBattery(nowMs) ?: return null
        if (remainingKm <= 0 || remainingS <= 0) return battery.socPercent
        val avgSpeed = remainingKm / (remainingS / 3600)
        val kwh = estimator.segmentKwh(RouteSegment(remainingKm, avgSpeed))
        return battery.socPercent - kwh / profile.usableCapacityKwh * 100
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
     * Short label for small screens: "62 %" or "62 % → 18 %". Simulated data gets a "SIM" tag,
     * a stale reading is shown with "?" so it can never pass for a live measure.
     */
    @JvmStatic
    @JvmOverloads
    fun shortLabel(arrivalSoc: Double? = null, nowMs: Long = System.currentTimeMillis()): String? {
        val battery = provider?.lastBattery ?: return null
        val stale = battery.isStale(nowMs)
        val now = "${battery.socPercent.roundToInt()} %" + if (stale) " ?" else ""
        val tag = if (battery.origin == DataOrigin.SIMULATED) "SIM " else ""
        val arrival = if (arrivalSoc != null && !stale) " → ${arrivalSoc.coerceAtLeast(0.0).roundToInt()} %" else ""
        return tag + now + arrival
    }

    private const val RANGE_SPEED_KMH = 80.0
}

package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.range.RangeEstimate
import fr.hexoria.volt.ev.range.RangeEstimator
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

    /** Computed from the last reliable level and the distance driven since ([SocEstimator]), never a measure. */
    ESTIMATED,

    /** Last known value too old or too uncertain: shown with its age and a "?", estimates that depend on it hidden. */
    STALE,
}

/**
 * Process-wide vehicle state shared by the phone UI and Android Auto.
 * The app picks the provider (OBD adapter or simulator) at startup; screens only read from here.
 */
object VoltVehicle {
    @JvmStatic
    var profile: VehicleProfile = VehicleProfile.GENERIC_EV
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
            // What was learned on another vehicle never carries over: the app restores this one's factor.
            profile = newProfile
            estimator = EnergyConsumptionEstimator(newProfile)
            consumptionLearned = false
        }
        provider = newProvider
        newProvider?.start()
    }

    /**
     * Whether the estimator's factor rests on real driving of this vehicle: the range then uses that consumption
     * instead of the mild-to-cold weather band ([fr.hexoria.volt.ev.range.RangeEstimator]).
     */
    @JvmStatic
    var consumptionLearned: Boolean = false
        private set

    /** Applies the consumption factor learned on the current vehicle's trips (1.0 = model as is, nothing learned). */
    @JvmStatic
    fun restoreCorrectionFactor(factor: Double) {
        estimator = EnergyConsumptionEstimator(profile, factor)
        consumptionLearned = factor != 1.0
    }

    /**
     * Where the battery level shown to the driver comes from right now. Every consumer (range, planner, arrival
     * estimate, phone UI, Android Auto) reads [freshBattery]; this only names the situation for the UI.
     */
    @JvmStatic
    @JvmOverloads
    fun telemetryStatus(nowMs: Long = System.currentTimeMillis()): TelemetryStatus = snapshot(nowMs = nowMs).status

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
     * Everything a screen needs about the battery, read **once** from the provider: the reading, whether it may be
     * used, the status and the estimates computed from that same reading. Prefer it to several calls to
     * [freshBattery], [arrivalEstimate] or [telemetryStatus], whose source may change between two reads.
     *
     * @param remainingKm remaining route length, or null outside navigation (no arrival estimate then).
     */
    @JvmStatic
    @JvmOverloads
    fun snapshot(
        remainingKm: Double? = null,
        remainingS: Double? = null,
        chargingStopsAhead: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): VehicleTelemetry {
        // Vehicle model and estimator read once too: a profile switch mid-way cannot mix two cars.
        val model = Model(profile, estimator, consumptionLearned)
        val source = provider
            ?: return VehicleTelemetry(
                nowMs,
                TelemetryStatus.NO_SOURCE,
                ConnectionState.DISCONNECTED,
                null,
                false,
                null,
                null,
                model.profile,
            )
        source.refresh()
        val read = (source as? BaseVehicleDataProvider)?.snapshot
            ?: TelemetrySnapshot(source.connectionState, source.lastBattery)
        val battery = read.battery
        val usable = battery?.usableAt(nowMs) == true
        val status = when {
            battery == null || !battery.source.usableForCalculations -> TelemetryStatus.WAITING
            battery.isStale(nowMs) -> TelemetryStatus.STALE
            battery.origin == DataOrigin.SIMULATED -> TelemetryStatus.LIVE_SIMULATED
            battery.origin == DataOrigin.MANUAL -> TelemetryStatus.MANUAL
            battery.origin == DataOrigin.ESTIMATED -> TelemetryStatus.ESTIMATED
            else -> TelemetryStatus.LIVE_MEASURED
        }
        val fresh = battery?.takeIf { usable }
        val arrival = if (fresh != null && remainingKm != null && remainingS != null) {
            model.arrival(fresh, remainingKm, remainingS, chargingStopsAhead)
        } else {
            null
        }
        return VehicleTelemetry(
            nowMs,
            status,
            read.state,
            battery,
            usable,
            arrival,
            fresh?.let(model::range),
            model.profile,
        )
    }

    /**
     * Estimated SoC at arrival for the remaining part of a route, or null without fresh battery data or with
     * inputs that are not usable numbers. The result is negative when the battery runs out before arrival.
     */
    @JvmStatic
    @JvmOverloads
    fun arrivalSocPercent(remainingKm: Double, remainingS: Double, nowMs: Long = System.currentTimeMillis()): Double? =
        freshBattery(nowMs)?.let { arrivalSocFor(it, remainingKm, remainingS) }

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
    ): ArrivalEstimate? = freshBattery(nowMs)?.let { arrivalFor(it, remainingKm, remainingS, chargingStopsAhead) }

    /**
     * Vehicle model for charge planning: [profile] with the usable capacity this battery really has, when a fresh
     * reading shows less than the new-battery figure (checked energy, or SoH): the planner converts kWh into
     * percent with it, so an aged battery is never planned as new. Never more than [profile]'s capacity.
     */
    @JvmStatic
    @JvmOverloads
    fun planningProfile(nowMs: Long = System.currentTimeMillis()): VehicleProfile {
        val p = profile
        val battery = freshBattery(nowMs) ?: return p
        val capacity = RangeEstimator.capacityKwh(battery, p.usableCapacityKwh)
        return if (capacity.isFinite() && capacity > 0 && capacity < p.usableCapacityKwh) {
            p.copy(usableCapacityKwh = capacity)
        } else {
            p
        }
    }

    /** VoltNav's range in km ([RangeEstimator]), or null without fresh battery data. */
    @JvmStatic
    @JvmOverloads
    fun rangeKm(nowMs: Long = System.currentTimeMillis()): Double? = freshBattery(nowMs)?.let(::rangeFor)?.km

    private fun arrivalSocFor(battery: BatteryState, remainingKm: Double, remainingS: Double): Double? =
        Model(profile, estimator, consumptionLearned).arrivalSoc(battery, remainingKm, remainingS)

    private fun arrivalFor(
        battery: BatteryState,
        remainingKm: Double,
        remainingS: Double,
        chargingStopsAhead: Boolean,
    ) = Model(profile, estimator, consumptionLearned).arrival(battery, remainingKm, remainingS, chargingStopsAhead)

    private fun rangeFor(battery: BatteryState): RangeEstimate? =
        Model(profile, estimator, consumptionLearned).range(battery)

    /** One vehicle model and its estimator, so every estimate of a snapshot uses the same car. */
    private class Model(val profile: VehicleProfile, val estimator: EnergyConsumptionEstimator, val learned: Boolean) {
        fun arrivalSoc(battery: BatteryState, remainingKm: Double, remainingS: Double): Double? {
            if (!isUsable(remainingKm) || !isUsable(remainingS)) return null
            if (remainingKm == 0.0 || remainingS == 0.0) return battery.socPercent
            val avgSpeed = remainingKm / (remainingS / 3600)
            val kwh = estimator.segmentKwh(RouteSegment(remainingKm, avgSpeed))
            return (battery.socPercent - kwh / RangeEstimator.capacityKwh(battery, profile.usableCapacityKwh) * 100)
                .takeIf { it.isFinite() }
        }

        fun arrival(
            battery: BatteryState,
            remainingKm: Double,
            remainingS: Double,
            chargingStopsAhead: Boolean,
        ): ArrivalEstimate? {
            val simulated = battery.origin == DataOrigin.SIMULATED
            if (chargingStopsAhead) return ArrivalEstimate.ChargingPlanned(simulated)
            val arrival = arrivalSoc(battery, remainingKm, remainingS) ?: return null
            return ArrivalEstimate.of(arrival, battery.socPercent, simulated)
        }

        fun range(battery: BatteryState): RangeEstimate? =
            RangeEstimator.estimate(battery, profile.usableCapacityKwh, estimator, learned)
    }

    /**
     * Short label for small screens: "62 %", "62 % → ≈ 18 %", "62 % → ⚠ ≈ 8 %" (low), "62 % → ⚠ ≈ −12 %"
     * (battery runs out) or "62 % → ⚡" (charging planned). Simulated data gets a "SIM" tag, a stale reading is
     * shown with "?" and no arrival, so it can never pass for a live measure.
     */
    @JvmStatic
    @JvmOverloads
    fun shortLabel(arrival: ArrivalEstimate? = null, nowMs: Long = System.currentTimeMillis()): String? =
        shortLabelOf(snapshot(nowMs = nowMs).copy(arrival = arrival))

    /** [shortLabel] from one [snapshot]: the tag, the "?" and the arrival come from the same reading. */
    @JvmStatic
    fun shortLabelOf(t: VehicleTelemetry): String? {
        val battery = t.battery ?: return null
        val now = "${battery.socPercent.roundToInt()} %" + if (t.usable) "" else " ?"
        val tag = when (battery.origin) {
            DataOrigin.SIMULATED -> "SIM "
            DataOrigin.MANUAL -> "✎ "
            DataOrigin.ESTIMATED -> "≈ "
            else -> ""
        }
        val arrival = t.arrival
        val suffix = if (!t.usable || arrival == null) "" else arrivalSuffix(arrival)
        return tag + now + suffix
    }

    /**
     * Android Auto name (PR #7) of [shortLabelOf] (PR #9): one implementation, so the "≈" tag of an estimated level
     * is never lost on the car screen.
     */
    @JvmStatic
    fun shortLabel(telemetry: VehicleTelemetry): String? = shortLabelOf(telemetry)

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
}

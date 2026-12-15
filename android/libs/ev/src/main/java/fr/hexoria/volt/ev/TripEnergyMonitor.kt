package fr.hexoria.volt.ev

/**
 * Follows a navigated trip and feeds the estimator's correction factor with what the battery really used.
 *
 * Only MEASURED readings count: simulated or estimated data never trains the model. A SoC rise means the car
 * charged, which closes the current leg (learned on its own) and starts a new one.
 */
class TripEnergyMonitor(
    private val segments: List<RouteSegment>,
    private val estimator: EnergyConsumptionEstimator,
    private val capacityKwh: Double,
    private val conditions: TripConditions = TripConditions(),
) {
    private var legStartSoc = Double.NaN
    private var legStartKm = 0.0
    private var lastSoc = Double.NaN
    private var lastKm = 0.0

    /** Number of legs that updated the model so far. */
    var learnedLegs = 0
        private set

    /** A new battery reading [kmDriven] along the route. */
    fun onReading(battery: BatteryState, kmDriven: Double) {
        if (battery.origin != DataOrigin.MEASURED) {
            legStartSoc = Double.NaN
            lastSoc = Double.NaN
            return
        }
        if (lastSoc.isFinite() && battery.socPercent > lastSoc + CHARGE_JUMP_PERCENT) closeLeg()
        if (!legStartSoc.isFinite()) {
            legStartSoc = battery.socPercent
            legStartKm = kmDriven
        }
        lastSoc = battery.socPercent
        lastKm = kmDriven
    }

    /** Trip over (arrived or navigation stopped): learns from the last leg. */
    fun finish() = closeLeg()

    private fun closeLeg() {
        val km = lastKm - legStartKm
        if (legStartSoc.isFinite() && km > 0) {
            val measured = (legStartSoc - lastSoc) / 100 * capacityKwh
            val predicted = RouteProfile(segments, estimator, conditions).kwhBetween(legStartKm, lastKm)
            val before = estimator.correctionFactor
            estimator.learn(predicted, measured, km)
            if (estimator.correctionFactor != before) learnedLegs++
        }
        legStartSoc = Double.NaN
        lastSoc = Double.NaN
    }

    private companion object {
        /** BMS SoC jitters by a fraction of a percent; a real charge adds more. */
        const val CHARGE_JUMP_PERCENT = 1.0
    }
}

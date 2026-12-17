package fr.hexoria.volt.ev.alerts

import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VehicleProfile
import kotlin.math.max

/** Battery points used to drive a distance, from one consumption model read once per evaluation. */
fun interface SocModel {
    /** Points of SoC used to drive [km] in [seconds], or null when the inputs are not usable numbers. */
    fun socUsedPercent(km: Double, seconds: Double): Double?
}

/**
 * [SocModel] of a vehicle profile and its learned estimator, at the average speed of the leg.
 *
 * @param inTripRatio observed over predicted consumption on this trip so far
 * ([fr.hexoria.volt.ev.energy.InTripEnergy]).
 */
class EstimatorSocModel @JvmOverloads constructor(
    private val profile: VehicleProfile,
    private val estimator: EnergyConsumptionEstimator,
    private val inTripRatio: Double = 1.0,
) : SocModel {
    override fun socUsedPercent(km: Double, seconds: Double): Double? {
        val finite = km.isFinite() && seconds.isFinite()
        if (!finite || km < 0 || seconds <= 0) return null
        if (km == 0.0) return 0.0
        val speed = (km / (seconds / S_PER_H)).coerceIn(MIN_SPEED_KMH, MAX_SPEED_KMH)
        val used = estimator.segmentKwh(RouteSegment(km, speed)) * inTripRatio / profile.usableCapacityKwh * PERCENT
        return used.takeIf { it.isFinite() && it >= 0 }
    }

    private companion object {
        const val S_PER_H = 3600.0
        const val PERCENT = 100.0
        const val MIN_SPEED_KMH = 5.0
        const val MAX_SPEED_KMH = 200.0
    }
}

/** How worrying the battery outlook at the end of the current leg is, from least to most. */
enum class OutlookLevel {
    OK,

    /** Information: the estimate is above the reserve, but its uncertainty reaches below it. */
    ADVISED,

    /** Recommendation: the estimate itself is below the reserve. */
    RECOMMENDED,

    /** Urgency: the estimate says the battery runs out before the end of the leg. */
    NEEDED,
}

/**
 * Estimated battery at the end of the current leg (next planned charging stop, or the destination).
 *
 * @param socAtEnd estimated SoC at the end of the leg, negative when the battery runs out first.
 * @param marginPercent uncertainty of that estimate, in points of SoC.
 */
data class LegOutlook(
    val level: OutlookLevel,
    val socAtEnd: Double,
    val marginPercent: Double,
    val reservePercent: Double,
)

/**
 * Anticipates charging instead of waiting for a negative arrival estimate: compares the estimated SoC at the end
 * of the leg with the driver's reserve, widened by the uncertainty of the estimate.
 */
object ChargeOutlook {
    /** Share of the energy still to drive that the estimate may be wrong by (wind, speed, heating, model). */
    const val UNCERTAINTY_SHARE = 0.15

    /** Floor of the margin, in points, for short legs. */
    const val MIN_MARGIN_PERCENT = 2.0

    /** Extra margin for a battery level typed by the driver (dashboard reading, rounded). */
    const val MANUAL_READING_MARGIN_PERCENT = 5.0

    /**
     * @param usedPercent points of SoC the leg will use, from a [SocModel].
     * @param readingMarginPercent uncertainty of the current reading itself (0 for a measure).
     * @return null when the inputs are not usable numbers.
     */
    fun evaluate(
        socNow: Double,
        usedPercent: Double,
        reservePercent: Double,
        readingMarginPercent: Double = 0.0,
    ): LegOutlook? {
        if (!socNow.isFinite() || !usedPercent.isFinite() || usedPercent < 0) return null
        val end = socNow - usedPercent
        val margin = max(MIN_MARGIN_PERCENT, usedPercent * UNCERTAINTY_SHARE) + readingMarginPercent
        val level = when {
            end < 0 -> OutlookLevel.NEEDED
            end < reservePercent -> OutlookLevel.RECOMMENDED
            end - margin < reservePercent -> OutlookLevel.ADVISED
            else -> OutlookLevel.OK
        }
        return LegOutlook(level, end, margin, reservePercent)
    }
}

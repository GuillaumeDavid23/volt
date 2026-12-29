package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.VehicleProfile
import kotlin.math.abs
import kotlin.math.max

/** How long a planned charge takes when the car gets there with another level than planned. */
object ChargeStay {
    /** Closer to the plan than this, the estimate is only moving: the planned time stays, or the arrival flickers. */
    const val SAME_POINTS = 3.0

    /**
     * Seconds at [stop] up to its planned level when the car arrives with [arrivalPercent], plugging in and the meal
     * included; as planned when that level is unknown or about the planned one.
     */
    fun seconds(stop: ChargeStop, arrivalPercent: Double?, profile: VehicleProfile): Double {
        val from = arrivalPercent?.takeIf { it.isFinite() }?.coerceIn(0.0, FULL) ?: return stop.chargeTimeS
        if (abs(from - stop.arrivalSocPercent) < SAME_POINTS) return stop.chargeTimeS
        val kw = stop.stationOnRoute.station.powerForKw(profile)
        if (kw <= 0) return stop.chargeTimeS
        val curveS = profile.dcCurve.chargeTimeS(from, stop.departureSocPercent, profile.usableCapacityKwh, kw)
        return max(curveS + PlannerPreferences().stopOverheadS, stop.meal?.stayS ?: 0.0)
    }

    private const val FULL = 100.0
}

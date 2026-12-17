package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.TripConditions
import fr.hexoria.volt.ev.VehicleProfile
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** One part of the trip between two stops, as the final route really drives it. Levels in %. */
data class Leg(
    val startKm: Double,
    val endKm: Double,
    val kwh: Double,
    val socStart: Double,
    val socArrival: Double,
    /** Charging stop at the end of the leg, null for the destination. */
    val stop: ChargeStop?,
    /** Level to leave the stop with: enough for the next leg and its margin. Null for the destination. */
    val chargeTo: Double?,
    val chargeTimeS: Double,
) {
    val km: Double get() = endKm - startKm
}

/** Leg by leg energy of the route with its charging stops. */
data class PlanCheckResult(
    val legs: List<Leg>,
    /** Every arrival keeps at least [PlanCheck.HARD_FLOOR_PERCENT] and no charge goes past the allowed maximum. */
    val feasible: Boolean,
    /** Every arrival also keeps the planner's margins. */
    val comfortable: Boolean,
    /** Largest shortfall against the margins, in points; 0 when comfortable. */
    val shortfallPercent: Double,
) {
    val arrivalSocPercent: Double get() = legs.last().socArrival
    val chargeTimeS: Double get() = legs.sumOf { it.chargeTimeS }
}

/**
 * Checks a charging plan on the route built through its stops. The planner works on the route without stops and
 * estimates detours from straight lines; the rebuilt route has the real ones (exits, the other side of a motorway,
 * U-turns). Each leg is recomputed from its start level, and each stop charges just enough for the next leg and
 * its margin. A plan is never called feasible only because charging stops are on the route.
 */
object PlanCheck {
    /** Below this at a charger or at the destination, the plan is not feasible, margins or not. */
    const val HARD_FLOOR_PERCENT = 5.0

    /**
     * [route] is the final route, [stopKm] the distance from its start to each of [stops], in the same order.
     */
    @Suppress("LongParameterList")
    fun run(
        route: List<RouteSegment>,
        stopKm: List<Double>,
        stops: List<ChargeStop>,
        startSocPercent: Double,
        profile: VehicleProfile,
        estimator: EnergyConsumptionEstimator,
        prefs: PlannerPreferences = PlannerPreferences(),
        conditions: TripConditions = TripConditions(),
    ): PlanCheckResult {
        require(stopKm.size == stops.size) { "One position per stop" }
        val cumKm = DoubleArray(route.size + 1)
        val cumKwh = DoubleArray(route.size + 1)
        route.forEachIndexed { i, s ->
            cumKm[i + 1] = cumKm[i] + s.lengthKm
            cumKwh[i + 1] = cumKwh[i] + estimator.segmentKwh(s, conditions)
        }
        fun kwhAt(km: Double) = interpolate(cumKm, cumKwh, km)
        val marks = listOf(0.0) + stopKm + cumKm.last()
        val legs = ArrayList<Leg>()
        var soc = startSocPercent
        var feasible = true
        var shortfall = 0.0
        for (i in 0 until marks.lastIndex) {
            val kwh = kwhAt(marks[i + 1]) - kwhAt(marks[i])
            val arrival = soc - kwh / profile.usableCapacityKwh * 100
            val stop = stops.getOrNull(i)
            val reserve = when {
                stop == null -> prefs.arrivalMinSocPercent
                i == 0 -> prefs.firstLegMinSocPercent ?: prefs.stationMinSocPercent
                else -> prefs.stationMinSocPercent
            }
            if (arrival < HARD_FLOOR_PERCENT) feasible = false
            shortfall = max(shortfall, reserve - arrival)
            if (stop == null) {
                legs += Leg(marks[i], marks[i + 1], kwh, soc, arrival, null, null, 0.0)
                break
            }
            val nextKwh = kwhAt(marks[i + 2]) - kwhAt(marks[i + 1])
            val nextReserve = if (i + 1 == stops.size) prefs.arrivalMinSocPercent else prefs.stationMinSocPercent
            val needed = ceil(nextKwh / profile.usableCapacityKwh * 100 + nextReserve)
            if (needed > prefs.maxChargeSocPercent) feasible = false
            val target = min(max(needed, arrival), max(prefs.maxChargeSocPercent, arrival))
            val power = min(stop.stationOnRoute.station.maxPowerKw, profile.dcCurve.peakKw)
            val chargeS = if (target > arrival) {
                profile.dcCurve.chargeTimeS(arrival.coerceAtLeast(0.0), target, profile.usableCapacityKwh, power) +
                    prefs.stopOverheadS
            } else {
                0.0
            }
            legs += Leg(marks[i], marks[i + 1], kwh, soc, arrival, stop, target, chargeS)
            soc = target
        }
        return PlanCheckResult(legs, feasible, shortfall <= 0.0, max(shortfall, 0.0))
    }

    private fun interpolate(xs: DoubleArray, ys: DoubleArray, x: Double): Double {
        val found = xs.binarySearch(x)
        val i = if (found >= 0) found else -found - 1
        if (i <= 0) return ys[0]
        if (i >= xs.size) return ys.last()
        val span = xs[i] - xs[i - 1]
        val t = if (span > 0) min((x - xs[i - 1]) / span, 1.0) else 1.0
        return ys[i - 1] + (ys[i] - ys[i - 1]) * t
    }
}

package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.TripConditions
import fr.hexoria.volt.ev.VehicleProfile
import kotlin.math.max
import kotlin.math.min

/** How the predicted level compares with the driver's reserve, once the model's spread is counted. */
enum class EnergyBandClass {
    /** Predicted level minus the spread stays at or above the reserve. */
    COMFORTABLE,

    /** The band [level − spread, level + spread] contains the reserve. */
    NEAR_RESERVE,

    /** Predicted level plus the spread is below the reserve. */
    BELOW_RESERVE,
}

/** A stretch [startKm, endKm] of the route, in km from its start, and its class. */
data class EnergyBand(val startKm: Double, val endKm: Double, val kind: EnergyBandClass)

/**
 * Experimental coloring of the route line by energy (off by default). Built only from what the trip preparation
 * already computed for the route shown: its leg by leg check ([PlanCheckResult], starting levels and charges of the
 * existing plan), the energy model's central energy and spread per segment ([EnergyConsumptionEstimator.segmentKwh],
 * [EnergyConsumptionEstimator.planningMarginKwh], the same figures [PlanCheck] adds up) and the reserves the driver
 * configured. No threshold of its own: a class only compares the level and its spread with the reserve.
 *
 * Each segment takes the class of the level at its end (the lowest point of a stretch that only consumes), so a
 * stretch is never shown better than the model expects. After a planned charge, the next leg starts from the level
 * the plan charges to, with no spread carried over (as [PlanCheck] counts it).
 */
object EnergyColoring {
    /**
     * Bands covering the whole route, or null when there is nothing honest to show: no physics prediction (legacy
     * engine, no spread), no segments, no check, or a check made on another route than [route].
     */
    @Suppress("LongParameterList", "ReturnCount")
    @JvmStatic
    fun bands(
        route: List<RouteSegment>,
        check: PlanCheckResult?,
        profile: VehicleProfile,
        estimator: EnergyConsumptionEstimator,
        configured: PlannerPreferences,
        conditions: TripConditions = TripConditions(),
    ): List<EnergyBand>? {
        if (check == null || check.legs.isEmpty() || route.isEmpty()) return null
        if (estimator.physics == null || profile.usableCapacityKwh <= 0) return null
        val routeKm = route.sumOf { it.lengthKm }
        if (!TripPreparation.sameRoute(check.legs.last().endKm, routeKm)) return null

        val out = ArrayList<EnergyBand>()
        val pointsPerKwh = 100 / profile.usableCapacityKwh
        check.legs.forEachIndexed { i, leg ->
            val reserve = if (leg.stop != null) configured.stationMinSocPercent else configured.arrivalMinSocPercent
            // The last leg runs to the end of the route as built, even if the check's figure is a few metres off.
            val legEnd = if (i == check.legs.lastIndex) max(leg.endKm, routeKm) else leg.endKm
            var level = leg.socStart
            var spread = 0.0
            forEachPart(route, leg.startKm, legEnd) { segment, from, to, share ->
                level -= estimator.segmentKwh(segment, conditions) * share * pointsPerKwh
                spread += estimator.planningMarginKwh(segment, conditions) * share * pointsPerKwh
                out.append(from, to, classify(level, spread, reserve))
            }
        }
        return out.takeIf { it.isNotEmpty() }
    }

    /** Calls [action] with each part of [route] inside [startKm, endKm] and its share of the segment. */
    private inline fun forEachPart(
        route: List<RouteSegment>,
        startKm: Double,
        endKm: Double,
        action: (RouteSegment, Double, Double, Double) -> Unit,
    ) {
        var segStart = 0.0
        for (segment in route) {
            val segEnd = segStart + segment.lengthKm
            val from = max(segStart, startKm)
            val to = min(segEnd, endKm)
            if (to > from && segment.lengthKm > 0) action(segment, from, to, (to - from) / segment.lengthKm)
            segStart = segEnd
        }
    }

    /** Adds a band, merged with the previous one when of the same class. */
    private fun MutableList<EnergyBand>.append(start: Double, end: Double, kind: EnergyBandClass) {
        val last = lastOrNull()
        if (last != null && last.kind == kind) {
            this[lastIndex] = last.copy(endKm = end)
        } else {
            add(EnergyBand(start, end, kind))
        }
    }

    /** Class of a [level] known to ± [spread] points against the driver's [reserve], all in % of the battery. */
    @JvmStatic
    fun classify(level: Double, spread: Double, reserve: Double): EnergyBandClass = when {
        level - spread >= reserve -> EnergyBandClass.COMFORTABLE
        level + spread < reserve -> EnergyBandClass.BELOW_RESERVE
        else -> EnergyBandClass.NEAR_RESERVE
    }

    /** Flat [startM, endM, class ordinal] per band, the form the map engine takes. */
    @JvmStatic
    fun toFlatMeters(bands: List<EnergyBand>): DoubleArray {
        val out = DoubleArray(bands.size * 3)
        bands.forEachIndexed { i, b ->
            out[3 * i] = b.startKm * M_PER_KM
            out[3 * i + 1] = b.endKm * M_PER_KM
            out[3 * i + 2] = b.kind.ordinal.toDouble()
        }
        return out
    }

    private const val M_PER_KM = 1000.0
}

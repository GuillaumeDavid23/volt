package fr.hexoria.volt.ev.routing

import kotlin.math.abs
import kotlin.math.max

/** A route point as the planner shows it, rounded so that the same mark compares equal across rebuilds. */
data class RouteStop(val lat: Double, val lon: Double, val intermediate: Boolean) {
    fun sameAs(other: RouteStop): Boolean =
        intermediate == other.intermediate && abs(lat - other.lat) < SAME_DEG && abs(lon - other.lon) < SAME_DEG

    private companion object {
        const val SAME_DEG = 1e-5
    }
}

/**
 * What the driver sees of a built route. [energyKwh] is the model estimate (never a measurement), null when the
 * vehicle has no energy model (combustion car) or no route energy profile was available.
 */
data class RouteSnapshot(
    val stops: List<RouteStop>,
    val distanceM: Double,
    val timeS: Double,
    val tollM: Double,
    val energyKwh: Double?,
)

data class RouteDelta(val timeS: Double, val distanceM: Double, val tollM: Double, val energyKwh: Double?)

/**
 * Comparison of the route before and after the driver (or the charging planner) added stops, so that a large change
 * is shown before it is kept (docs/volt/ROUTING_ENGINE_REVIEW.md §13). Same thresholds as DecideSwitch.
 */
object RouteChange {
    const val MIN_TIME_S = 180.0
    const val MIN_TIME_SHARE = 0.08
    const val MIN_TOLL_M = 1000.0
    const val MIN_ENERGY_SHARE = 0.05

    /**
     * Indices in [after] of the stops added to [before]: same start and finish, the previous stops kept in their
     * order. Null when the routes are not related this way (new destination, removed or moved stop).
     */
    fun addedStops(before: List<RouteStop>, after: List<RouteStop>): List<Int>? {
        if (before.size < 2 || after.size <= before.size) return null
        if (!before.first().sameAs(after.first()) || !before.last().sameAs(after.last())) return null
        val added = mutableListOf<Int>()
        var next = 1
        for (i in 1 until after.size - 1) {
            if (next < before.size - 1 && after[i].sameAs(before[next])) {
                next++
            } else {
                if (!after[i].intermediate) return null
                added += i
            }
        }
        return added.takeIf { next == before.size - 1 && it.isNotEmpty() }
    }

    fun delta(before: RouteSnapshot, after: RouteSnapshot): RouteDelta = RouteDelta(
        timeS = after.timeS - before.timeS,
        distanceM = after.distanceM - before.distanceM,
        tollM = after.tollM - before.tollM,
        energyKwh = before.energyKwh?.let { b -> after.energyKwh?.let { it - b } },
    )

    /** A change the driver should confirm: a long detour, a new toll section or noticeably more energy. */
    fun isImportant(before: RouteSnapshot, delta: RouteDelta): Boolean {
        val longer = delta.timeS >= max(MIN_TIME_S, MIN_TIME_SHARE * before.timeS)
        val toll = delta.tollM >= MIN_TOLL_M
        val energy = delta.energyKwh != null && before.energyKwh != null && before.energyKwh > 0.0 &&
            delta.energyKwh >= MIN_ENERGY_SHARE * before.energyKwh
        return longer || toll || energy
    }
}

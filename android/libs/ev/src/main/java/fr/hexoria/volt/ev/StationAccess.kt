package fr.hexoria.volt.ev

import kotlin.math.abs

/**
 * Real road access to charging stations (planner D1): the router drives from the route, on the carriageway being
 * driven, to the station and back onto the route. A service area of the other carriageway then costs its real
 * U-turn instead of the 150 m side rule ([RouteCorridor.stationsAlong]), and one on the right side loses that
 * suspicion. Only stations by a fast road are asked ([StationOnRoute.nearFastRoad]): elsewhere the straight-line
 * estimate holds. An answer other than [Status.OK] keeps the estimate and the side rule, and the station keeps that
 * answer ([StationOnRoute.access]) up to the planner and the screen.
 */
object StationAccess {
    private val UNANSWERED = setOf(AccessCheck.NOT_ASKED, AccessCheck.TIMEOUT, AccessCheck.NOT_CALCULATED)

    enum class Status { OK, TOO_FAR, UNREACHABLE, TIMEOUT }

    data class Result(val status: Status, val detourS: Double, val detourKm: Double)

    /** Stations worth a router check, nearest to the route first, at most [max]. */
    @JvmStatic
    fun candidates(stations: List<StationOnRoute>, max: Int = MAX_QUERIES): List<StationOnRoute> =
        stations.filter { it.nearFastRoad }.sortedBy { it.detourKm }.take(max)

    /**
     * Router answers by station id: measured detours replace the estimates, and every station [asked] keeps what the
     * router said of it ([StationOnRoute.access]); asked without an answer, it is [AccessCheck.NOT_CALCULATED].
     */
    @JvmStatic
    @JvmOverloads
    fun apply(
        stations: List<StationOnRoute>,
        results: Map<String, Result>,
        asked: Set<String> = results.keys,
    ): List<StationOnRoute> = stations.map {
        val r = results[it.station.id]
        when {
            r?.status == Status.OK -> it.copy(
                // Under zero: the stop rejoins on a shorter way than the route (a slip road cut); never a gain.
                detourKm = r.detourKm.coerceAtLeast(0.0),
                measuredDetourS = r.detourS.coerceAtLeast(0.0),
                farSide = false,
                access = AccessCheck.VERIFIED,
            )

            r != null -> it.copy(access = r.status.check)

            // A station verified earlier keeps it: a later batch only re-asks the unverified ones.
            it.station.id in asked && it.access != AccessCheck.VERIFIED -> it.copy(access = AccessCheck.NOT_CALCULATED)

            else -> it
        }
    }

    /**
     * The stations the planner may pick by itself: one the router found no way to is left out, unless the driver
     * chose it ([pinned]). The caller plans with all of them only when the trip is impossible without.
     */
    @JvmStatic
    fun reachable(stations: List<StationOnRoute>, pinned: Set<String>): List<StationOnRoute> =
        stations.filter { it.access != AccessCheck.UNREACHABLE || it.station.id in pinned }

    /**
     * Stops of a plan the router must still answer for: by a fast road, out of time, without an answer, or never asked
     * (a long trip has more stations than [MAX_QUERIES]); and those off the route by [CHECKED_DETOUR_KM] or more, whose
     * straight-line estimate can hide a detour of 11 minutes behind two kilometres (a town by a motorway exit).
     */
    @JvmStatic
    fun toAskAgain(stops: List<StationOnRoute>): List<StationOnRoute> = stops.filter {
        (it.nearFastRoad || it.detourKm >= CHECKED_DETOUR_KM) && it.access in UNANSWERED
    }

    /**
     * Checks the stops a [first] plan really chose, and plans again with the answers. The new plan may choose stops
     * nobody asked about: those are checked too, each station once, in [SETTLE_ROUNDS] rounds at most. Stops as soon
     * as a round brings no answer, so a router that does not reply costs one wait. [ask] returns the stations with
     * the answers for the ones asked, null when it could not ask.
     */
    fun <P> settle(
        along: List<StationOnRoute>,
        first: P,
        stopsOf: (P) -> List<StationOnRoute>,
        ask: (along: List<StationOnRoute>, stops: List<StationOnRoute>) -> List<StationOnRoute>?,
        plan: (List<StationOnRoute>) -> P,
    ): Pair<List<StationOnRoute>, P> {
        var stations = along
        var current = first
        val done = HashSet<String>()
        repeat(SETTLE_ROUNDS) {
            val stops = toAskAgain(stopsOf(current)).filter { it.station.id !in done }
            if (stops.isEmpty()) return stations to current
            val ids = stops.map { it.station.id }.toSet()
            done += ids
            val checked = ask(stations, stops) ?: return stations to current
            if (checked != stations) current = plan(checked)
            stations = checked
            if (checked.none { it.station.id in ids && it.access !in UNANSWERED }) return stations to current
        }
        return stations to current
    }

    /**
     * Stations whose access is to confirm while another one, checked by the router, stands within [NEIGHBOUR_KM] along
     * the route: the planner prefers the checked one. Without such a neighbour the doubt decides nothing.
     */
    @JvmStatic
    fun doubtful(stations: List<StationOnRoute>): Set<String> {
        val verifiedKm = stations.filter { it.access == AccessCheck.VERIFIED }.map { it.routeKm }
        return stations.filter { s -> s.accessToConfirm && verifiedKm.any { abs(it - s.routeKm) <= NEIGHBOUR_KM } }
            .map { it.station.id }
            .toSet()
    }

    private val Status.check: AccessCheck
        get() = when (this) {
            Status.OK -> AccessCheck.VERIFIED
            Status.TOO_FAR -> AccessCheck.TOO_FAR
            Status.UNREACHABLE -> AccessCheck.UNREACHABLE
            Status.TIMEOUT -> AccessCheck.TIMEOUT
        }

    /** Flat [status, detourS, detourM] per station, in the order of [asked]; null or a short array = no answer. */
    @JvmStatic
    fun decode(asked: List<StationOnRoute>, flat: DoubleArray?): Map<String, Result> {
        if (flat == null || flat.size < asked.size * FIELDS) return emptyMap()
        return asked.withIndex().associate { (i, s) ->
            val status = Status.entries.getOrElse(flat[i * FIELDS].toInt()) { Status.UNREACHABLE }
            s.station.id to Result(status, flat[i * FIELDS + 1], flat[i * FIELDS + 2] / M_PER_KM)
        }
    }

    /** Flat [lat, lon, routeM] per station, as the router takes them. */
    @JvmStatic
    fun encode(asked: List<StationOnRoute>): DoubleArray = DoubleArray(asked.size * 3).also { out ->
        asked.forEachIndexed { i, s ->
            out[i * 3] = s.station.lat
            out[i * 3 + 1] = s.station.lon
            out[i * 3 + 2] = s.routeKm * M_PER_KM
        }
    }

    /** Stations asked per trip: about 0.1 to 0.2 s each on the router bench, within [BUDGET_S] for the batch. */
    const val MAX_QUERIES = 24

    /** Time the router gets for one batch; what is left unanswered keeps its estimate. */
    const val BUDGET_S = 3.0

    /** Times the stops of a plan are checked and planned again. */
    const val SETTLE_ROUNDS = 3

    /** Under this, a detour in a straight line cannot be far from the real one off a fast road. */
    const val CHECKED_DETOUR_KM = 1.0

    /** A checked station this close along the route can replace a doubtful one. */
    const val NEIGHBOUR_KM = 20.0

    private const val FIELDS = 3
    private const val M_PER_KM = 1000.0
}

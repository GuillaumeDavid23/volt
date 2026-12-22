package fr.hexoria.volt.ev

/**
 * Real road access to charging stations (planner D1): the router drives from the route, on the carriageway being
 * driven, to the station and back onto the route. A service area of the other carriageway then costs its real
 * U-turn instead of the 150 m side rule ([RouteCorridor.stationsAlong]), and one on the right side loses that
 * suspicion. Only stations by a fast road are asked ([StationOnRoute.nearFastRoad]): elsewhere the straight-line
 * estimate holds. An answer other than [Status.OK] keeps the estimate and the side rule, and the station keeps that
 * answer ([StationOnRoute.access]) up to the planner and the screen.
 */
object StationAccess {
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

    /** Stops of a plan worth asking again: by a fast road, asked but unanswered (out of time or no answer). */
    @JvmStatic
    fun toAskAgain(stops: List<StationOnRoute>): List<StationOnRoute> = stops.filter {
        it.nearFastRoad && (it.access == AccessCheck.TIMEOUT || it.access == AccessCheck.NOT_CALCULATED)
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

    private const val FIELDS = 3
    private const val M_PER_KM = 1000.0
}

package fr.hexoria.volt.ev

/**
 * Real road access to charging stations (planner D1): the router drives from the route, on the carriageway being
 * driven, to the station and back onto the route. A service area of the other carriageway then costs its real
 * U-turn instead of the 150 m side rule ([RouteCorridor.stationsAlong]), and one on the right side loses that
 * suspicion. Only stations by a fast road are asked ([StationOnRoute.nearFastRoad]): elsewhere the straight-line
 * estimate holds. An answer other than [Status.OK] keeps the estimate and the side rule.
 */
object StationAccess {
    enum class Status { OK, TOO_FAR, UNREACHABLE, TIMEOUT }

    data class Result(val status: Status, val detourS: Double, val detourKm: Double)

    /** Stations worth a router check, nearest to the route first, at most [max]. */
    @JvmStatic
    fun candidates(stations: List<StationOnRoute>, max: Int = MAX_QUERIES): List<StationOnRoute> =
        stations.filter { it.nearFastRoad }.sortedBy { it.detourKm }.take(max)

    /** Router answers by station id: measured detours replace the estimates. */
    @JvmStatic
    fun apply(stations: List<StationOnRoute>, results: Map<String, Result>): List<StationOnRoute> = stations.map {
        val r = results[it.station.id]
        if (r?.status != Status.OK) {
            it
        } else {
            // Under zero: the stop rejoins on a shorter way than the route (a slip road cut); never a gain.
            it.copy(
                detourKm = r.detourKm.coerceAtLeast(0.0),
                measuredDetourS = r.detourS.coerceAtLeast(0.0),
                farSide = false,
            )
        }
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

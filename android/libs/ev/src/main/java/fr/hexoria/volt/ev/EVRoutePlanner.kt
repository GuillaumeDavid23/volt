package fr.hexoria.volt.ev

import java.util.PriorityQueue
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

data class PlannerPreferences(
    /** Battery wanted at the destination. */
    val arrivalMinSocPercent: Double = 15.0,
    /** Safety margin when arriving at a charger. */
    val stationMinSocPercent: Double = 10.0,
    /** Never plan to charge above this: the curve is very slow past it. */
    val maxChargeSocPercent: Double = 90.0,
    val minStationPowerKw: Double = 40.0,
    val preferredNetworks: Set<String> = emptySet(),
    /** Time penalty for a station outside [preferredNetworks], so preferred ones win when close. */
    val nonPreferredPenaltyS: Double = 10 * 60.0,
    /** Plug-in, payment, walking back to the car. */
    val stopOverheadS: Double = 5 * 60.0,
    val detourSpeedKmh: Double = 50.0,
)

data class ChargeStop(
    val stationOnRoute: StationOnRoute,
    val arrivalSocPercent: Double,
    val departureSocPercent: Double,
    val chargeTimeS: Double,
)

data class ChargePlan(
    val feasible: Boolean,
    val stops: List<ChargeStop>,
    val arrivalSocPercent: Double,
    val driveTimeS: Double,
    val chargeTimeS: Double,
) {
    val totalTimeS: Double get() = driveTimeS + chargeTimeS
}

/**
 * Chooses charging stops minimising total trip time (driving + detours + charging + overhead).
 *
 * Dijkstra over states (stop, SoC in whole %). From a charger the car charges just enough to reach the next
 * chosen stop with its margin; since the next stop can be any later charger, "charge more here and skip one"
 * is explored too. Arrival SoC is rounded down, so the plan is conservative.
 */
class EVRoutePlanner(private val profile: VehicleProfile, private val estimator: EnergyConsumptionEstimator) {
    fun plan(
        route: List<RouteSegment>,
        startSocPercent: Double,
        candidates: List<StationOnRoute>,
        prefs: PlannerPreferences = PlannerPreferences(),
        conditions: TripConditions = TripConditions(),
    ): ChargePlan {
        val routeProfile = RouteProfile(route, estimator, conditions)
        val stations = candidates
            .filter { it.station.maxPowerKw >= prefs.minStationPowerKw }
            .filter { it.station.availability != Availability.OUT_OF_SERVICE }
            .filter { it.station.connectors.any { c -> c in profile.connectors } }
            .filter { it.routeKm in 0.0..routeProfile.lengthKm }
            .sortedBy { it.routeKm }
        return Search(routeProfile, stations, prefs, conditions).run(floor(startSocPercent).toInt())
    }

    /** One planning run. Node 0 = start, 1..n = stations, n+1 = destination. */
    private inner class Search(
        val route: RouteProfile,
        val stations: List<StationOnRoute>,
        val prefs: PlannerPreferences,
        val conditions: TripConditions,
    ) {
        private val nodeKm = listOf(0.0) + stations.map { it.routeKm } + route.lengthKm
        private val destination = nodeKm.size - 1
        private val best = HashMap<Long, Double>()
        private val parent = HashMap<Long, Long>()

        /** For each reached state: how the car charged at the node it came from. */
        private val chargeAtParent = HashMap<Long, Charge>()

        fun run(startSoc: Int): ChargePlan {
            val queue = PriorityQueue<Pair<Double, Long>>(compareBy { it.first })
            val start = key(0, startSoc)
            best[start] = 0.0
            queue.add(0.0 to start)
            while (queue.isNotEmpty()) {
                val (cost, state) = queue.poll()
                if (cost > (best[state] ?: Double.MAX_VALUE)) continue
                if (node(state) == destination) return build(state)
                for (next in node(state) + 1..destination) {
                    val edge = edge(node(state), soc(state), next) ?: break
                    val nextState = key(next, edge.arrivalSoc)
                    val nextCost = cost + edge.seconds
                    if (edge.arrivalSoc >= 0 && nextCost < (best[nextState] ?: Double.MAX_VALUE)) {
                        best[nextState] = nextCost
                        parent[nextState] = state
                        chargeAtParent[nextState] = edge.charge
                        queue.add(nextCost to nextState)
                    }
                }
            }
            return ChargePlan(false, emptyList(), 0.0, route.totalSeconds, 0.0)
        }

        /** Drive [from] -> [to], charging at [from] if needed. Null when [to], so any later node, is out of reach. */
        private fun edge(from: Int, soc: Int, to: Int): Edge? {
            // Half of each detour is driven going in, half coming out.
            val legKwh = route.kwhBetween(nodeKm[from], nodeKm[to]) + (detourKwh(from) + detourKwh(to)) / 2
            val legPercent = legKwh / profile.usableCapacityKwh * 100
            val reserve = if (to == destination) prefs.arrivalMinSocPercent else prefs.stationMinSocPercent
            val needed = ceil(legPercent + reserve)
            val canCharge = from != 0 && needed <= prefs.maxChargeSocPercent
            if (needed > soc && !canCharge) return null
            val departure = maxOf(needed, soc.toDouble())
            val chargeS = if (needed > soc) chargeSeconds(stations[from - 1], soc.toDouble(), departure) else 0.0
            val driveS = route.secondsBetween(nodeKm[from], nodeKm[to]) + (detourS(from) + detourS(to)) / 2
            return Edge(
                floor(departure - legPercent).toInt(),
                driveS + chargeS,
                Charge(soc.toDouble(), departure, chargeS),
            )
        }

        private fun chargeSeconds(st: StationOnRoute, from: Double, to: Double): Double {
            val curveS = profile.dcCurve.chargeTimeS(from, to, profile.usableCapacityKwh, st.station.maxPowerKw)
            val preferred = prefs.preferredNetworks.isEmpty() || st.station.network in prefs.preferredNetworks
            return curveS + prefs.stopOverheadS + if (preferred) 0.0 else prefs.nonPreferredPenaltyS
        }

        private fun build(end: Long): ChargePlan {
            val stops = ArrayList<ChargeStop>()
            var detours = 0.0
            var state = end
            while (true) {
                val prev = parent[state] ?: break
                val charge = chargeAtParent.getValue(state)
                if (node(prev) > 0) {
                    stops.add(
                        ChargeStop(stations[node(prev) - 1], charge.arrivalSoc, charge.departureSoc, charge.seconds),
                    )
                    detours += detourS(node(prev))
                }
                state = prev
            }
            stops.reverse()
            return ChargePlan(
                feasible = true,
                stops = stops,
                arrivalSocPercent = soc(end).toDouble(),
                driveTimeS = route.totalSeconds + detours,
                chargeTimeS = stops.sumOf { it.chargeTimeS },
            )
        }

        private fun isStation(i: Int) = i in 1..stations.size

        private fun detourKwh(i: Int): Double {
            if (!isStation(i) || stations[i - 1].detourKm <= 0) return 0.0
            return estimator.segmentKwh(RouteSegment(stations[i - 1].detourKm, prefs.detourSpeedKmh), conditions)
        }

        private fun detourS(i: Int) = if (isStation(i)) stations[i - 1].detourKm / prefs.detourSpeedKmh * 3600 else 0.0
    }

    private class Charge(val arrivalSoc: Double, val departureSoc: Double, val seconds: Double)

    private class Edge(val arrivalSoc: Int, val seconds: Double, val charge: Charge)

    private fun key(node: Int, soc: Int): Long = (node.toLong() shl 8) or soc.coerceIn(0, 100).toLong()

    private fun node(state: Long) = (state shr 8).toInt()

    private fun soc(state: Long) = (state and 0xFF).toInt()
}

/** Cumulative distance, energy and time along the route, for fast queries between two km marks. */
internal class RouteProfile(
    segments: List<RouteSegment>,
    estimator: EnergyConsumptionEstimator,
    conditions: TripConditions,
) {
    private val km = DoubleArray(segments.size + 1)
    private val kwh = DoubleArray(segments.size + 1)
    private val seconds = DoubleArray(segments.size + 1)

    init {
        segments.forEachIndexed { i, s ->
            km[i + 1] = km[i] + s.lengthKm
            kwh[i + 1] = kwh[i] + estimator.segmentKwh(s, conditions)
            seconds[i + 1] = seconds[i] + s.lengthKm / s.speedKmh * 3600
        }
    }

    val lengthKm get() = km.last()
    val totalSeconds get() = seconds.last()

    fun kwhBetween(from: Double, to: Double) = at(kwh, to) - at(kwh, from)

    fun secondsBetween(from: Double, to: Double) = at(seconds, to) - at(seconds, from)

    private fun at(values: DoubleArray, x: Double): Double {
        // Binary search: the planner calls this millions of times on long routes.
        val found = km.binarySearch(x)
        val i = if (found >= 0) found else -found - 1
        if (i <= 0) return values[0]
        if (i >= km.size) return values.last()
        val span = km[i] - km[i - 1]
        val t = if (span > 0) min((x - km[i - 1]) / span, 1.0) else 1.0
        return values[i - 1] + (values[i] - values[i - 1]) * t
    }
}

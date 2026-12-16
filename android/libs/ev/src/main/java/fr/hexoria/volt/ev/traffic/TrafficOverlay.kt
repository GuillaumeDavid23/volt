package fr.hexoria.volt.ev.traffic

/**
 * What is known about traffic on one directed edge.
 *
 * [NO_DATA] means "nobody told us anything": it is NOT free flow. Routing keeps its offline speed model
 * there and the UI shows nothing (or "trafic inconnu"), never a green line.
 */
enum class TrafficCondition {
    NO_DATA,

    /** Data exists but is too old to be trusted; shown for information only. */
    STALE,

    /** A recent measured speed close to the free-flow speed. */
    FREE_FLOW,
    SLOW,
    CONGESTED,
    CLOSED,
}

enum class ClosureState {
    NONE,

    /** Fresh, certain, well-matched closure: routing may avoid the edge immediately. */
    CONFIRMED,

    /** Closure reported as probable, matched with low confidence, or stale: propose, do not force. */
    UNCONFIRMED,
}

/**
 * The contract consumed by Routing Engine 2.0. It holds observations only, never routing penalties:
 * the routing engine decides how a condition changes the selection cost and the ETA.
 *
 * @param observedSpeedKmh measured average speed, only when fresh and matched; null otherwise.
 * @param dataAgeMs age of the newest data used for this edge, null when [condition] is NO_DATA.
 */
data class EdgeTraffic(
    val condition: TrafficCondition,
    val closure: ClosureState,
    val observedSpeedKmh: Double?,
    val dataAgeMs: Long?,
    val events: List<TrafficEvent>,
    val sources: Set<TrafficSource>,
) {
    companion object {
        val NONE = EdgeTraffic(TrafficCondition.NO_DATA, ClosureState.NONE, null, null, emptyList(), emptySet())
    }
}

/** A located speed measurement: the site table gives where, the measurement gives the value. */
data class LocatedSpeed(val observation: SpeedObservation, val location: TrafficLocation)

/**
 * Traffic placed on the graph. Build it once per download ([build] runs the map-matching), then query
 * it for any time: freshness is evaluated at query time so a cached overlay ages correctly offline.
 */
class TrafficOverlay private constructor(
    private val eventsByEdge: Map<EdgeKey, List<Placed<TrafficEvent>>>,
    private val speedsByEdge: Map<EdgeKey, Placed<SpeedObservation>>,
    private val fetchedAtBySource: Map<String, Long>,
    private val policy: FreshnessPolicy,
    val stats: MatchStats,
) {
    private data class Placed<T>(val item: T, val confidence: MatchConfidence)

    /** How many items found their place on the graph; published in the review report. */
    data class MatchStats(val matched: Int, val unmatched: Map<UnmatchedReason, Int>)

    fun edgeTraffic(key: EdgeKey, nowMs: Long, freeFlowKmh: Double): EdgeTraffic {
        val events = eventsByEdge[key].orEmpty().filter { it.item.isActiveAt(nowMs) }
        val speed = speedsByEdge[key]
        if (events.isEmpty() && speed == null) return EdgeTraffic.NONE

        val usableEvents = events.filter { ageOf(it.item.source, nowMs) != FreshnessPolicy.Age.EXPIRED }
        val eventsFresh = usableEvents.any { ageOf(it.item.source, nowMs) == FreshnessPolicy.Age.FRESH }
        val freshSpeed = speed?.takeIf { policy.speedAge(it.item.measuredAtMs, nowMs) == FreshnessPolicy.Age.FRESH }
        val staleSpeed = speed?.takeIf { policy.speedAge(it.item.measuredAtMs, nowMs) == FreshnessPolicy.Age.STALE }

        val closure = closureOf(usableEvents, nowMs)
        val condition = when {
            closure == ClosureState.CONFIRMED -> TrafficCondition.CLOSED
            freshSpeed != null -> classify(freshSpeed.item.speedKmh, freeFlowKmh)
            else -> conditionWithoutSpeed(usableEvents, eventsFresh, hasStaleSpeed = staleSpeed != null)
        }
        if (condition == TrafficCondition.NO_DATA && usableEvents.isEmpty()) return EdgeTraffic.NONE

        val newest = (
            usableEvents.map { fetchedAtBySource[it.item.source.providerId] ?: 0L } +
                listOfNotNull(freshSpeed?.item?.measuredAtMs ?: staleSpeed?.item?.measuredAtMs)
            ).maxOrNull()
        return EdgeTraffic(
            condition = condition,
            closure = closure,
            observedSpeedKmh = freshSpeed?.item?.speedKmh,
            dataAgeMs = newest?.let { nowMs - it },
            events = usableEvents.map { it.item },
            sources = (usableEvents.map { it.item.source } + listOfNotNull(speed?.item?.source)).toSet(),
        )
    }

    private fun closureOf(events: List<Placed<TrafficEvent>>, nowMs: Long): ClosureState {
        val closures = events.filter { it.item.type == TrafficEventType.CLOSURE }
        return when {
            closures.isEmpty() -> ClosureState.NONE
            closures.any { isConfirmed(it, nowMs) } -> ClosureState.CONFIRMED
            else -> ClosureState.UNCONFIRMED
        }
    }

    private fun conditionWithoutSpeed(
        events: List<Placed<TrafficEvent>>,
        eventsFresh: Boolean,
        hasStaleSpeed: Boolean,
    ): TrafficCondition = when {
        eventsFresh && events.any { isCertainQueue(it.item) } -> TrafficCondition.CONGESTED

        // Fresh works or incidents say nothing measurable about the flow: keep NO_DATA, list the events.
        eventsFresh -> TrafficCondition.NO_DATA

        events.isNotEmpty() || hasStaleSpeed -> TrafficCondition.STALE

        else -> TrafficCondition.NO_DATA
    }

    private fun isCertainQueue(event: TrafficEvent) =
        event.type == TrafficEventType.CONGESTION && event.certainty == EventCertainty.CERTAIN

    private fun isConfirmed(placed: Placed<TrafficEvent>, nowMs: Long) =
        placed.item.certainty == EventCertainty.CERTAIN &&
            placed.confidence != MatchConfidence.LOW &&
            ageOf(placed.item.source, nowMs) == FreshnessPolicy.Age.FRESH

    private fun ageOf(source: TrafficSource, nowMs: Long): FreshnessPolicy.Age {
        val fetchedAt = fetchedAtBySource[source.providerId] ?: return FreshnessPolicy.Age.EXPIRED
        return policy.eventsAge(fetchedAt, nowMs)
    }

    companion object {
        /** Speed ratio thresholds, same spirit as the MAPS.ME speed groups (G5 ≥ 83 %, G3 ≤ 58 %). */
        const val FREE_FLOW_RATIO = 0.8
        const val SLOW_RATIO = 0.5

        fun classify(observedKmh: Double, freeFlowKmh: Double): TrafficCondition {
            require(freeFlowKmh > 0.0) { "free-flow speed must be positive" }
            val ratio = observedKmh / freeFlowKmh
            return when {
                ratio >= FREE_FLOW_RATIO -> TrafficCondition.FREE_FLOW
                ratio >= SLOW_RATIO -> TrafficCondition.SLOW
                else -> TrafficCondition.CONGESTED
            }
        }

        fun build(
            snapshots: List<TrafficSnapshot>,
            speedLocations: Map<String, TrafficLocation>,
            matcher: TrafficMatcher,
            policy: FreshnessPolicy = FreshnessPolicy(),
        ): TrafficOverlay {
            val events = HashMap<EdgeKey, MutableList<Placed<TrafficEvent>>>()
            val speeds = HashMap<EdgeKey, Placed<SpeedObservation>>()
            val unmatched = HashMap<UnmatchedReason, Int>()
            var matched = 0

            fun place(location: TrafficLocation, onEdges: (Set<EdgeKey>, MatchConfidence) -> Unit) {
                when (val r = matcher.match(location)) {
                    is MatchResult.Matched -> {
                        matched++
                        onEdges(r.edges, r.confidence)
                    }

                    is MatchResult.Unmatched -> unmatched.merge(r.reason, 1, Int::plus)
                }
            }

            for (snapshot in snapshots) {
                for (event in snapshot.events) {
                    place(event.location) { edges, c ->
                        edges.forEach { events.getOrPut(it) { ArrayList() } += Placed(event, c) }
                    }
                }
                for (speed in snapshot.speeds) {
                    val location = speedLocations[speed.siteId] ?: continue
                    place(location) { edges, c ->
                        // A station with unknown direction cannot say which carriageway is slow.
                        if (c != MatchConfidence.LOW) edges.forEach { speeds[it] = Placed(speed, c) }
                    }
                }
            }
            return TrafficOverlay(
                eventsByEdge = events,
                speedsByEdge = speeds,
                fetchedAtBySource = snapshots.associate { it.source.providerId to it.fetchedAtMs },
                policy = policy,
                stats = MatchStats(matched, unmatched),
            )
        }
    }
}

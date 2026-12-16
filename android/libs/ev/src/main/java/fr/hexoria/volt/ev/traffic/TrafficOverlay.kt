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

    /**
     * Routing may avoid the edge immediately. Requires all of: fresh feed, certainty CERTAIN, validity
     * ACTIVE at the time of passage (interpreted schedule), HIGH match, and no fresh measured speed
     * contradicting it.
     */
    CONFIRMED,

    /** Any closure missing one of the conditions above: propose to the driver, never force. */
    UNCONFIRMED,
}

/**
 * The contract consumed by Routing Engine 2.0. It holds observations only, never routing penalties:
 * the routing engine decides how a condition changes the selection cost and the ETA.
 *
 * @param observedSpeedKmh measured average speed, only when fresh and well matched; null otherwise.
 * @param dataAgeMs age of the newest data used for this edge, null when nothing is known.
 * @param conflicting providers or observations disagree (e.g. closure reported but traffic measured).
 */
data class EdgeTraffic(
    val condition: TrafficCondition,
    val closure: ClosureState,
    val observedSpeedKmh: Double?,
    val dataAgeMs: Long?,
    val events: List<TrafficEvent>,
    val sources: Set<TrafficSource>,
    val conflicting: Boolean = false,
) {
    companion object {
        val NONE = EdgeTraffic(TrafficCondition.NO_DATA, ClosureState.NONE, null, null, emptyList(), emptySet())
    }
}

/**
 * Traffic placed on the graph. Immutable: build a new one per download ([build] runs the
 * map-matching) and give each route calculation the instance current at its start (see
 * [TrafficOverlayHolder]), so a download during a calculation cannot change its inputs.
 * Freshness is evaluated at query time, so a cached overlay ages correctly offline.
 */
class TrafficOverlay private constructor(
    private val eventsByEdge: Map<EdgeKey, List<Placed<TrafficEvent>>>,
    private val speedsByEdge: Map<EdgeKey, List<Placed<SpeedObservation>>>,
    private val eventsFeedBySource: Map<String, FeedTimes>,
    private val providerPriority: List<String>,
    private val policy: FreshnessPolicy,
    val stats: MatchStats,
) {
    private data class Placed<T>(val item: T, val confidence: MatchConfidence)

    /** How many items found their place on the graph; published in the review report. */
    data class MatchStats(val matched: Int, val unmatched: Map<UnmatchedReason, Int>)

    /**
     * @param nowMs current time, for freshness.
     * @param freeFlowKmh the routing model's speed on this edge, to classify a measured speed.
     * @param passageMs estimated time the vehicle reaches the edge, for event validity.
     */
    fun edgeTraffic(key: EdgeKey, nowMs: Long, freeFlowKmh: Double, passageMs: Long = nowMs): EdgeTraffic {
        val events = eventsByEdge[key].orEmpty().filter {
            it.item.isActiveAt(passageMs) && eventsAge(it.item, nowMs) != FreshnessPolicy.Age.EXPIRED
        }
        val speeds = speedsByEdge[key].orEmpty()
        val freshSpeeds = speeds.filter { policy.speedAge(it.item.measuredAtMs, nowMs) == FreshnessPolicy.Age.FRESH }
        val hasStaleSpeed = speeds.any { policy.speedAge(it.item.measuredAtMs, nowMs) == FreshnessPolicy.Age.STALE }
        if (events.isEmpty() && freshSpeeds.isEmpty() && !hasStaleSpeed) return EdgeTraffic.NONE

        val speed = bestSpeed(freshSpeeds)
        val speedConflict = freshSpeeds.map { classify(it.item.speedKmh, freeFlowKmh) }.toSet().size > 1
        val closureCandidates = events.filter { it.item.type == TrafficEventType.CLOSURE }
        // Vehicles measured moving on a "closed" edge: something is wrong, do not force a reroute.
        val closureContradicted = closureCandidates.isNotEmpty() && freshSpeeds.any { it.item.speedKmh > MOVING_KMH }
        val closure = closureOf(closureCandidates, closureContradicted, nowMs, passageMs)
        val condition = when {
            closure == ClosureState.CONFIRMED -> TrafficCondition.CLOSED
            speed != null -> classify(speed.item.speedKmh, freeFlowKmh)
            else -> conditionFromEvents(events, nowMs)
        }
        val newest = (
            events.mapNotNull { eventsFeedBySource[it.item.source.providerId]?.referenceMs } +
                speeds.map { it.item.measuredAtMs }
            ).maxOrNull()
        return EdgeTraffic(
            condition = condition,
            closure = closure,
            observedSpeedKmh = speed?.item?.speedKmh,
            dataAgeMs = newest?.let { nowMs - it },
            events = events.map { it.item },
            sources = (events.map { it.item.source } + speeds.map { it.item.source }).toSet(),
            conflicting = closureContradicted || speedConflict,
        )
    }

    private fun closureOf(
        closures: List<Placed<TrafficEvent>>,
        contradicted: Boolean,
        nowMs: Long,
        passageMs: Long,
    ): ClosureState = when {
        closures.isEmpty() -> ClosureState.NONE
        !contradicted && closures.any { isConfirmed(it, nowMs, passageMs) } -> ClosureState.CONFIRMED
        else -> ClosureState.UNCONFIRMED
    }

    private fun conditionFromEvents(events: List<Placed<TrafficEvent>>, nowMs: Long): TrafficCondition = when {
        events.any { isCurrentQueue(it.item, nowMs) } -> TrafficCondition.CONGESTED

        // Fresh works or incidents say nothing measurable about the flow: NO_DATA, events listed.
        events.any { eventsAge(it.item, nowMs) == FreshnessPolicy.Age.FRESH } -> TrafficCondition.NO_DATA

        else -> TrafficCondition.STALE
    }

    /** Best confidence first, then the newest measurement, then the configured provider priority. */
    private fun bestSpeed(speeds: List<Placed<SpeedObservation>>): Placed<SpeedObservation>? = speeds.minWithOrNull(
        compareBy<Placed<SpeedObservation>> { it.confidence.ordinal }
            .thenByDescending { it.item.measuredAtMs }
            .thenBy { priorityOf(it.item.source.providerId) },
    )

    private fun priorityOf(providerId: String) = providerPriority.indexOf(providerId).let {
        if (it <
            0
        ) {
            Int.MAX_VALUE
        } else {
            it
        }
    }

    private fun eventsAge(event: TrafficEvent, nowMs: Long): FreshnessPolicy.Age {
        val feed = eventsFeedBySource[event.source.providerId] ?: return FreshnessPolicy.Age.EXPIRED
        return policy.eventsAge(feed.referenceMs, nowMs)
    }

    private fun isCurrentQueue(event: TrafficEvent, nowMs: Long) = event.type == TrafficEventType.CONGESTION &&
        event.certainty == EventCertainty.CERTAIN &&
        eventsAge(event, nowMs) == FreshnessPolicy.Age.FRESH &&
        policy.isCurrentObservation(event.observedMs ?: event.versionMs, nowMs)

    private fun isConfirmed(placed: Placed<TrafficEvent>, nowMs: Long, passageMs: Long) =
        placed.item.certainty == EventCertainty.CERTAIN &&
            placed.confidence == MatchConfidence.HIGH &&
            placed.item.validityAt(passageMs) == Validity.ACTIVE &&
            eventsAge(placed.item, nowMs) == FreshnessPolicy.Age.FRESH

    companion object {
        /** Speed ratio thresholds, same spirit as the MAPS.ME speed groups (G5 ≥ 83 %, G3 ≤ 58 %). */
        const val FREE_FLOW_RATIO = 0.8
        const val SLOW_RATIO = 0.5
        private const val MOVING_KMH = 20.0

        val EMPTY =
            TrafficOverlay(
                emptyMap(),
                emptyMap(),
                emptyMap(),
                emptyList(),
                FreshnessPolicy(),
                MatchStats(0, emptyMap()),
            )

        fun classify(observedKmh: Double, freeFlowKmh: Double): TrafficCondition {
            require(freeFlowKmh > 0.0) { "free-flow speed must be positive" }
            val ratio = observedKmh / freeFlowKmh
            return when {
                ratio >= FREE_FLOW_RATIO -> TrafficCondition.FREE_FLOW
                ratio >= SLOW_RATIO -> TrafficCondition.SLOW
                else -> TrafficCondition.CONGESTED
            }
        }

        /**
         * @param speedLocations site id → location, per provider id (station tables differ by provider).
         * @param providerPriority tie-break between providers, most trusted first.
         */
        fun build(
            snapshots: List<TrafficSnapshot>,
            speedLocations: Map<String, Map<String, TrafficLocation>>,
            matcher: TrafficMatcher,
            policy: FreshnessPolicy = FreshnessPolicy(),
            providerPriority: List<String> = emptyList(),
        ): TrafficOverlay {
            val events = HashMap<EdgeKey, MutableList<Placed<TrafficEvent>>>()
            val speeds = HashMap<EdgeKey, MutableList<Placed<SpeedObservation>>>()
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
                val sites = speedLocations[snapshot.source.providerId].orEmpty()
                for (speed in snapshot.speeds) {
                    val location = sites[speed.siteId] ?: continue
                    place(location) { edges, c ->
                        // A station whose carriageway is uncertain cannot say which side is slow.
                        if (c !=
                            MatchConfidence.LOW
                        ) {
                            edges.forEach { speeds.getOrPut(it) { ArrayList() } += Placed(speed, c) }
                        }
                    }
                }
            }
            return TrafficOverlay(
                eventsByEdge = events.mapValues { it.value.toList() },
                speedsByEdge = speeds.mapValues { it.value.toList() },
                eventsFeedBySource = snapshots.mapNotNull { s ->
                    s.eventsFeed?.let { s.source.providerId to it }
                }.toMap(),
                providerPriority = providerPriority.toList(),
                policy = policy,
                stats = MatchStats(matched, unmatched.toMap()),
            )
        }
    }
}

/**
 * The overlay currently in use. A route calculation reads [current] once at its start and keeps that
 * instance until it ends; a refresh publishes a new instance with [publish].
 */
class TrafficOverlayHolder {
    @Volatile
    var current: TrafficOverlay = TrafficOverlay.EMPTY
        private set

    fun publish(overlay: TrafficOverlay) {
        current = overlay
    }
}

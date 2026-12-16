package fr.hexoria.volt.ev.traffic

/**
 * How old traffic data may be. Two thresholds per kind:
 * - after `staleAfter`, data is still shown ("info de 9h03") but routing must not trust it: a closure
 *   becomes [ClosureState.UNCONFIRMED] and measured speeds are ignored;
 * - after `expireAfter`, data is dropped entirely and the edge reports [TrafficCondition.NO_DATA].
 *
 * Defaults follow the publication cadence measured on 16/12/2026: speeds every 6 minutes, events
 * aggregated continuously (publication time 9 minutes before download).
 */
data class FreshnessPolicy(
    val eventsStaleAfterMs: Long = 30 * MINUTE,
    val eventsExpireAfterMs: Long = 6 * HOUR,
    val speedsStaleAfterMs: Long = 15 * MINUTE,
    val speedsExpireAfterMs: Long = 30 * MINUTE,
    /** A timestamp further in the future than this is a clock problem: treated as stale, never as fresh. */
    val clockToleranceMs: Long = 5 * MINUTE,
) {
    enum class Age { FRESH, STALE, EXPIRED }

    fun eventsAge(timestampMs: Long, nowMs: Long) =
        classify(timestampMs, nowMs, eventsStaleAfterMs, eventsExpireAfterMs)

    fun speedAge(timestampMs: Long, nowMs: Long) = classify(timestampMs, nowMs, speedsStaleAfterMs, speedsExpireAfterMs)

    private fun classify(timestampMs: Long, nowMs: Long, staleMs: Long, expireMs: Long): Age {
        val age = nowMs - timestampMs
        return when {
            age < -clockToleranceMs -> Age.STALE
            age > expireMs -> Age.EXPIRED
            age > staleMs -> Age.STALE
            else -> Age.FRESH
        }
    }

    companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
    }
}

/** A raw downloaded file, kept on disk so traffic survives a restart or a loss of network. */
data class StoredFeed(
    val providerId: String,
    val feed: String,
    val fetchedAtMs: Long,
    val etag: String?,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean = other is StoredFeed &&
        providerId == other.providerId &&
        feed == other.feed &&
        fetchedAtMs == other.fetchedAtMs &&
        etag == other.etag &&
        bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = 31 * (31 * providerId.hashCode() + feed.hashCode()) + fetchedAtMs.hashCode()
}

/** Persistence of raw feeds. The app implements it over its files directory; tests keep it in memory. */
interface TrafficStore {
    fun load(providerId: String, feed: String): StoredFeed?

    fun save(feed: StoredFeed)
}

class InMemoryTrafficStore : TrafficStore {
    private val feeds = HashMap<Pair<String, String>, StoredFeed>()

    @Synchronized
    override fun load(providerId: String, feed: String): StoredFeed? = feeds[providerId to feed]

    @Synchronized
    override fun save(feed: StoredFeed) {
        feeds[feed.providerId to feed.feed] = feed
    }
}

/**
 * Keeps the latest snapshot of each provider. Thread-safe; readers get an immutable list.
 * Restoring from the store after a restart keeps the original download time, so old data is
 * reported as stale or expired, never as fresh.
 */
class TrafficCache(private val policy: FreshnessPolicy = FreshnessPolicy()) {
    private val snapshots = LinkedHashMap<String, TrafficSnapshot>()

    @Synchronized
    fun put(snapshot: TrafficSnapshot) {
        val previous = snapshots[snapshot.source.providerId]
        // Never replace newer data with an older download (e.g. a slow request finishing late).
        if (previous == null || previous.fetchedAtMs <= snapshot.fetchedAtMs) {
            snapshots[snapshot.source.providerId] = snapshot
        }
    }

    @Synchronized
    fun snapshots(): List<TrafficSnapshot> = snapshots.values.toList()

    @Synchronized
    fun clear() = snapshots.clear()

    /** Freshness of the provider's events as a whole, or null if nothing was ever downloaded. */
    @Synchronized
    fun eventsAge(providerId: String, nowMs: Long): FreshnessPolicy.Age? =
        snapshots[providerId]?.let { policy.eventsAge(it.fetchedAtMs, nowMs) }
}

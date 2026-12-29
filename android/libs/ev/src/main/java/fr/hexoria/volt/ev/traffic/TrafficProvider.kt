package fr.hexoria.volt.ev.traffic

import java.io.IOException

/**
 * HTTP abstraction so the engine stays testable and the app keeps control of networking (when to
 * refresh, which network). Implementations must apply timeouts and refuse a body larger than
 * [maxBytes] **after** decompression, throwing [IOException]. See [UrlConnectionHttpFetcher].
 */
fun interface HttpFetcher {
    @Throws(IOException::class)
    fun get(url: String, etag: String?, maxBytes: Int): HttpResponse
}

data class HttpResponse(val status: Int, val body: ByteArray?, val etag: String?) {
    override fun equals(other: Any?) = other is HttpResponse && status == other.status && etag == other.etag &&
        body.contentEquals(other.body)

    override fun hashCode() = 31 * status + (etag?.hashCode() ?: 0)

    companion object {
        const val OK = 200
        const val NOT_MODIFIED = 304
    }
}

enum class RefreshStatus {
    /** New content downloaded and validated. */
    UPDATED,

    /** Server reached, content unchanged (304 or identical bytes). Says nothing about freshness. */
    UNCHANGED,

    /** Network failure or invalid response: the last valid stored copy is used with its real age. */
    FROM_CACHE,

    /** Nothing usable, neither from the network nor stored. */
    UNAVAILABLE,
}

/** @param errors what went wrong during this refresh, for the diagnostics screen. */
data class ProviderUpdate(
    val status: RefreshStatus,
    val snapshot: TrafficSnapshot?,
    val speedLocations: Map<String, TrafficLocation>,
    val errors: List<String> = emptyList(),
)

/**
 * A traffic source. Bison Futé is the first; TomTom, HERE, a relay server or a VoltNav community feed
 * would be other implementations producing the same [TrafficSnapshot]. Nothing in routing depends on
 * a provider.
 */
interface TrafficProvider {
    val source: TrafficSource

    /** Human-readable coverage, shown in settings so "no data" is never mistaken for "no traffic". */
    val coverage: String

    fun refresh(http: HttpFetcher, store: TrafficStore, nowMs: Long): ProviderUpdate
}

/**
 * Open data of the French state's interdepartmental road directorates (DIR), published by Bison Futé
 * under Licence Ouverte 2.0. Covers the non-conceded national network only: motorways run by
 * concession companies (Sanef A1/A16/A26/A29 in the Somme and Pas-de-Calais) are NOT included.
 */
class BisonFuteDirProvider(
    /** null: speeds only, for builds whose events come from the VoltNav server's national file. */
    private val eventsUrl: String? = "$BASE/Evenementiel-DIR/grt/RRN/content.xml",
    private val speedsUrl: String = "$BASE/QTV-DIR/qtvDir.xml",
    private val sitesUrl: String = "$BASE/QTV-DIR/refDir.csv",
    private val sitesMaxAgeMs: Long = 24 * FreshnessPolicy.HOUR,
) : TrafficProvider {
    override val source = TrafficSource(
        providerId = ID,
        attribution = "Bison Futé / DIR, transport.data.gouv.fr",
        licence = "Licence Ouverte 2.0 (Etalab)",
    )

    override val coverage = "Routes nationales et autoroutes non concédées gérées par l'État (DIR). " +
        "Pas les autoroutes à péage des sociétés concessionnaires."

    override fun refresh(http: HttpFetcher, store: TrafficStore, nowMs: Long): ProviderUpdate {
        val events = eventsUrl?.let { url ->
            fetch(http, store, Feed(FEED_EVENTS, url) { Datex2Parser.parseSituations(it, source) }, nowMs)
        } ?: Fetched(RefreshStatus.UNCHANGED, null, null, null)
        val speeds = fetch(http, store, Feed(FEED_SPEEDS, speedsUrl) { Datex2Parser.parseMeasurements(it) }, nowMs)
        val sites =
            fetch(http, store, Feed(FEED_SITES, sitesUrl, sitesMaxAgeMs) { DirSiteTable.parseStrict(it) }, nowMs)
        val errors = listOfNotNull(events.error, speeds.error, sites.error)
        if (events.value == null && speeds.value == null) {
            return ProviderUpdate(RefreshStatus.UNAVAILABLE, null, emptyMap(), errors)
        }
        val locations = sites.value.orEmpty()
        val snapshot = TrafficSnapshot(
            source = source,
            eventsFeed = events.times(events.value?.publishedAtMs),
            speedsFeed = speeds.times(speeds.value?.publishedAtMs),
            events = events.value?.events.orEmpty(),
            speeds = speeds.value?.values.orEmpty().map {
                SpeedObservation(
                    it.siteId,
                    it.speedKmh,
                    it.flowVehPerHour,
                    it.measuredAtMs,
                    locations[it.siteId]?.points?.first(),
                    source,
                )
            },
        )
        val statuses = setOf(events.status, speeds.status)
        val status = when {
            RefreshStatus.UPDATED in statuses && RefreshStatus.FROM_CACHE !in statuses -> RefreshStatus.UPDATED
            statuses.all { it == RefreshStatus.UNCHANGED || it == RefreshStatus.UPDATED } -> RefreshStatus.UNCHANGED
            else -> RefreshStatus.FROM_CACHE
        }
        return ProviderUpdate(status, snapshot, locations, errors)
    }

    /** @param maxAgeMs a stored copy checked less than this ago is used without asking the server (0 = always ask). */
    private class Feed<T : Any>(val name: String, val url: String, val maxAgeMs: Long = 0, val parse: (ByteArray) -> T)

    private data class Fetched<T>(
        val status: RefreshStatus,
        val stored: StoredFeed?,
        val value: T?,
        val error: String?,
    ) {
        fun times(publishedAtMs: Long?): FeedTimes? =
            stored?.takeIf { value != null }?.let { FeedTimes(publishedAtMs, it.changedAtMs, it.checkedAtMs) }
    }

    private fun <T : Any> fetch(http: HttpFetcher, store: TrafficStore, spec: Feed<T>, nowMs: Long): Fetched<T> {
        val stored = store.load(ID, spec.name)
        val cached = stored?.let { parseOrNull(it.bytes, spec.parse) }
        // The last copy that is still valid, with its parsed content; null when nothing usable is stored.
        val last = if (stored != null && cached != null) Last(stored, cached) else null
        if (last != null && spec.maxAgeMs > 0 && nowMs - last.feed.checkedAtMs in 0..spec.maxAgeMs) {
            return Fetched(RefreshStatus.UNCHANGED, last.feed, last.value, null)
        }
        val response = try {
            http.get(spec.url, last?.feed?.etag, Datex2Parser.MAX_BYTES)
        } catch (e: IOException) {
            return fallback(spec, last, "network ${e.message}")
        }
        return handle(response, spec, last, store, nowMs)
    }

    private data class Last<T>(val feed: StoredFeed, val value: T)

    private fun <T : Any> fallback(spec: Feed<T>, last: Last<T>?, error: String): Fetched<T> {
        val status = if (last != null) RefreshStatus.FROM_CACHE else RefreshStatus.UNAVAILABLE
        return Fetched(status, last?.feed, last?.value, "${spec.name}: $error")
    }

    private fun <T : Any> handle(
        response: HttpResponse,
        spec: Feed<T>,
        last: Last<T>?,
        store: TrafficStore,
        nowMs: Long,
    ): Fetched<T> {
        val body = response.body
        return when {
            response.status == HttpResponse.NOT_MODIFIED && last != null -> unchanged(store, last, response, nowMs)

            response.status != HttpResponse.OK || body == null -> fallback(spec, last, "HTTP ${response.status}")

            body.size > Datex2Parser.MAX_BYTES -> fallback(spec, last, "response too large (${body.size} bytes)")

            // Same bytes again: the server is reachable but the content did not change; changedAt stays.
            last != null && body.contentEquals(last.feed.bytes) -> unchanged(store, last, response, nowMs)

            else -> {
                val parsed = try {
                    spec.parse(body)
                } catch (e: TrafficFormatException) {
                    return fallback(spec, last, "invalid content, previous copy kept (${e.message})")
                }
                val fresh = StoredFeed(ID, spec.name, nowMs, nowMs, response.etag, body)
                saveQuietly(store, fresh)
                Fetched(RefreshStatus.UPDATED, fresh, parsed, null)
            }
        }
    }

    private fun <T : Any> unchanged(
        store: TrafficStore,
        last: Last<T>,
        response: HttpResponse,
        nowMs: Long,
    ): Fetched<T> {
        val confirmed = last.feed.copy(checkedAtMs = nowMs, etag = response.etag ?: last.feed.etag)
        saveQuietly(store, confirmed)
        return Fetched(RefreshStatus.UNCHANGED, confirmed, last.value, null)
    }

    /** A failed disk write must not lose the data just downloaded: it stays usable in memory. */
    private fun saveQuietly(store: TrafficStore, feed: StoredFeed) {
        try {
            store.save(feed)
        } catch (_: IOException) {
            // Kept in memory for this refresh; the next refresh tries again.
        }
    }

    private fun <T : Any> parseOrNull(bytes: ByteArray, parse: (ByteArray) -> T): T? = try {
        parse(bytes)
    } catch (_: TrafficFormatException) {
        null
    }

    companion object {
        const val ID = "bison-fute-dir"
        const val FEED_EVENTS = "events"
        const val FEED_SPEEDS = "speeds"
        const val FEED_SITES = "sites"
        private const val BASE = "https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR"
    }
}

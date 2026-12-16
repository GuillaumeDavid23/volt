package fr.hexoria.volt.ev.traffic

import java.io.ByteArrayInputStream
import java.io.IOException

/** HTTP abstraction so the engine stays testable and the app keeps control of networking (Wi-Fi only, etc.). */
fun interface HttpFetcher {
    /** Conditional GET. Throws [IOException] when offline. */
    @Throws(IOException::class)
    fun get(url: String, etag: String?): HttpResponse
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
    /** New data downloaded. */
    UPDATED,

    /** Server says nothing changed; the cached file is confirmed current. */
    NOT_MODIFIED,

    /** Network failed: the last stored file is used with its original age. */
    FROM_CACHE,

    /** Network failed and nothing is stored: no traffic from this provider. */
    UNAVAILABLE,
}

/** @param error last network error, kept for the diagnostics screen. */
data class ProviderUpdate(
    val status: RefreshStatus,
    val snapshot: TrafficSnapshot?,
    val speedLocations: Map<String, TrafficLocation>,
    val error: IOException? = null,
)

/**
 * A traffic source. Bison Futé is the first; TomTom, HERE or a VoltNav community feed would be other
 * implementations producing the same [TrafficSnapshot]. Nothing in routing depends on a provider.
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
    private val eventsUrl: String = "$BASE/Evenementiel-DIR/grt/RRN/content.xml",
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
        val events = fetch(http, store, Feed(FEED_EVENTS, eventsUrl, maxAgeMs = 0), nowMs)
        val speeds = fetch(http, store, Feed(FEED_SPEEDS, speedsUrl, maxAgeMs = 0), nowMs)
        val sites = fetch(http, store, Feed(FEED_SITES, sitesUrl, sitesMaxAgeMs), nowMs)
        val error = events.error ?: speeds.error ?: sites.error
        if (events.feed == null && speeds.feed == null) {
            return ProviderUpdate(RefreshStatus.UNAVAILABLE, null, emptyMap(), error)
        }

        val parsedEvents = events.feed?.let { Datex2Parser.parseSituations(ByteArrayInputStream(it.bytes), source) }
        val parsedSpeeds = speeds.feed?.let { Datex2Parser.parseMeasurements(ByteArrayInputStream(it.bytes)) }
        val locations = sites.feed?.let { DirSiteTable.parse(it.bytes.toString(Charsets.UTF_8)) }.orEmpty()
        val snapshot = TrafficSnapshot(
            source = source,
            // The oldest of the two files sets the age: never present the pair as fresher than it is.
            fetchedAtMs = listOfNotNull(events.feed?.fetchedAtMs, speeds.feed?.fetchedAtMs).min(),
            publishedAtMs = parsedEvents?.publishedAtMs,
            events = parsedEvents?.events.orEmpty(),
            speeds = parsedSpeeds?.values.orEmpty().map {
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
            RefreshStatus.UPDATED in statuses -> RefreshStatus.UPDATED
            statuses == setOf(RefreshStatus.NOT_MODIFIED) -> RefreshStatus.NOT_MODIFIED
            else -> RefreshStatus.FROM_CACHE
        }
        return ProviderUpdate(status, snapshot, locations, error)
    }

    /** @param maxAgeMs a stored copy younger than this is used without asking the server (0 = always ask). */
    private data class Feed(val name: String, val url: String, val maxAgeMs: Long)

    private data class Fetched(val status: RefreshStatus, val feed: StoredFeed?, val error: IOException? = null)

    private fun fetch(http: HttpFetcher, store: TrafficStore, spec: Feed, nowMs: Long): Fetched {
        val name = spec.name
        val stored = store.load(ID, name)
        if (stored != null && spec.maxAgeMs > 0 && nowMs - stored.fetchedAtMs in 0..spec.maxAgeMs) {
            return Fetched(RefreshStatus.NOT_MODIFIED, stored)
        }
        val response = try {
            http.get(spec.url, stored?.etag)
        } catch (e: IOException) {
            return Fetched(if (stored != null) RefreshStatus.FROM_CACHE else RefreshStatus.UNAVAILABLE, stored, e)
        }
        return when {
            response.status == HttpResponse.NOT_MODIFIED && stored != null -> {
                val confirmed = stored.copy(fetchedAtMs = nowMs)
                store.save(confirmed)
                Fetched(RefreshStatus.NOT_MODIFIED, confirmed)
            }

            response.status == HttpResponse.OK && response.body != null -> {
                val fresh = StoredFeed(ID, name, nowMs, response.etag, response.body)
                store.save(fresh)
                Fetched(RefreshStatus.UPDATED, fresh)
            }

            else -> Fetched(if (stored != null) RefreshStatus.FROM_CACHE else RefreshStatus.UNAVAILABLE, stored)
        }
    }

    companion object {
        const val ID = "bison-fute-dir"
        const val FEED_EVENTS = "events"
        const val FEED_SPEEDS = "speeds"
        const val FEED_SITES = "sites"
        private const val BASE = "https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR"
    }
}

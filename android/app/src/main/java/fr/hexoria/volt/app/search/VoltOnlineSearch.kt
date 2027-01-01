package fr.hexoria.volt.app.search

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.Map
import app.organicmaps.sdk.api.RequestType
import app.organicmaps.sdk.search.Popularity
import app.organicmaps.sdk.search.SearchResult
import app.organicmaps.sdk.util.ConnectionState
import app.organicmaps.sdk.util.Distance
import fr.hexoria.volt.ev.nav.ArrivalMark
import fr.hexoria.volt.ev.search.OnlineResult
import fr.hexoria.volt.ev.search.OnlineSearchJson
import fr.hexoria.volt.ev.search.OnlineSearchPolicy
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Optional online search (docs/volt/ONLINE_SEARCH.md), off by default. Only when the user switched it on, the text
 * the search runs and a position rounded to 0.05° go to the configured service, with the local search. Turning it
 * off cancels what is pending at once.
 */
object VoltOnlineSearch {
    const val KEY_ENABLED = "volt_online_search"
    const val KEY_ENDPOINT = "volt_online_search_url"
    internal const val KEY_PROBED_AT = "volt_online_search_probed_at"
    internal const val KEY_READY_AT = "volt_online_search_ready_at"
    private const val TAG = "VoltOnlineSearch"
    private const val TIMEOUT_MS = 2_000
    private const val MAX_BODY_BYTES = 64 * 1024
    private const val MAX_HEALTH_BYTES = 4 * 1024
    private const val KEPT_TOWNS = 50

    /** About ten metres: the map keeps a point a little less finely than the service gives it. */
    private const val SAME_POINT_DEG = 1e-4

    /** The app and its version only: never the phone's model nor its Android build. */
    private val USER_AGENT = "VoltNav/${app.organicmaps.BuildConfig.VERSION_NAME}"

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "VoltOnlineSearch") }
    private val generation = AtomicInteger()

    @Volatile private var towns: List<Pair<Double, Double>> = emptyList()

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_ENABLED, enabled) }
        if (!enabled) cancel()
    }

    /** The service address: VoltNav's relay, unless a tester set another (the local prototype). */
    fun endpoint(context: Context): String =
        prefs(context).getString(KEY_ENDPOINT, "").orEmpty().trim().ifEmpty { OnlineSearchPolicy.DEFAULT_ENDPOINT }

    /** The service answered its health check lately: until then the question is never shown. */
    fun isServiceReady(context: Context): Boolean =
        OnlineSearchPolicy.isReady(prefs(context).getLong(KEY_READY_AT, 0), System.currentTimeMillis())

    /**
     * Asks the service, at most every few hours and only with a network, whether it answers: a GET of /healthz,
     * with no text, position nor identifier.
     */
    @JvmStatic
    fun probeIfDue(context: Context) {
        val app = context.applicationContext
        val prefs = prefs(app)
        val now = System.currentTimeMillis()
        val due = OnlineSearchPolicy.shouldProbe(prefs.getLong(KEY_PROBED_AT, 0), now)
        if (!due || !ConnectionState.INSTANCE.isConnected) return
        val health = OnlineSearchPolicy.healthUrl(endpoint(app))?.takeIf { OnlineSearchPolicy.isAllowedEndpoint(it) }
            ?: return
        prefs.edit { putLong(KEY_PROBED_AT, now) }
        worker.execute {
            val ok = runCatching { get(health) }.getOrNull()?.let { (status, body) ->
                OnlineSearchPolicy.isHealthy(status, body)
            } == true
            prefs.edit { if (ok) putLong(KEY_READY_AT, System.currentTimeMillis()) else remove(KEY_READY_AT) }
        }
    }

    fun setEndpoint(context: Context, url: String) = prefs(context).edit { putString(KEY_ENDPOINT, url.trim()) }

    fun isConfigured(context: Context): Boolean = OnlineSearchPolicy.isAllowedEndpoint(endpoint(context))

    /** Nothing is sent to a service that has not answered its health check, even when switched on. */
    fun isActive(context: Context): Boolean = isEnabled(context) && isConfigured(context) && isServiceReady(context)

    /** Drops a pending or running request: its answer will be ignored. */
    @JvmStatic
    fun cancel() {
        generation.incrementAndGet()
        main.removeCallbacksAndMessages(null)
    }

    /**
     * A search for [query] starts (the screen already debounced the typing). If the user switched the service on,
     * sends the text and the rounded position (none when [lat] is null) at once, and gives [onResults] the online
     * results, on the main thread, only if nothing replaced the request. Local rows never wait for it.
     */
    @JvmStatic
    fun onSearchStarted(
        context: Context,
        query: String,
        lat: Double?,
        lon: Double?,
        onResults: (Array<SearchResult>) -> Unit,
    ) {
        cancel()
        val startMs = SystemClock.elapsedRealtime()
        val app = context.applicationContext
        val online = ConnectionState.INSTANCE.isConnected
        if (!isActive(app) || !OnlineSearchPolicy.shouldAskAtStart(query, enabled = true, online = online)) return
        val mine = generation.get()
        val url = endpoint(app)
        val text = query.trim()
        worker.execute {
            if (generation.get() != mine || !isActive(app)) return@execute
            val body = OnlineSearchJson.request(text, lat, lon)
            val results = runCatching { post(url, body, startMs) }
                .onFailure { Log.w(TAG, "Online search failed: ${it.javaClass.simpleName}") }
                .getOrDefault(emptyList())
            if (results.isEmpty()) return@execute
            towns = (results.filter { it.isTown }.map { it.lat to it.lon } + towns).distinct().take(KEPT_TOWNS)
            val rows = results.map { toSearchResult(app, it) }.toTypedArray()
            main.post {
                val inTime = OnlineSearchPolicy.remainingMs(startMs, SystemClock.elapsedRealtime()) > 0
                if (inTime && generation.get() == mine && isActive(app)) onResults(rows)
            }
        }
    }

    /** A town the service gave lately is there: neither its row nor its pin on the map keeps what it is. */
    internal fun isTown(lat: Double, lon: Double): Boolean =
        towns.any { (tLat, tLon) -> abs(tLat - lat) < SAME_POINT_DEG && abs(tLon - lon) < SAME_POINT_DEG }

    @VisibleForTesting
    internal fun forgetTowns(vararg known: Pair<Double, Double>) {
        towns = known.toList()
    }

    /** Shows an online result on the map as a pin with its place page (the core does not know it). */
    @JvmStatic
    fun show(result: SearchResult) {
        if (Framework.nativeParseAndSetApiUrl(ArrivalMark.url(result.lat, result.lon, result.name)) ==
            RequestType.MAP
        ) {
            Map.executeMapApiRequest()
        }
    }

    /** Every wait is bounded by what is left of the search's budget; an answer read too late is dropped. */
    private fun post(endpoint: String, body: String, startMs: Long): List<OnlineResult> {
        fun left() = OnlineSearchPolicy.remainingMs(startMs, SystemClock.elapsedRealtime())
        if (left() <= 0) return emptyList()
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = left().coerceAtLeast(1).toInt()
            connection.readTimeout = left().coerceAtLeast(1).toInt()
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return emptyList()
            val bytes = connection.inputStream.use { it.readNBytesCompat(MAX_BODY_BYTES) }
            if (left() <= 0) return emptyList()
            return OnlineSearchJson.results(String(bytes, Charsets.UTF_8))
        } finally {
            connection.disconnect()
        }
    }

    private fun get(url: String): Pair<Int, String> {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", USER_AGENT)
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) return status to ""
            val bytes = connection.inputStream.use { it.readNBytesCompat(MAX_HEALTH_BYTES) }
            return status to String(bytes, Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (out.size() < max) {
            val n = read(buffer, 0, minOf(buffer.size, max - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun toSearchResult(context: Context, r: OnlineResult): SearchResult {
        val type = context.getString(R.string.volt_online_result_type)
        val provenance = if (r.sourceDate != null) {
            context.getString(R.string.volt_online_result_source_dated, r.source, r.sourceDate)
        } else {
            r.source
        }
        val description = SearchResult.Description(
            type,
            r.address,
            Distance.EMPTY,
            provenance,
            SearchResult.OPEN_NOW_UNKNOWN,
            0,
            0,
            false,
        )
        return SearchResult(r.name, description, r.lat, r.lon, IntArray(0), IntArray(0), Popularity.defaultInstance())
    }

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)
}

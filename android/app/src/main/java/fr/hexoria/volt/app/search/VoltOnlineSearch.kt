package fr.hexoria.volt.app.search

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.Map
import app.organicmaps.sdk.api.RequestType
import app.organicmaps.sdk.search.Popularity
import app.organicmaps.sdk.search.SearchResult
import app.organicmaps.sdk.util.ConnectionState
import app.organicmaps.sdk.util.Distance
import fr.hexoria.volt.ev.nav.ArrivalMark
import fr.hexoria.volt.ev.search.LocalOutcome
import fr.hexoria.volt.ev.search.LocalPoint
import fr.hexoria.volt.ev.search.OnlineResult
import fr.hexoria.volt.ev.search.OnlineSearchJson
import fr.hexoria.volt.ev.search.OnlineSearchPolicy
import fr.hexoria.volt.ev.search.SearchDedup
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Optional online complement of the search (docs/volt/ONLINE_SEARCH.md), off by default. Only when the user
 * switched it on, and only for a finished text the local search answered poorly, the text and a position rounded
 * to about 1 km go to the configured service. Turning it off cancels what is pending at once.
 */
object VoltOnlineSearch {
    const val KEY_ENABLED = "volt_online_search"
    const val KEY_ENDPOINT = "volt_online_search_url"
    private const val TAG = "VoltOnlineSearch"
    private const val TIMEOUT_MS = 2_000
    private const val MAX_BODY_BYTES = 64 * 1024

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "VoltOnlineSearch") }
    private val generation = AtomicInteger()

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_ENABLED, enabled) }
        if (!enabled) cancel()
    }

    /** The service address. No VoltNav service is online yet: empty unless a tester sets the local prototype. */
    fun endpoint(context: Context): String = prefs(context).getString(KEY_ENDPOINT, "").orEmpty().trim()

    fun setEndpoint(context: Context, url: String) = prefs(context).edit { putString(KEY_ENDPOINT, url.trim()) }

    fun isActive(context: Context): Boolean =
        isEnabled(context) && OnlineSearchPolicy.isAllowedEndpoint(endpoint(context))

    /** Drops a pending or running request: its answer will be ignored. */
    @JvmStatic
    fun cancel() {
        generation.incrementAndGet()
        main.removeCallbacksAndMessages(null)
    }

    /**
     * The local search for [query] ended with [local]. After the debounce, asks the service if the policy allows
     * it, and gives [onResults] the online results, on the main thread, only if nothing replaced the request.
     */
    @JvmStatic
    fun onLocalResults(
        context: Context,
        query: String,
        local: Array<SearchResult>,
        onResults: (Array<SearchResult>) -> Unit,
    ) {
        cancel()
        val app = context.applicationContext
        val outcome = outcomeOf(query, local)
        val online = ConnectionState.INSTANCE.isConnected
        if (!isActive(app) || !OnlineSearchPolicy.shouldAsk(query, outcome, enabled = true, online = online)) return
        val mine = generation.get()
        val url = endpoint(app)
        val localPoints = local.filter {
            it.type == SearchResult.TYPE_RESULT
        }.map { LocalPoint(it.name, it.lat, it.lon) }
        val position = MwmApplication.from(app).locationHelper.savedLocation
        val lat = position?.latitude
        val lon = position?.longitude
        main.postDelayed({
            worker.execute {
                if (generation.get() != mine || !isActive(app)) return@execute
                val results = runCatching { post(url, OnlineSearchJson.request(query, lat, lon)) }
                    .onFailure { Log.w(TAG, "Online search failed: ${it.javaClass.simpleName}") }
                    .getOrDefault(emptyList())
                val fresh = SearchDedup.dropKnown(results, localPoints)
                if (fresh.isEmpty()) return@execute
                val rows = fresh.map { toSearchResult(app, it) }.toTypedArray()
                main.post { if (generation.get() == mine && isActive(app)) onResults(rows) }
            }
        }, OnlineSearchPolicy.DEBOUNCE_MS)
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

    private fun outcomeOf(query: String, local: Array<SearchResult>): LocalOutcome {
        val results = local.filter { it.type == SearchResult.TYPE_RESULT }
        val number = Regex("\\d+").find(query)?.value
        val exact = number != null && results.any { r -> Regex("(^|\\D)$number(\\D|$)").containsMatchIn(r.name) }
        return LocalOutcome(results.size, exact)
    }

    private fun post(endpoint: String, body: String): List<OnlineResult> {
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return emptyList()
            val bytes = connection.inputStream.use { it.readNBytesCompat(MAX_BODY_BYTES) }
            return OnlineSearchJson.results(String(bytes, Charsets.UTF_8))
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

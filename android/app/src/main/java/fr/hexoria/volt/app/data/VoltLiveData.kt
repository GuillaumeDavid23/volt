package fr.hexoria.volt.app.data

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.BuildConfig
import fr.hexoria.volt.ev.fuel.FuelPricesCache
import fr.hexoria.volt.ev.traffic.NationalTrafficFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import org.json.JSONObject

/**
 * Small files the server refreshes often (traffic every few minutes, fuel prices every hour), downloaded the same
 * way: the index with If-None-Match, then the file it names only when its SHA-256 changed, checked before use.
 * Nothing is sent but the request itself: no position, destination or identifier. Without network the last
 * valid copy stays in use and its age is shown by the screens.
 */
object VoltLiveData {
    enum class Feed(val indexPath: String, internal val etagKey: String, internal val shaKey: String) {
        TRAFFIC("traffic/traffic-FR.json", "volt_live_traffic_etag", "volt_live_traffic_sha"),
        FUEL("packs/fuel/fuel-prices-FR.json", "volt_live_fuel_etag", "volt_live_fuel_sha"),
        FUEL_BRANDS("packs/fuel/fuel-brands-osm-FR.json", "volt_live_fuel_brands_etag", "volt_live_fuel_brands_sha"),
    }

    sealed interface Outcome {
        data object Unchanged : Outcome

        data class Updated(val sha256: String) : Outcome

        data class Failed(val reason: String) : Outcome
    }

    /** Last traffic file read, and until when it is valid (from its index). */
    data class Traffic(val file: NationalTrafficFile, val validUntilS: Long)

    @Volatile
    var traffic: Traffic? = null
        private set

    private const val MAX_INDEX_BYTES = 64L * 1024
    private const val MAX_TRAFFIC_BYTES = 8L * 1024 * 1024
    private const val TIMEOUT_MS = 15_000

    fun enabled(): Boolean = BuildConfig.VOLT_MAPS_BASE_URL.isNotEmpty()

    private const val FUEL_EVERY_MS = 60 * 60 * 1000L
    private const val FUEL_RETRY_MS = 5 * 60 * 1000L
    private const val KEY_FUEL_CHECKED = "volt_live_fuel_checked_ms"
    private const val KEY_TRAFFIC_VALID_UNTIL = "volt_live_traffic_valid_until_s"
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "volt-live-data").apply { isDaemon = true }
    }

    /**
     * Fuel prices, then their OpenStreetMap brands, at most once an hour, and only when the selected vehicle burns
     * fuel: an electric car never downloads them. [done] runs on the worker thread: Updated when either changed.
     */
    fun refreshFuelIfDue(context: Context, done: (Outcome) -> Unit = {}) {
        val app = context.applicationContext
        if (!enabled() || fr.hexoria.volt.app.VoltGarage.selected(app)?.powertrain?.burnsFuel != true) return
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_FUEL_CHECKED, 0L) < FUEL_EVERY_MS) return
        // Marked as a failure until it ends: an app killed meanwhile tries again in minutes, not in an hour.
        prefs.edit { putLong(KEY_FUEL_CHECKED, now - FUEL_EVERY_MS + FUEL_RETRY_MS) }
        worker.execute {
            val prices = refresh(app, Feed.FUEL)
            // OpenStreetMap brands (weekly on the server, unchanged most hours): prices still work without them,
            // and new brands alone are reported as an update so the screens read them.
            val brands = if (prices !is Outcome.Failed) refresh(app, Feed.FUEL_BRANDS) else null
            val outcome = if (prices is Outcome.Unchanged && brands is Outcome.Updated) brands else prices
            // No network when the app started: not an hour without prices.
            if (outcome !is Outcome.Failed) prefs.edit { putLong(KEY_FUEL_CHECKED, now) }
            done(outcome)
        }
    }

    /** Blocking: call it from a worker thread. */
    @Suppress("TooGenericExceptionCaught")
    fun refresh(context: Context, feed: Feed): Outcome {
        if (!enabled()) return Outcome.Failed("no server in this build")
        val app = context.applicationContext
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val base = BuildConfig.VOLT_MAPS_BASE_URL
        val auth = VoltDataManager.serverAuthorization(app)
        return try {
            val c = connect(base + feed.indexPath, auth)
            prefs.getString(feed.etagKey, null)?.let { c.setRequestProperty("If-None-Match", it) }
            val code = c.responseCode
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                c.disconnect()
                return if (forgetIfMissing(app, feed)) refresh(app, feed) else unchanged(app, feed)
            }
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            val etag = c.getHeaderField("ETag")
            val index = JSONObject(String(c.inputStream.use { read(it, MAX_INDEX_BYTES) }))
            c.disconnect()
            val sha = index.getString("sha256")
            val outcome = if (sha == prefs.getString(feed.shaKey, null) && installed(app, feed)) {
                Outcome.Unchanged
            } else {
                download(app, feed, index.getString("file"), sha, auth)
                Outcome.Updated(sha)
            }
            val validUntilS = index.optLong("valid_until_s")
            if (feed == Feed.TRAFFIC) loadTraffic(app, validUntilS)
            prefs.edit {
                // A 304 after a restart keeps the validity the index gave, not the file's production time.
                if (feed == Feed.TRAFFIC) putLong(KEY_TRAFFIC_VALID_UNTIL, validUntilS)
                putString(feed.shaKey, sha)
                if (etag != null) putString(feed.etagKey, etag) else remove(feed.etagKey)
            }
            outcome
        } catch (e: Exception) {
            Outcome.Failed(e.javaClass.simpleName)
        }
    }

    /** 304: the copy on the phone is current; traffic read again after a restart, with the validity of its index. */
    private fun unchanged(context: Context, feed: Feed): Outcome {
        if (feed == Feed.TRAFFIC && traffic == null) {
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            loadTraffic(context, prefs.getLong(KEY_TRAFFIC_VALID_UNTIL, 0L).takeIf { it > 0 })
        }
        return Outcome.Unchanged
    }

    /** Same index, but the file behind it is gone or unreadable: true once forgotten, to ask again unconditionally. */
    private fun forgetIfMissing(context: Context, feed: Feed): Boolean {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        if (installed(context, feed) || prefs.getString(feed.etagKey, null) == null) return false
        prefs.edit {
            remove(feed.etagKey)
            remove(feed.shaKey)
        }
        return true
    }

    private fun download(context: Context, feed: Feed, name: String, sha256: String, auth: String?) {
        require(name.matches(Regex("[A-Za-z0-9._-]+")) && !name.startsWith(".")) { "bad file name" }
        val dir = feed.indexPath.substringBeforeLast('/')
        val f = connect("${BuildConfig.VOLT_MAPS_BASE_URL}$dir/$name", auth)
        try {
            if (f.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${f.responseCode}")
            f.inputStream.use { install(context, feed, it, sha256) }
        } finally {
            f.disconnect()
        }
    }

    private fun connect(url: String, auth: String?): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = false
            if (auth != null) setRequestProperty("Authorization", auth)
        }

    private fun trafficFile(context: Context) = File(context.noBackupFilesDir, "traffic/traffic-FR.tsv.gz")

    private fun fuelCache(context: Context) = FuelPricesCache(File(context.filesDir, "fuel-prices"))

    private fun installed(context: Context, feed: Feed) = when (feed) {
        Feed.TRAFFIC -> trafficFile(context).isFile
        Feed.FUEL -> fuelCache(context).load("FR") != null
        Feed.FUEL_BRANDS -> fuelCache(context).loadBrands("FR") != null
    }

    private fun install(context: Context, feed: Feed, input: InputStream, sha256: String) {
        when (feed) {
            Feed.FUEL -> fuelCache(context).install("FR", input, sha256)

            Feed.FUEL_BRANDS -> fuelCache(context).installBrands("FR", input, sha256)

            Feed.TRAFFIC -> {
                val bytes = read(input, MAX_TRAFFIC_BYTES)
                val got = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                if (got != sha256) throw IOException("traffic file does not match its index")
                NationalTrafficFile.parse(gunzip(bytes)) // refuse an unreadable file before it replaces the last one
                val target = trafficFile(context)
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, ".${target.name}.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(target)) throw IOException("cannot replace the traffic file")
            }
        }
    }

    /** [validUntilS] null keeps the last known validity, else the file's production time (shown as stale). */
    private fun loadTraffic(context: Context, validUntilS: Long?) {
        val f = trafficFile(context)
        if (!f.isFile) return
        val file = NationalTrafficFile.parse(gunzip(f.readBytes()))
        traffic = Traffic(file, validUntilS ?: traffic?.validUntilS ?: file.producedS)
    }

    private fun gunzip(bytes: ByteArray) = GZIPInputStream(bytes.inputStream()).bufferedReader().readText()

    private fun read(input: InputStream, max: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > max) throw IOException("file too large")
        }
        return out.toByteArray()
    }

    /** Forgets the traffic copy (it may only be used while its events live). */
    fun clearTraffic(context: Context) {
        traffic = null
        trafficFile(context).delete()
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            remove(Feed.TRAFFIC.etagKey)
            remove(Feed.TRAFFIC.shaKey)
            remove(KEY_TRAFFIC_VALID_UNTIL)
        }
    }
}

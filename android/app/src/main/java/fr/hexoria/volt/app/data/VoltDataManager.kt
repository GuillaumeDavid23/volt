package fr.hexoria.volt.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.BuildConfig
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.search.PlacesPacks
import fr.hexoria.volt.app.places.VoltPlacesStore
import fr.hexoria.volt.app.update.VoltUpdates
import fr.hexoria.volt.ev.packs.DataCatalog
import fr.hexoria.volt.ev.packs.DataPackAction
import fr.hexoria.volt.ev.packs.DataPackDevice
import fr.hexoria.volt.ev.packs.DataPackGroups
import fr.hexoria.volt.ev.packs.DataPackInstaller
import fr.hexoria.volt.ev.packs.DataPackManifest
import fr.hexoria.volt.ev.packs.DataPackPlan
import fr.hexoria.volt.ev.packs.Ed25519
import fr.hexoria.volt.ev.packs.InstalledDataPack
import fr.hexoria.volt.ev.telemetry.TelemetryTypes
import fr.hexoria.volt.ev.telemetry.VoltTelemetry
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The one download manager of the offline data packs (docs/volt/DATA_CONTRACT.md): reads the catalog, the
 * manifests of the countries of the maps on the phone, plans the packs of those map regions (each file once) and
 * installs them. Maps stay with the Organic Maps storage, which already downloads, checks and updates them.
 *
 * No catalog is published yet and catalogs are not signed yet: the catalog address can only be set in a debug
 * build (Réglages > Recherche hors ligne). A release build has no address and does nothing.
 */
object VoltDataManager {
    private const val TAG = "VoltData"
    const val KEY_CATALOG_URL = "volt_data_catalog_url"
    const val KEY_WIFI_ONLY = "volt_data_wifi_only"
    const val NO_CATALOG = "no catalog"
    const val ACCESS_DENIED = "access denied"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_MANIFEST_BYTES = 4L * 1024 * 1024
    private val MAP_VERSION_DIR = Regex("^\\d{6}$")
    private const val KEYS_DIR = "volt/data-keys"
    private const val MAIN_WAIT_S = 10L

    /** Snapshot delivered on the main thread. */
    data class State(
        val running: Boolean = false,
        val checkedAtMs: Long? = null,
        val mapsVersion: Long? = null,
        val actions: List<DataPackAction> = emptyList(),
        val unused: List<InstalledDataPack> = emptyList(),
        /** Id of the pack being downloaded and how far it got. */
        val current: String? = null,
        val lastError: String? = null,
        val lastCancelled: Boolean = false,
        /** Test build without a data key yet: the catalog was accepted unsigned (docs/volt/DATA_KEYS.md). */
        val unsigned: Boolean = false,
    ) {
        val pending: List<DataPackAction.Download> get() = actions.filterIsInstance<DataPackAction.Download>()
    }

    fun interface Listener {
        fun onChange(state: State)
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<Listener>()

    @Volatile
    private var cancelled = false

    /** HTTP Basic header for the private data server, read at the start of each run. */
    @Volatile
    private var serverAuth: String? = null
    private var checkedAtStart = false

    /** Main thread only. */
    var state = State()
        private set

    fun addListener(listener: Listener) {
        listeners += listener
        listener.onChange(state)
    }

    fun removeListener(listener: Listener) {
        listeners -= listener
    }

    private fun post(newState: State) = main.post {
        state = newState
        listeners.forEach { it.onChange(newState) }
    }

    fun catalogUrl(context: Context): String? {
        if (!BuildConfig.DEBUG) return null
        val base = BuildConfig.VOLT_MAPS_BASE_URL
        val url = PreferenceManager.getDefaultSharedPreferences(context).getString(KEY_CATALOG_URL, "").orEmpty()
            .ifBlank { if (base.isEmpty()) "" else "${base}catalog.json" }
        return url.trim().takeIf { it.startsWith("https://") || it.startsWith("http://10.0.2.2:") }
    }

    fun setCatalogUrl(context: Context, url: String) =
        PreferenceManager.getDefaultSharedPreferences(context).edit { putString(KEY_CATALOG_URL, url.trim()) }

    fun isWifiOnly(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_WIFI_ONLY, true)

    fun setWifiOnly(context: Context, wifiOnly: Boolean) =
        PreferenceManager.getDefaultSharedPreferences(context).edit { putBoolean(KEY_WIFI_ONLY, wifiOnly) }

    /** Map regions downloaded on this phone (World files excluded), from the map folders of the core. */
    fun mapRegions(): Set<String> {
        val root = File(Framework.nativeGetWritableDir())
        return root.listFiles { f -> f.isDirectory && MAP_VERSION_DIR.matches(f.name) }.orEmpty()
            .flatMap { dir -> dir.listFiles { f -> f.name.endsWith(".mwm") }.orEmpty().toList() }
            .map { it.name.removeSuffix(".mwm") }
            .filterNot { it.startsWith("World") }
            .toSet()
    }

    /** Packs on the phone with their manifest id; the version of a pack is its source date. */
    fun installed(context: Context): List<InstalledDataPack> = VoltPlacesStore.installed(context).map {
        InstalledDataPack(it.id, it.generated)
    }

    /** Main thread. Reads the catalog and plans, downloading nothing. */
    fun check(context: Context) = start(context, download = false)

    /**
     * Main thread, once per process, on builds with a private map server: the signed catalog is the only way new maps
     * reach the core (the native data_version.json check, which nothing signs, is off on those builds).
     */
    fun checkAtStart(context: Context) {
        if (checkedAtStart || BuildConfig.VOLT_MAPS_BASE_URL.isEmpty()) return
        checkedAtStart = true
        check(context)
    }

    /** Main thread. Reads the catalog again and installs every planned pack. */
    fun downloadAll(context: Context) = start(context, download = true)

    fun cancel() {
        cancelled = true
    }

    private fun start(context: Context, download: Boolean) {
        if (state.running) return
        val app = context.applicationContext
        val url = catalogUrl(app)
        if (url == null) {
            post(State(lastError = NO_CATALOG))
            return
        }
        cancelled = false
        serverAuth = serverAuthorization(app)
        state = state.copy(running = true, lastError = null, lastCancelled = false)
        post(state)
        worker.execute { run(app, url, download) }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun run(context: Context, url: String, download: Boolean) {
        var result: State
        try {
            result = plan(context, url)
            post(result.copy(running = download))
            if (download) result = install(context, result)
        } catch (e: Throwable) {
            // Network, bad manifest, full disk: the run must end and the screen must know; installed packs stay.
            Log.w(TAG, "Data packs: ${e.message}", e)
            if (!cancelled) {
                VoltTelemetry.emit(
                    TelemetryTypes.DOWNLOAD_ERROR,
                    mapOf("kind" to if (download) "pack" else "catalog", "reason" to e.javaClass.simpleName),
                )
            }
            result = state.copy(lastError = e.message ?: e.javaClass.simpleName, lastCancelled = cancelled)
        }
        post(result.copy(running = false, current = null))
    }

    private fun plan(context: Context, url: String): State {
        val keys = dataKeys(context)
        val catalogBytes = fetch(url, null)
        val unsigned = !checkSignature(catalogBytes, url, keys)
        val catalog = DataCatalog.parse(String(catalogBytes, Charsets.UTF_8), BuildConfig.DEBUG)
        // A map release that cannot be applied must not stop the packs: logged, tried again at the next check.
        val maps = catalog.maps
        if (!unsigned && maps != null) {
            runCatching { applyMaps(maps) }.onFailure { e -> Log.w(TAG, "Maps: ${e.message}") }
        }
        val regions = mapRegions()
        val manifests = catalog.manifestsFor(regions).map {
            val bytes = fetch(it.url, it.sha256)
            checkSignature(bytes, it.url, keys)
            DataPackManifest.parse(String(bytes, Charsets.UTF_8), BuildConfig.DEBUG)
        }
        val installed = installed(context)
        val device = DataPackDevice(
            freeBytes = VoltPlacesStore.dir(context).usableSpace,
            metered = context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true,
            wifiOnly = isWifiOnly(context),
            appVersionCode = BuildConfig.VERSION_CODE.toLong(),
        )
        return State(
            checkedAtMs = System.currentTimeMillis(),
            mapsVersion = catalog.maps?.version,
            actions = DataPackPlan.plan(manifests, regions, installed, device),
            unused = DataPackPlan.unused(manifests, regions, installed),
            unsigned = unsigned,
        )
    }

    /**
     * Hands the core the countries.json of a newer map release, after checking it against the SHA-256 of the signed
     * catalog: that file fixes the size and BLAKE3 of every map the core downloads. Worker thread.
     */
    private fun applyMaps(maps: DataCatalog.MapsRelease) {
        val current = onMain { MapManager.nativeGetDataVersion() }
        if (maps.version <= current) return
        val countries = String(fetch(maps.countriesUrl, maps.sha256), Charsets.UTF_8)
        val applied = onMain {
            MapManager.nativeApplyVerifiedCountries(countries) && MapManager.nativeGetDataVersion() == maps.version
        }
        val outcome = if (applied) "applied" else "not applied (download running or bad file)"
        Log.i(TAG, "Maps $current -> ${maps.version}: $outcome")
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        val done = CountDownLatch(1)
        main.post {
            result = runCatching(block)
            done.countDown()
        }
        ensure(done.await(MAIN_WAIT_S, TimeUnit.SECONDS)) { "main thread busy" }
        return requireNotNull(result).getOrThrow()
    }

    /** Public data keys shipped in the app (assets/volt/data-keys, one PEM file each): the current one and the next. */
    private fun dataKeys(context: Context): List<ByteArray> =
        context.assets.list(KEYS_DIR).orEmpty().filter { it.endsWith(".pub.pem") }.map { name ->
            Ed25519.publicKeyFromPem(context.assets.open("$KEYS_DIR/$name").bufferedReader().use { it.readText() })
        }

    /**
     * Checks `<url>.sig` against the shipped keys. Returns false only for a test build that has no key yet (the
     * catalog is then marked unsigned); any other failure throws, and nothing from that document is used.
     */
    private fun checkSignature(bytes: ByteArray, url: String, keys: List<ByteArray>): Boolean {
        if (keys.isEmpty()) {
            ensure(BuildConfig.DEBUG) { "no data key in this build" }
            return false
        }
        val signature = fetch("$url.sig", null)
        ensure(keys.any { Ed25519.verify(it, bytes, signature) }) { "$url: bad signature" }
        return true
    }

    private fun install(context: Context, planned: State): State {
        val dir = VoltPlacesStore.dir(context)
        val transaction = VoltPlacesStore.transaction(context)
        for (group in DataPackGroups.of(planned.pending.map { it.entry })) {
            if (cancelled) return planned.copy(lastCancelled = true)
            post(planned.copy(running = true, current = group.first().id))
            val files = transaction.install(group, ::open) { cancelled }
            // An imported copy of the same pack under another name would be searched twice.
            for ((entry, file) in group.zip(files)) {
                dir.listFiles { f -> f.name.endsWith(".sqlite") && f != file }.orEmpty()
                    .filter { sameId(it) == entry.id }
                    .forEach { it.delete() }
            }
        }
        VoltPlacesStore.reload(context)
        return planned.copy(
            actions = planned.actions.map { a ->
                if (a is DataPackAction.Download) DataPackAction.UpToDate(a.entry) else a
            },
        )
    }

    private fun sameId(file: File): String? = PlacesPacks.nativeInspect(file.absolutePath)
        ?.let { fr.hexoria.volt.app.places.PlacesPackInfo.parse(it) }
        ?.id

    private fun open(url: String, from: Long): DataPackInstaller.Download {
        val c = connect(url)
        if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
        val code = c.responseCode
        checkAccess(code)
        if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
            c.disconnect()
            throw IOException("HTTP $code for $url")
        }
        return DataPackInstaller.Download(c.inputStream, if (code == HttpURLConnection.HTTP_PARTIAL) from else 0L)
    }

    private fun checkAccess(code: Int) = ensure(
        code != HttpURLConnection.HTTP_UNAUTHORIZED && code != HttpURLConnection.HTTP_FORBIDDEN,
    ) { ACCESS_DENIED }

    /** Small JSON documents; [sha256] is checked when the catalog gives it. */
    private fun fetch(url: String, sha256: String?): ByteArray {
        val c = connect(url)
        try {
            checkAccess(c.responseCode)
            ensure(c.responseCode == HttpURLConnection.HTTP_OK) { "HTTP ${c.responseCode} for $url" }
            val bytes = c.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    ensure(out.size() <= MAX_MANIFEST_BYTES) { "$url is too large" }
                }
                out.toByteArray()
            }
            ensure(sha256 == null || hex(MessageDigest.getInstance("SHA-256").digest(bytes)) == sha256) {
                "$url does not match the catalog"
            }
            return bytes
        } finally {
            c.disconnect()
        }
    }

    /** Tester login of the private server, or null without one. */
    internal fun serverAuthorization(context: Context): String? =
        VoltUpdates.prefs(context).takeIf { it.login.isNotEmpty() }?.let { p ->
            val pair = "${p.login}:${p.password}".toByteArray()
            "Basic " + android.util.Base64.encodeToString(pair, android.util.Base64.NO_WRAP)
        }

    private fun connect(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = CONNECT_TIMEOUT_MS
        readTimeout = READ_TIMEOUT_MS
        instanceFollowRedirects = false
        // The tester login goes only to the private server of this build, never to a catalog URL typed elsewhere.
        val auth = serverAuth
        val base = BuildConfig.VOLT_MAPS_BASE_URL
        if (auth != null && base.isNotEmpty() && url.startsWith(base)) {
            setRequestProperty("Authorization", auth)
        }
    }

    private inline fun ensure(condition: Boolean, message: () -> String) {
        if (!condition) throw IOException(message())
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}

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
import fr.hexoria.volt.app.maps.VoltOfflineDownload
import fr.hexoria.volt.app.places.VoltPlacesStore
import fr.hexoria.volt.app.testers.VoltTesters
import fr.hexoria.volt.app.update.VoltUpdates
import fr.hexoria.volt.ev.packs.DataCatalog
import fr.hexoria.volt.ev.packs.DataPackAction
import fr.hexoria.volt.ev.packs.DataPackDevice
import fr.hexoria.volt.ev.packs.DataPackEntry
import fr.hexoria.volt.ev.packs.DataPackGroups
import fr.hexoria.volt.ev.packs.DataPackInstaller
import fr.hexoria.volt.ev.packs.DataPackManifest
import fr.hexoria.volt.ev.packs.DataPackPlan
import fr.hexoria.volt.ev.packs.DataPackTransaction
import fr.hexoria.volt.ev.packs.Ed25519
import fr.hexoria.volt.ev.packs.InstalledDataPack
import fr.hexoria.volt.ev.packs.Offline
import fr.hexoria.volt.ev.tables.RemoteFeature
import fr.hexoria.volt.ev.tables.RemoteSettings
import fr.hexoria.volt.ev.tables.TableManifest
import fr.hexoria.volt.ev.tables.TableUpdate
import fr.hexoria.volt.ev.telemetry.TelemetryTypes
import fr.hexoria.volt.ev.telemetry.VoltTelemetry
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The one download manager of the offline data packs (docs/volt/DATA_CONTRACT.md): reads the catalog, the
 * manifests of the countries of the maps on the phone, plans the packs of those map regions (each file once) and
 * installs them. Maps stay with the Organic Maps storage, which already downloads, checks and updates them.
 *
 * The catalog is the one of the server of the build, signed (docs/volt/DATA_KEYS.md); only a debug build can read
 * another address (Réglages > Recherche hors ligne). A build without a server has no catalog and does nothing.
 */
object VoltDataManager {
    private const val TAG = "VoltData"
    const val KEY_CATALOG_URL = "volt_data_catalog_url"
    const val KEY_WIFI_ONLY = "volt_data_wifi_only"

    /** Packs the user deleted: only an action of the user brings them back. */
    private const val KEY_REMOVED = "volt_data_removed"
    private const val PROGRESS_EVERY_MS = 300L
    private const val TEST_HOST = "http://10.0.2.2:"
    const val NO_CATALOG = "no catalog"
    const val ACCESS_DENIED = "access denied"

    /** The server could not be reached (no network, no DNS): the screen says so, not the exception's text. */
    const val NO_NETWORK = "no network"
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
        /** Bytes of the files of this run, as downloaded. */
        val doneBytes: Long = 0,
        val totalBytes: Long = 0,
        /** Map regions of [actions], and the wider set whose [manifests] were read. */
        val regions: Set<String> = emptySet(),
        val known: Set<String> = emptySet(),
        val manifests: List<DataPackManifest> = emptyList(),
        val installed: List<InstalledDataPack> = emptyList(),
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

    /** Why a run was asked for; the later ones include what the earlier ones do. */
    private enum class Ask {
        CHECK,

        /** By the app itself: neither a pack the user deleted, nor mobile data unless the user allowed it for data. */
        KEEP_UP_TO_DATE,

        /** The regions of the user's download: a pack deleted before comes back with its region, not the others. */
        REGIONS,
        DOWNLOAD,
    }

    /** Replaced in tests, which mock the native library on their own thread. */
    internal var worker: Executor = Executors.newSingleThreadExecutor()
    internal var openConnection: (String) -> HttpURLConnection = { URL(it).openConnection() as HttpURLConnection }
    internal var readKeys: (Context) -> List<ByteArray> = ::dataKeys
    internal var freeBytes: (Context) -> Long = ::usableBytes
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<Listener>()

    @Volatile
    private var cancelled = false

    /** HTTP Basic header for the private data server, read at the start of each run. */
    @Volatile
    private var serverAuth: String? = null

    @Volatile
    private var catalogUrl: String? = null
    private var checkedAtStart = false

    /** A build with a private map server. */
    internal var privateServer = BuildConfig.VOLT_MAPS_BASE_URL.isNotEmpty()

    /** Asked while a run was going on: done right after it, with the regions known by then. */
    private var next: Ask? = null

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
        val typed = PreferenceManager.getDefaultSharedPreferences(context).getString(KEY_CATALOG_URL, "").orEmpty()
        return catalogUrl(typed, BuildConfig.VOLT_MAPS_BASE_URL, BuildConfig.DEBUG)
    }

    /** Only a development build reads another catalog than the one of its server. */
    internal fun catalogUrl(typed: String, server: String, development: Boolean): String? {
        val own = if (server.isEmpty()) "" else "${server}catalog.json"
        val url = (if (development) typed.ifBlank { own } else own).trim()
        return url.takeIf { it.startsWith("https://") || (development && it.startsWith(TEST_HOST)) }
    }

    fun setCatalogUrl(context: Context, url: String) =
        PreferenceManager.getDefaultSharedPreferences(context).edit { putString(KEY_CATALOG_URL, url.trim()) }

    fun isWifiOnly(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_WIFI_ONLY, true)

    fun setWifiOnly(context: Context, wifiOnly: Boolean) = prefs(context).edit { putBoolean(KEY_WIFI_ONLY, wifiOnly) }

    /** Map regions downloaded on this phone (World files excluded), from the map folders of the core. */
    fun mapRegions(): Set<String> {
        val root = File(Framework.nativeGetWritableDir())
        return root.listFiles { f -> f.isDirectory && MAP_VERSION_DIR.matches(f.name) }.orEmpty()
            .flatMap { dir -> dir.listFiles { f -> f.name.endsWith(".mwm") }.orEmpty().toList() }
            .map { it.name.removeSuffix(".mwm") }
            .filterNot { it.startsWith("World") }
            .toSet()
    }

    /** Packs on the phone with their manifest id and date ([DataPackPlan] compares it with the manifest). */
    fun installed(context: Context): List<InstalledDataPack> = VoltPlacesStore.installed(context).map {
        InstalledDataPack(it.id, it.generated)
    }

    /** Main thread. Reads the catalog and plans, downloading nothing. [around]: regions whose packs may be wanted. */
    fun check(context: Context, around: Set<String> = emptySet()) {
        this.around = around
        start(context, Ask.CHECK)
    }

    /** Regions offered on the screen, whose manifests are read without planning their packs. Main thread. */
    private var around: Set<String> = emptySet()

    /**
     * Main thread, once per process, on builds with a private map server: the signed catalog is the only way new maps
     * reach the core (the native data_version.json check, which nothing signs, is off on those builds).
     */
    fun checkAtStart(context: Context) {
        if (checkedAtStart || !privateServer) return
        checkedAtStart = true
        keepUpToDate(context)
    }

    /**
     * Main thread. Brings the packs of the maps on the phone, on Wi-Fi (or as the user set it): after an invitation,
     * an update of the app or a new release of the packs, the search follows the maps without another action.
     */
    fun keepUpToDate(context: Context) = start(context, Ask.KEEP_UP_TO_DATE)

    /** Main thread. The packs of the download of the user ([VoltOfflineDownload]), its paused regions aside. */
    fun downloadRegions(context: Context) = start(context, Ask.REGIONS)

    /** Main thread. Reads the catalog again and installs every planned pack. */
    fun downloadAll(context: Context) {
        prefs(context).edit { remove(KEY_REMOVED) }
        start(context, Ask.DOWNLOAD)
    }

    /** The user deleted this pack. */
    fun removed(context: Context, id: String) = prefs(context).edit { putStringSet(KEY_REMOVED, removed(context) + id) }

    private fun removed(context: Context): Set<String> = prefs(context).getStringSet(KEY_REMOVED, null).orEmpty()

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    fun cancel() {
        next = null
        cancelled = true
    }

    /** A pack left out of the last plan for want of room now fits. */
    fun hasRoomAgain(context: Context): Boolean {
        val left = state.actions.filterIsInstance<DataPackAction.NotEnoughSpace>()
        if (state.running || left.isEmpty()) return false
        val free = freeBytes(context)
        return left.any { DataPackPlan.fits(it.entry, free) }
    }

    /** Bytes to download for the search of [regions], null while the server has not told what it has for them. */
    fun missingBytes(regions: Set<String>): Long? = state.takeIf { it.known.containsAll(regions) }
        ?.let { DataPackPlan.missing(it.manifests, regions, it.installed) }?.sumOf { it.size }

    /** Which of [regions] the server has no detailed search for, null while it has not told. */
    fun withoutSearch(regions: Set<String>): Set<String>? = state.takeIf { it.known.containsAll(regions) }
        ?.let { s -> regions.filterNot { DataPackPlan.hasSearch(s.manifests, setOf(it)) }.toSet() }

    private fun start(context: Context, ask: Ask) {
        if (state.running) {
            next = maxOf(ask, next ?: ask)
            return
        }
        val app = context.applicationContext
        val url = catalogUrl(app)
        if (url == null) {
            post(State(lastError = NO_CATALOG))
            return
        }
        cancelled = false
        serverAuth = serverAuthorization(app)
        catalogUrl = url
        state = state.copy(running = true, lastError = null, lastCancelled = false, doneBytes = 0, totalBytes = 0)
        post(state)
        val job = VoltOfflineDownload.job(app)
        // A download accepted on mobile data brings its packs with it.
        val metered = !job?.active.isNullOrEmpty() && MapManager.nativeIsDownloadOn3gEnabled()
        val request = Request(
            url,
            ask,
            coming = job?.maps?.keys.orEmpty(),
            held = job?.paused.orEmpty(),
            around,
            wifiOnly = isWifiOnly(app) && !metered,
        )
        worker.execute { run(app, request) }
    }

    /** What a run needs from the main thread. */
    private class Request(
        val url: String,
        val ask: Ask,
        /** Maps being downloaded: their packs come with them, without waiting for the end. */
        val coming: Set<String>,
        /** Regions the user paused: nothing comes for them before the user resumes them, whatever else is asked. */
        val held: Set<String>,
        val around: Set<String>,
        val wifiOnly: Boolean,
    ) {
        val download get() = ask != Ask.CHECK

        /** A pack the user deleted, asked for again. */
        fun bringsBack(e: DataPackEntry) =
            ask == Ask.DOWNLOAD || (ask == Ask.REGIONS && e.mwm.any { it in coming && it !in held })
    }

    private fun finish(context: Context, result: State) = main.post {
        state = result.copy(running = false, current = null)
        listeners.forEach { it.onChange(state) }
        if (state.lastError == ACCESS_DENIED) VoltTesters.verify(context)
        next?.let {
            next = null
            start(context, it)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun run(context: Context, request: Request) {
        var result: State
        try {
            result = plan(context, request)
            post(result.copy(running = true))
            if (request.download) result = install(context, result, request.wifiOnly)
        } catch (e: Throwable) {
            // Network, bad manifest, full disk: the run must end and the screen must know; installed packs stay.
            Log.w(TAG, "Data packs: ${e.message}", e)
            if (!cancelled) {
                VoltTelemetry.emit(
                    TelemetryTypes.DOWNLOAD_ERROR,
                    mapOf("kind" to if (request.download) "pack" else "catalog", "reason" to e.javaClass.simpleName),
                )
            }
            result = state.copy(lastError = said(e), lastCancelled = cancelled)
        }
        finish(context, result)
    }

    private fun plan(context: Context, request: Request): State {
        val url = request.url
        val keys = readKeys(context)
        val catalogBytes = fetch(url, null)
        val unsigned = !checkSignature(catalogBytes, url, keys)
        val catalog = DataCatalog.parse(String(catalogBytes, Charsets.UTF_8), BuildConfig.DEBUG)
        // A map release that cannot be applied must not stop the packs: logged, tried again at the next check. The
        // builds for Google Play keep the list of maps they ship with, checked with the bundle (play_bundle.py), until
        // the published settings turn this on (docs/volt/REMOTE_UPDATES.md).
        val maps = catalog.maps
        if (!unsigned && maps != null && followsMaps()) {
            runCatching { applyMaps(maps) }.onFailure { e -> Log.w(TAG, "Maps: ${e.message}") }
        }
        val asked = mapRegions() + request.coming + request.around
        val read = catalog.manifestsFor(asked).associateWith { runCatching { manifest(it, keys) } }
        // One country that cannot be read leaves the others; nothing is said of its regions but that it failed.
        val failed = read.filterValues { it.isFailure }.keys
        val error = failed.firstNotNullOfOrNull { read.getValue(it).exceptionOrNull() }
        if (error != null && (failed.size == read.size || error.message == ACCESS_DENIED)) throw error
        val known = asked.filterNot { r -> failed.any { it.covers(r) } }.toSet()
        val wanted = known intersect (mapRegions() + request.coming)
        val regions = wanted - request.held
        val manifests = read.values.mapNotNull { it.getOrNull() }
        val installed = installed(context)
        val device = DataPackDevice(
            freeBytes = freeBytes(context),
            metered = metered(context),
            wifiOnly = request.wifiOnly,
            appVersionCode = BuildConfig.VERSION_CODE.toLong(),
        )
        return State(
            checkedAtMs = System.currentTimeMillis(),
            mapsVersion = catalog.maps?.version,
            actions = DataPackPlan.plan(manifests, regions, installed, device)
                .filterNot { it.entry.id in removed(context) && !request.bringsBack(it.entry) },
            regions = regions,
            known = known,
            manifests = manifests,
            installed = installed,
            unused = DataPackPlan.unused(manifests, wanted, installed),
            unsigned = unsigned,
            lastError = error?.let(::said),
        )
    }

    private fun followsMaps() = BuildConfig.DEBUG || RemoteSettings.isOn(RemoteFeature.MAPS_FROM_CATALOG)

    private fun manifest(ref: DataCatalog.CountryManifestRef, keys: List<ByteArray>): DataPackManifest {
        val bytes = fetch(ref.url, ref.sha256)
        checkSignature(bytes, ref.url, keys)
        return DataPackManifest.parse(String(bytes, Charsets.UTF_8), BuildConfig.DEBUG)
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

    /** Each group on its own: one that fails leaves the others, and is asked for again at the next run. */
    private fun install(context: Context, planned: State, wifiOnly: Boolean): State {
        val transaction = VoltPlacesStore.transaction(context)
        val groups = DataPackGroups.of(planned.pending.map { it.entry })
        val total = groups.flatten().sumOf { it.size }
        val installed = mutableSetOf<String>()
        var error: IOException? = null
        val opener = WifiOpener(context, wifiOnly)
        for (group in groups) {
            if (cancelled || opener.offWifi || error?.message == ACCESS_DENIED) break
            val before = groups.flatten().filter { it.id in installed }.sumOf { it.size }
            var last = 0L
            fun tell() {
                val now = System.currentTimeMillis()
                if (now - last < PROGRESS_EVERY_MS) return
                last = now
                val done = before + group.sumOf { it.size } - transaction.remainingDownload(group)
                post(planned.copy(running = true, current = group.first().id, doneBytes = done, totalBytes = total))
            }
            tell()
            try {
                installGroup(context, transaction, group, opener, ::tell)
                installed += group.map { it.id }
            } catch (e: IOException) {
                if (!cancelled) Log.w(TAG, "Pack ${group.first().id}: ${e.message}")
                error = e
            }
        }
        if (installed.isNotEmpty()) {
            VoltPlacesStore.reload(context)
            // Back on the phone: its updates come again too.
            prefs(context).edit { putStringSet(KEY_REMOVED, removed(context) - installed) }
        }
        return planned.copy(
            actions = planned.actions.map { after(it, installed, opener.offWifi) },
            installed = installed(context),
            doneBytes = groups.flatten().filter { it.id in installed }.sumOf { it.size },
            totalBytes = total,
            lastCancelled = cancelled,
            lastError = error?.takeIf { !cancelled && !opener.offWifi }?.let(::said) ?: planned.lastError,
        )
    }

    /** The Wi-Fi can go between two files: the plan does not hold for the rest. */
    private class WifiOpener(private val context: Context, private val wifiOnly: Boolean) : DataPackInstaller.Opener {
        var offWifi = false
            private set

        override fun open(url: String, from: Long): DataPackInstaller.Download {
            offWifi = wifiOnly && metered(context)
            ensure(!offWifi) { "Wi-Fi only" }
            return VoltDataManager.open(url, from)
        }
    }

    internal fun said(e: Throwable): String = if (Offline.means(e)) NO_NETWORK else e.message ?: e.javaClass.simpleName

    private fun after(action: DataPackAction, installed: Set<String>, offWifi: Boolean) = when {
        action.entry.id in installed -> DataPackAction.UpToDate(action.entry)
        offWifi && action is DataPackAction.Download -> DataPackAction.WaitingForWifi(action.entry)
        else -> action
    }

    internal fun metered(context: Context): Boolean =
        context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true

    private fun installGroup(
        context: Context,
        transaction: DataPackTransaction,
        group: List<DataPackEntry>,
        opener: DataPackInstaller.Opener,
        received: () -> Unit,
    ) {
        val dir = VoltPlacesStore.dir(context)
        val files = transaction.install(group, opener) {
            received()
            cancelled
        }
        // An imported copy of the same pack under another name would be searched twice.
        for ((entry, file) in group.zip(files)) {
            dir.listFiles { f -> f.name.endsWith(".sqlite") && f != file }.orEmpty()
                .filter { sameId(it) == entry.id }
                .forEach { it.delete() }
        }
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
        val bytes = read(url, MAX_MANIFEST_BYTES) ?: throw IOException("HTTP 404 for $url")
        ensure(sha256 == null || hex(MessageDigest.getInstance("SHA-256").digest(bytes)) == sha256) {
            "$url does not match the catalog"
        }
        return bytes
    }

    /** At most [max] bytes in memory; null when the server has no such file. */
    private fun read(url: String, max: Long): ByteArray? {
        val c = connect(url)
        try {
            val code = c.responseCode
            checkAccess(code)
            if (code == HttpURLConnection.HTTP_NOT_FOUND) return null
            ensure(code == HttpURLConnection.HTTP_OK) { "HTTP $code for $url" }
            return c.inputStream.use { TableUpdate.read(it, max) }
        } finally {
            c.disconnect()
        }
    }

    /** The national tables ([fr.hexoria.volt.app.tables.VoltTables]): the same server, login, keys and refusals. */
    internal fun tables(context: Context): Pair<String, TableUpdate.Fetch>? {
        val catalog = catalogUrl(context) ?: return null
        serverAuth = serverAuthorization(context)
        catalogUrl = catalog
        return catalog.substringBeforeLast('/') + "/" + TableManifest.PATH to TableUpdate.Fetch(::read)
    }

    /** Tester login of the private server, or null without one. */
    internal fun serverAuthorization(context: Context): String? =
        VoltUpdates.prefs(context).takeIf { it.login.isNotEmpty() }?.let { p ->
            val pair = "${p.login}:${p.password}".toByteArray()
            "Basic " + android.util.Base64.encodeToString(pair, android.util.Base64.NO_WRAP)
        }

    /** With a catalog on the emulator's host, the private server's addresses in the signed files lead there too. */
    internal fun located(url: String, catalog: String, server: String): String {
        val local = catalog.startsWith(TEST_HOST) && server.isNotEmpty() && url.startsWith(server)
        return if (local) catalog.substringBeforeLast('/') + "/" + url.removePrefix(server) else url
    }

    private fun connect(address: String): HttpURLConnection {
        val url = located(address, catalogUrl.orEmpty(), BuildConfig.VOLT_MAPS_BASE_URL)
        return openConnection(url).apply { prepare(url) }
    }

    private fun HttpURLConnection.prepare(url: String) {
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

    /** Tests share one process. */
    internal fun resetForTests() {
        main.removeCallbacksAndMessages(null)
        listeners.clear()
        next = null
        cancelled = false
        checkedAtStart = false
        around = emptySet()
        state = State()
        freeBytes = ::usableBytes
    }

    private fun usableBytes(context: Context) = VoltPlacesStore.dir(context).usableSpace

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}

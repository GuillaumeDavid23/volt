package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.packs.BundledPack
import fr.hexoria.volt.ev.packs.DataCatalog
import fr.hexoria.volt.ev.packs.DataPackAction
import fr.hexoria.volt.ev.packs.DataPackDevice
import fr.hexoria.volt.ev.packs.DataPackEntry
import fr.hexoria.volt.ev.packs.DataPackGroups
import fr.hexoria.volt.ev.packs.DataPackInstaller
import fr.hexoria.volt.ev.packs.DataPackManifest
import fr.hexoria.volt.ev.packs.DataPackPlan
import fr.hexoria.volt.ev.packs.DataPackTransaction
import fr.hexoria.volt.ev.packs.InstalledDataPack
import fr.hexoria.volt.ev.packs.PackImport
import fr.hexoria.volt.ev.packs.PackLayers
import fr.hexoria.volt.ev.packs.SearchPart
import fr.hexoria.volt.ev.places.PackRegions
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.ZipException

/** What the packs ask of the phone. Off the main thread, one call at a time, unless said. */
interface PhonePackHost {
    /** One work after the other, off the main thread. From any thread. */
    fun background(work: () -> Unit)

    fun main(work: () -> Unit)

    /**
     * Adds to the file [path] what [url] answers from byte [from], or writes it again when the server starts from 0,
     * [limit] bytes in all at most. The status of the answer, or one of [PhonePacks.UNREACHABLE],
     * [PhonePacks.OFF_WIFI] and [PhonePacks.STOPPED].
     */
    fun download(url: String, path: String, from: Long, limit: Long, wifiOnly: Boolean, received: () -> Unit): Int

    /** Ends the [download] going on. From any thread. */
    fun stop()

    /** One of the data keys of the app signed the file. */
    fun isSigned(path: String, signaturePath: String): Boolean

    /** What the core reads in a pack, as PlacesPacks.nativeInspect of Android; null when it cannot. */
    fun describe(path: String): String?

    /** A value of the meta table of a pack. */
    fun meta(path: String, key: String): String?

    fun freeBytes(): Long

    fun isMetered(): Boolean

    /** The core reads the folder again: all the packs, or only the national index. */
    fun reload(all: Boolean)

    /** Kept by the app from one start to the next. Main thread. */
    fun read(name: String): String?

    fun keep(name: String, value: String)
}

/** A pack on the phone. */
class PhonePack internal constructor(
    internal val kind: String,
    internal val region: String,
    val count: Int,
    internal val generated: String,
    val attribution: String,
    internal val file: File,
) {
    val id: String = InstalledDataPack.idOf(kind, region)
    val name: String get() = PackRegions.name(region)
    val isAddresses: Boolean get() = kind == "addresses"
    val isOsmLayer: Boolean get() = kind == PhonePacks.LAYER
    internal val isNationalIndex get() = kind == "places-index"

    /** YYYY-MM-DD. */
    val date: String get() = generated.take(DATE_LENGTH)

    internal companion object {
        private const val DATE_LENGTH = 10
        private const val FIELDS = 6
        private const val SEPARATOR = '\u001f'

        fun of(description: String?, file: File): PhonePack? {
            val f = description?.split(SEPARATOR)?.takeIf { it.size == FIELDS } ?: return null
            return PhonePack(f[5], f[0], f[1].toIntOrNull() ?: 0, f[2], f[3], file)
        }
    }
}

enum class PhonePackProblem { DENIED, NO_NETWORK, FAILED }

/** [SearchPart], whose companion would show Swift the entries of the catalog, and `requires` is a word of C++. */
enum class PhoneSearchPart {
    CHECKING,
    DOWNLOADING,
    READY,
    PARTIAL,
    NONE,
    AVAILABLE,
    WAITING_WIFI,
    NO_SPACE,
    DENIED,
    NEEDS_UPDATE,
    UNREACHABLE,
}

/** What became of a pack file the user chose, with the refusals of VoltPlacesStore.import. */
enum class PhoneImportResult {
    IMPORTED,
    SAME,
    SAME_DATE,
    OLDER,
    DAMAGED,
    NO_CORE,
    OTHER_BUILD,
    APP_UPDATE,
    NOT_A_PACK,

    /** The file cannot be opened, or the phone has no room for it. */
    FAILED,
}

/** [pack]: the one of the file once imported, or the one already on the phone when it stays; null for the others. */
class PhoneImport internal constructor(val result: PhoneImportResult, val pack: PhonePack? = null)

/** Where the packs stand: one snapshot, whole. */
class PhonePackState internal constructor(
    val isRunning: Boolean = false,
    val problem: PhonePackProblem? = null,
    val isStopped: Boolean = false,
    /** Of the packs of this run, as downloaded. */
    val doneBytes: Long = 0,
    val totalBytes: Long = 0,
    val packs: List<PhonePack> = emptyList(),
    internal val actions: List<DataPackAction> = emptyList(),
    /** Regions of [actions], and the wider set whose [manifests] were read. */
    internal val regions: Set<String> = emptySet(),
    internal val known: Set<String> = emptySet(),
    internal val manifests: List<DataPackManifest> = emptyList(),
) {
    internal val installed get() = packs.map { InstalledDataPack(it.id, it.generated) }

    internal fun with(
        isRunning: Boolean = this.isRunning,
        problem: PhonePackProblem? = this.problem,
        isStopped: Boolean = this.isStopped,
        doneBytes: Long = this.doneBytes,
        totalBytes: Long = this.totalBytes,
        packs: List<PhonePack> = this.packs,
        actions: List<DataPackAction> = this.actions,
    ) = PhonePackState(
        isRunning, problem, isStopped, doneBytes, totalBytes, packs, actions, regions, known, manifests,
    )

    /** The detailed search of one region with its map: VoltOfflineDownload.search of Android. */
    fun search(region: String) = PhoneSearchPart.valueOf(part(region).name)

    private fun part(region: String): SearchPart {
        val planned = region in regions
        val part = if (planned) {
            SearchPart.ofRegion(actions, region, packs.map { it.id }.toSet(), isRunning)
        } else {
            SearchPart.CHECKING
        }
        return when {
            planned && (part.settled || part == SearchPart.DOWNLOADING) -> part
            problem == PhonePackProblem.DENIED -> SearchPart.DENIED
            part == SearchPart.WAITING_WIFI || part == SearchPart.NO_SPACE || isRunning -> part
            problem != null || isStopped -> SearchPart.UNREACHABLE
            else -> part
        }
    }

    /** Of several regions at once. */
    fun together(regions: List<String>) = PhoneSearchPart.valueOf(SearchPart.together(regions.map(::part)).name)

    /** Bytes to download for the search of [regions]; -1 while the server has not told what it has for them. */
    fun missingBytes(regions: List<String>): Long =
        if (tells(regions)) DataPackPlan.missing(manifests, regions.toSet(), installed).sumOf { it.size } else -1

    /** Which of [regions] the server has no detailed search for, null while it has not told. */
    fun withoutSearch(regions: List<String>): List<String>? =
        if (tells(regions)) regions.filterNot { DataPackPlan.hasSearch(manifests, setOf(it)) } else null

    private fun tells(regions: List<String>) = known.containsAll(regions)
}

/**
 * The packs of the detailed search (addresses, places), which come with the maps: VoltDataManager and VoltPlacesStore
 * of Android, with the same signed catalog, plan and installation. Main thread, but for the works given to the host.
 *
 * @param maps ids of the maps on the phone.
 */
class PhonePacks(
    folder: String,
    private val server: String,
    private val versionCode: Int,
    private val host: PhonePackHost,
    private val maps: () -> List<String>,
) {
    private class Failed(val problem: PhonePackProblem, message: String) : IOException(message)

    private class Stopped : IOException("Stopped")

    private class OffWifi : IOException("Wi-Fi only")

    private class Ask(
        /** Maps on the phone or on their way. */
        val regions: Set<String>,
        /** Regions whose manifests are read, without wanting their packs. */
        val around: Set<String>,
        val removed: Set<String>,
        val downloads: Boolean,
        val wifiOnly: Boolean,
        /** A pack the user deleted comes back with the maps asked for again. */
        val again: Set<String>,
    )

    private val dir = File(folder)
    private val transaction = DataPackTransaction(
        dir,
        DataPackInstaller(dir, { host.describe(it.path) != null }),
        { host.freeBytes() },
        { files -> files.all { host.describe(it.path) != null } && files.none { layerProblem(it) != null } },
    )

    /** Asked for by the user, with their maps still on the way. */
    private val coming = mutableSetOf<String>()
    private val again = mutableSetOf<String>()
    private val around = mutableSetOf<String>()
    private var isMobileAccepted = false
    private var isAskedAgain = false
    private var isDownloadNext = false

    @kotlin.concurrent.Volatile
    private var isCancelled = false

    /** Called at each change of [state]. */
    var onChange: (() -> Unit)? = null

    var state = PhonePackState()
        private set(value) {
            field = value
            onChange?.invoke()
        }

    /** The places and addresses in the results; the communes always are. */
    var isOn: Boolean
        get() = host.read(ON) != OFF
        set(value) {
            host.keep(ON, if (value) "" else OFF)
            host.background { reload(value) }
        }

    var isWifiOnly: Boolean
        get() = host.read(WIFI_ONLY) != OFF
        set(value) = host.keep(WIFI_ONLY, if (value) "" else OFF)

    private var removed: Set<String>
        get() = host.read(REMOVED).orEmpty().split('\n').filter { it.isNotEmpty() }.toSet()
        set(value) = host.keep(REMOVED, value.joinToString("\n"))

    // ---- the folder ----

    /**
     * Once, before anything else reads the packs. [index]: the national index the app came with, compressed, and the
     * date it was made.
     */
    fun load(index: String?, indexDate: String) {
        val all = isOn
        host.background {
            dir.mkdirs()
            // An update cut short goes back to the previous packs.
            transaction.recover()
            if (index != null) installIndex(File(index), indexDate)
            reload(all)
            show()
        }
    }

    private fun installIndex(bundled: File, date: String) {
        val target = File(dir, INDEX)
        val current = pack(target)?.generated
        if (!BundledPack.shouldInstall(current, date)) return
        val tmp = File(dir, "index.tmp")
        try {
            GZIPInputStream(bundled.inputStream()).use { from -> tmp.outputStream().use { from.copyTo(it) } }
            if (host.describe(tmp.path) != null) tmp.renameTo(target)
        } catch (_: IOException) {
            // The one of the server comes with the maps.
        } finally {
            tmp.delete()
        }
    }

    private fun reload(all: Boolean) {
        // Never the places of OpenStreetMap (ODbL) without the pack they complete.
        for (layer in files().filter { layerProblem(it) != null }) {
            val aside = File(layer.path + INACTIVE)
            aside.delete()
            layer.renameTo(aside)
        }
        host.reload(all)
    }

    private fun files() = dir.listFiles { it.name.endsWith(".sqlite") }.orEmpty().toList()

    private fun pack(file: File) = if (file.exists()) PhonePack.of(host.describe(file.path), file) else null

    private fun packs() = files().mapNotNull(::pack).filterNot { it.isNationalIndex }
        .sortedWith(compareBy({ it.isAddresses }, { it.region }))

    private fun installed() = files().mapNotNull(::pack).map { InstalledDataPack(it.id, it.generated) }

    private fun layerProblem(file: File): PackLayers.Problem? {
        if (!file.name.startsWith("$LAYER-")) return null
        val core = File(dir, CORE + "-" + file.name.removePrefix("$LAYER-"))
        return PackLayers.problem(core.exists(), build(core), build(file))
    }

    private fun build(file: File): String? = if (file.exists()) {
        PackLayers.identity(
            host.meta(file.path, "build"), host.meta(file.path, "version"), host.meta(file.path, "source_date"),
        )
    } else {
        null
    }

    private fun show() {
        val packs = packs()
        host.main { state = state.with(packs = packs) }
    }

    /** The user deletes a pack: only their next download of its region, or of everything, brings it back. */
    fun delete(pack: PhonePack) {
        removed = removed + pack.id
        again.clear()
        val all = isOn
        host.background {
            pack.file.delete()
            if (pack.kind == CORE) {
                val layer = File(dir, LAYER + "-" + pack.file.name.removePrefix("$CORE-"))
                layer.delete()
                File(layer.path + INACTIVE).delete()
            }
            reload(all)
            show()
        }
    }

    /** A pack file chosen by the user, compressed or not. [done] on the main thread. */
    fun add(path: String, done: (PhoneImport) -> Unit) {
        val all = isOn
        host.background {
            val copy = File(dir, "import.tmp")
            val import = try {
                unpack(File(path), copy)
                take(copy)
            } catch (_: ZipException) {
                PhoneImport(PhoneImportResult.DAMAGED)
            } catch (_: EOFException) {
                PhoneImport(PhoneImportResult.DAMAGED)
            } catch (_: IOException) {
                PhoneImport(PhoneImportResult.FAILED)
            } finally {
                copy.delete()
            }
            if (import.result == PhoneImportResult.IMPORTED) {
                reload(all)
                show()
            }
            host.main { done(import) }
        }
    }

    private fun unpack(from: File, to: File) {
        val isGzip = from.inputStream().use { it.read() == GZIP_FIRST && it.read() == GZIP_SECOND }
        from.inputStream().use { file ->
            val source = if (isGzip) GZIPInputStream(file) else file
            source.use { s -> to.outputStream().use { s.copyTo(it) } }
        }
    }

    /** Puts [copy] in the place of the pack of the same id, unless it must not. */
    private fun take(copy: File): PhoneImport {
        val pack = pack(copy)
        if (pack == null || !REGION.matches(pack.region)) {
            val isNewer = PackImport.needsAppUpdate(
                host.meta(copy.path, "kind") ?: CORE, host.meta(copy.path, "schema")?.toLongOrNull(),
            )
            return PhoneImport(if (isNewer) PhoneImportResult.APP_UPDATE else PhoneImportResult.NOT_A_PACK)
        }
        // The name of a downloaded copy: never two files for one pack.
        val target = File(dir, pack.id.replace('/', '-') + ".sqlite")
        val installed = pack(target)
        val outcome = PackImport.outcome(
            pack.generated, DataPackInstaller.sha256(copy),
            installed?.generated, installed?.let { DataPackInstaller.sha256(target) },
        )
        val problem = if (pack.isOsmLayer) {
            val core = File(dir, "$CORE-${pack.region}.sqlite")
            PackLayers.problem(core.exists(), build(core), build(copy))
        } else {
            null
        }
        return when {
            outcome == PackImport.Outcome.SAME -> PhoneImport(PhoneImportResult.SAME, installed)
            outcome == PackImport.Outcome.OLDER -> PhoneImport(PhoneImportResult.OLDER, installed)
            outcome == PackImport.Outcome.SAME_DATE -> PhoneImport(PhoneImportResult.SAME_DATE, installed)
            problem == PackLayers.Problem.NO_CORE -> PhoneImport(PhoneImportResult.NO_CORE)
            problem == PackLayers.Problem.OTHER_BUILD -> PhoneImport(PhoneImportResult.OTHER_BUILD)
            !copy.renameTo(target) -> PhoneImport(PhoneImportResult.FAILED)
            else -> {
                File(target.path + INACTIVE).delete()
                PhoneImport(PhoneImportResult.IMPORTED, pack(target))
            }
        }
    }

    // ---- the server ----

    /** What the server has for [regions], downloading nothing. */
    fun check(regions: List<String>) {
        around += regions
        if (state.known.containsAll(regions)) return
        start(downloads = false)
    }

    /** The packs of the maps on the phone, on Wi-Fi unless the user chose otherwise. */
    fun keepUpToDate() = start(downloads = true)

    /** The user downloads these maps. [onMobile]: they accepted it, with the size of the packs. */
    fun bring(regions: List<String>, onMobile: Boolean) {
        coming += regions
        again += regions
        isMobileAccepted = isMobileAccepted || onMobile
        start(downloads = true)
    }

    /** The user asks for what is missing, on the network there is. */
    fun downloadNow() {
        removed = emptySet()
        isMobileAccepted = true
        start(downloads = true)
    }

    fun cancel() {
        if (!state.isRunning) return
        isAskedAgain = false
        isMobileAccepted = false
        isCancelled = true
        host.stop()
    }

    /** Something the network, or room made on the phone, may bring now. */
    val isWaiting: Boolean
        get() = !state.isRunning && !state.isStopped && (
            state.problem != null ||
                state.actions.any { it is DataPackAction.WaitingForWifi || it is DataPackAction.NotEnoughSpace }
            )

    private fun start(downloads: Boolean) {
        if (state.isRunning) {
            isAskedAgain = true
            isDownloadNext = isDownloadNext || downloads
            return
        }
        val here = maps().toSet()
        coming -= here
        if ((here + coming + around).isEmpty()) return
        val ask = Ask(
            here + coming, around.toSet(), removed, downloads,
            wifiOnly = isWifiOnly && !isMobileAccepted, again.toSet(),
        )
        val all = isOn
        isCancelled = false
        state = PhonePackState(
            true, null, false, 0, 0, state.packs, state.actions, state.regions, state.known, state.manifests,
        )
        val before = state
        host.background { run(ask, before, all) }
    }

    private fun run(ask: Ask, before: PhonePackState, all: Boolean) {
        var result = before
        val installed = mutableSetOf<String>()
        try {
            result = plan(ask, before)
            if (ask.downloads) result = install(result, ask, installed)
        } catch (e: IOException) {
            result = result.with(problem = problem(e), isStopped = isCancelled)
        } catch (e: IllegalArgumentException) {
            result = result.with(problem = PhonePackProblem.FAILED) // a catalog or a manifest this app cannot read
        }
        if (installed.isNotEmpty()) reload(all)
        val packs = packs()
        host.main { finish(result.with(isRunning = false, packs = packs), installed) }
    }

    private fun finish(result: PhonePackState, installed: Set<String>) {
        if (installed.isNotEmpty()) removed = removed - installed
        if (result.problem == null && !result.isStopped && result.actions.all { it is DataPackAction.UpToDate }) {
            again.clear()
            isMobileAccepted = false
        }
        state = result
        if (!isAskedAgain) return
        val downloads = isDownloadNext
        isAskedAgain = false
        isDownloadNext = false
        start(downloads)
    }

    private fun problem(e: IOException): PhonePackProblem? = when {
        e is Stopped || e is OffWifi || isCancelled -> null
        e is Failed -> e.problem
        else -> PhonePackProblem.FAILED
    }

    private fun plan(ask: Ask, before: PhonePackState): PhonePackState {
        val catalog = DataCatalog.parse(document(server + CATALOG, null))
        val asked = ask.regions + ask.around
        val read = catalog.manifestsFor(asked).associateWith { ref ->
            runCatching { DataPackManifest.parse(document(ref.url, ref.sha256)) }
        }
        // One country that cannot be read leaves the others; nothing is said of its regions but that it failed.
        val failed = read.filterValues { it.isFailure }.keys
        val error = failed.firstNotNullOfOrNull { read.getValue(it).exceptionOrNull() }
        if (error != null && (failed.size == read.size || (error as? Failed)?.problem == PhonePackProblem.DENIED)) {
            throw error
        }
        val known = asked.filterNot { r -> failed.any { it.covers(r) } }.toSet()
        val regions = known intersect ask.regions
        val manifests = read.values.mapNotNull { it.getOrNull() }
        val device = DataPackDevice(host.freeBytes(), host.isMetered(), ask.wifiOnly, versionCode.toLong())
        val actions = DataPackPlan.plan(manifests, regions, installed(), device)
            .filterNot { a -> a.entry.id in ask.removed && a.entry.mwm.none { it in ask.again } }
        return PhonePackState(
            true, error?.let { PhonePackProblem.FAILED }, false, 0, 0, before.packs, actions, regions, known, manifests,
        ).also { planned -> host.main { state = planned } }
    }

    /** A small signed document. The signature is the one of the data key of the app: nothing else is read. */
    private fun document(url: String, sha256: String?): String {
        val file = File(dir, "document.tmp")
        val signature = File(dir, "signature.tmp")
        try {
            get(url, file, MAX_DOCUMENT)
            if (sha256 != null && DataPackInstaller.sha256(file) != sha256) throw IOException("$url: not the catalog's")
            get("$url.sig", signature, MAX_DOCUMENT)
            if (!host.isSigned(file.path, signature.path)) throw IOException("$url: bad signature")
            return file.readText()
        } finally {
            file.delete()
            signature.delete()
        }
    }

    private fun get(url: String, to: File, limit: Long) {
        to.delete()
        check(host.download(url, to.path, 0, limit, wifiOnly = false) {}, url)
    }

    private fun check(status: Int, url: String) {
        when (status) {
            OK, PARTIAL -> Unit
            UNAUTHORIZED, FORBIDDEN -> throw Failed(PhonePackProblem.DENIED, url)
            UNREACHABLE -> throw Failed(PhonePackProblem.NO_NETWORK, url)
            OFF_WIFI -> throw OffWifi()
            STOPPED -> throw Stopped()
            else -> throw IOException("HTTP $status for $url")
        }
    }

    /** Each group on its own: one that fails leaves the others, and is asked for again at the next run. */
    private fun install(planned: PhonePackState, ask: Ask, installed: MutableSet<String>): PhonePackState {
        val downloads = planned.actions.filterIsInstance<DataPackAction.Download>().map { it.entry }
        val total = downloads.sumOf { it.size }
        var problem = planned.problem
        var offWifi = false
        var lastTold = 0L
        fun tell() {
            val now = System.currentTimeMillis()
            if (now - lastTold < PROGRESS_EVERY_MS) return
            lastTold = now
            val done = total - transaction.remainingDownload(downloads.filterNot { it.id in installed })
            host.main { state = planned.with(doneBytes = done, totalBytes = total) }
        }
        for (group in DataPackGroups.of(downloads)) {
            if (isCancelled || offWifi || problem in WITHOUT_SERVER) break
            try {
                tell()
                group.forEach { receive(it, ask.wifiOnly, ::tell) }
                val files = transaction.install(group, { _, _ -> throw IOException("Incomplete") }) { isCancelled }
                drop(group, files)
                installed += group.map { it.id }
            } catch (e: IOException) {
                offWifi = e is OffWifi
                problem = problem(e) ?: problem
            }
        }
        val actions = planned.actions.map { a ->
            when {
                a.entry.id in installed -> DataPackAction.UpToDate(a.entry)
                offWifi && a is DataPackAction.Download -> DataPackAction.WaitingForWifi(a.entry)
                else -> a
            }
        }
        val done = downloads.filter { it.id in installed }.sumOf { it.size }
        return planned.with(
            problem = problem, isStopped = isCancelled, doneBytes = done, totalBytes = total, actions = actions,
        )
    }

    /** What is left of the file, straight after what an interrupted download left of it. */
    private fun receive(entry: DataPackEntry, wifiOnly: Boolean, received: () -> Unit) {
        if (transaction.remainingDownload(listOf(entry)) == 0L) return
        val part = File(dir, entry.fileName + ".part")
        if (part.length() > entry.size) part.delete()
        check(host.download(entry.url, part.path, part.length(), entry.size, wifiOnly, received), entry.url)
    }

    /** Another copy of the same pack under another name would be searched twice. */
    private fun drop(group: List<DataPackEntry>, files: List<File>) {
        for ((entry, file) in group.zip(files)) {
            files().filter { it != file && pack(it)?.id == entry.id }.forEach { it.delete() }
        }
    }

    companion object {
        const val UNREACHABLE = 0
        const val OFF_WIFI = -1
        const val STOPPED = -2

        internal const val CORE = "places"
        internal const val LAYER = "places-osm"
        private const val INDEX = "places-index-FR.sqlite"
        private val REGION = Regex("[A-Z0-9-]{2,16}")
        private const val GZIP_FIRST = 0x1f
        private const val GZIP_SECOND = 0x8b
        private const val INACTIVE = ".inactive"
        private const val CATALOG = "catalog.json"
        private const val ON = "packs-on"
        private const val WIFI_ONLY = "packs-wifi-only"
        private const val REMOVED = "packs-removed"
        private const val OFF = "off"
        private val WITHOUT_SERVER = setOf(PhonePackProblem.DENIED, PhonePackProblem.NO_NETWORK)
        private const val MAX_DOCUMENT = 4L * 1024 * 1024
        private const val PROGRESS_EVERY_MS = 300L
        private const val OK = 200
        private const val PARTIAL = 206
        private const val UNAUTHORIZED = 401
        private const val FORBIDDEN = 403
    }
}

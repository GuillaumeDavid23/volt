package fr.hexoria.volt.app.places

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.net.Uri
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.sdk.search.PlacesPacks
import app.organicmaps.sdk.util.log.Logger
import fr.hexoria.volt.app.data.VoltDataManager
import fr.hexoria.volt.ev.PackedAsset
import fr.hexoria.volt.ev.packs.BundledPack
import fr.hexoria.volt.ev.packs.DataPackInstaller
import fr.hexoria.volt.ev.packs.DataPackTransaction
import fr.hexoria.volt.ev.packs.InstalledDataPack
import fr.hexoria.volt.ev.packs.PackImport
import fr.hexoria.volt.ev.packs.PackLayers
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * A data pack on this phone, as described by the core (see [PlacesPacks]). [generated] is the generation date of a
 * Places pack or of the national index, and the source batch date of an address pack. [kind] is the meta kind
 * (places, places-osm, addresses, places-index), the first part of its manifest id.
 */
data class PlacesPackInfo(
    val region: String,
    val places: Int,
    val generated: String,
    val attribution: String,
    val path: String,
    val kind: String = "places",
) {
    val isAddresses: Boolean get() = kind == "addresses"

    /** The national index (communes, postcodes), shipped in the APK: not a pack the user manages. */
    val isNationalIndex: Boolean get() = kind == "places-index"

    /** Manifest id, also the name of the installed file (DataPackEntry.fileName). */
    val id: String get() = InstalledDataPack.idOf(kind, region)

    companion object {
        fun parse(description: String): PlacesPackInfo? {
            val f = description.split(PlacesPacks.FIELD_SEPARATOR)
            if (f.size < 5) return null
            return PlacesPackInfo(f[0], f[1].toIntOrNull() ?: 0, f[2], f[3], f[4], f.getOrNull(5) ?: "places")
        }
    }
}

/**
 * Offline Places and address packs: files in `files/places`, loaded into the native search when enabled.
 * There is no download server yet: packs are imported from a local file (.sqlite or .sqlite.gz).
 */
object VoltPlacesStore {
    const val KEY_ENABLED = "volt_places_enabled"
    private const val TAG = "VoltPlaces"
    private const val BUNDLED_INDEX = "volt/places-index-FR.sqlite.gz"
    private const val BUNDLED_INDEX_VERSION = "volt/places-index-FR.version"
    private const val BUNDLED_INDEX_FILE = "places-index-FR.sqlite"
    private val REGION = Regex("[A-Z0-9-]{2,16}")
    private const val BUFFER = 64 * 1024
    private const val CORE = "places"
    private const val LAYER = "places-osm"
    private const val INACTIVE = ".inactive"

    fun dir(context: Context): File = File(context.filesDir, "places").apply { mkdirs() }

    fun isEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit { putBoolean(KEY_ENABLED, enabled) }
        reload(context)
    }

    /** Called once the native core is ready, off the main thread. */
    @JvmStatic
    fun loadInBackground(context: Context) {
        val app = context.applicationContext
        Thread({
            // Before the first native load: a core/layer update cut short goes back to the previous packs.
            if (transaction(app).recover()) Logger.w(TAG, "Interrupted pack update recovered")
            installBundledIndex(app)
            reload(app)
        }, "VoltPlaces").start()
    }

    /**
     * Copies the national index shipped in the APK (assets/volt) unless the phone has one as recent, downloaded
     * through the data manifest (kind places-index): the index is updated without a new APK.
     */
    @Synchronized
    private fun installBundledIndex(context: Context) {
        val bundled = try {
            context.assets.open(BUNDLED_INDEX_VERSION).bufferedReader().use { it.readText().trim() }
        } catch (_: IOException) {
            return
        }
        val target = File(dir(context), BUNDLED_INDEX_FILE)
        val current = target.takeIf { it.exists() }
            ?.let { PlacesPacks.nativeInspect(it.absolutePath) }
            ?.let(PlacesPackInfo::parse)
            ?.generated
        if (!BundledPack.shouldInstall(current, bundled)) return
        val tmp = File(dir(context), "index.tmp")
        try {
            PackedAsset.stream(BUNDLED_INDEX, context.assets::open).use { src ->
                tmp.outputStream().use { src.copyTo(it) }
            }
            checkIo(tmp.renameTo(target)) { "Cannot store the national index" }
            Logger.i(TAG, "National index $bundled installed from the APK")
        } catch (e: IOException) {
            Logger.e(TAG, "National index not installed", e)
        } finally {
            tmp.delete()
        }
    }

    /**
     * Installs packs as one unit ([DataPackTransaction]); the switch holds this object's lock, so [reload] never
     * loads a half-switched folder. Validation: every file opens natively and each OSM layer matches its core.
     */
    fun transaction(context: Context): DataPackTransaction {
        val dir = dir(context)
        val installer = DataPackInstaller(dir, { PlacesPacks.nativeInspect(it.absolutePath) != null })
        return DataPackTransaction(
            dir,
            installer,
            { dir.usableSpace },
            { files -> files.all(::opensNatively) && layersMatchCores(dir, files) },
            switchLock = this,
        )
    }

    private fun opensNatively(file: File): Boolean = PlacesPacks.nativeInspect(file.absolutePath) != null

    private fun layersMatchCores(dir: File, files: List<File>): Boolean = files
        .filter { it.name.startsWith("$LAYER-") }
        .all { layer ->
            val core = File(dir, "$CORE-" + layer.name.removePrefix("$LAYER-"))
            PackLayers.problem(core.exists(), metaBuild(core), metaBuild(layer)) == null
        }

    @Synchronized
    fun reload(context: Context) {
        setAsideLayersWithoutCore(dir(context))
        PlacesPacks.nativeClear()
        if (isEnabled(context)) {
            PlacesPacks.nativeLoadDirectory(dir(context).absolutePath)
        } else {
            // The communes still choose the maps to search and fill the first results: the switch is for the places.
            File(dir(context), BUNDLED_INDEX_FILE).takeIf { it.exists() }
                ?.let { PlacesPacks.nativeLoadNationalIndex(it.absolutePath) }
        }
    }

    /** Packs found in the directory, loaded or not (the switch may be off). */
    fun installed(context: Context): List<PlacesPackInfo> =
        dir(context).listFiles { f -> f.name.endsWith(".sqlite") }.orEmpty()
            .mapNotNull { f -> PlacesPacks.nativeInspect(f.absolutePath)?.let(PlacesPackInfo::parse) }
            .sortedWith(compareBy({ it.isAddresses }, { it.region }))

    /** A pack imported by hand and what it did to the pack of the same id ([PackImport.Outcome]). */
    data class Imported(val info: PlacesPackInfo, val outcome: PackImport.Outcome)

    /** The file is older than the installed pack of the same id ([installed] = its date): nothing changed. */
    class OlderThanInstalled(val installed: String) : IOException("older than the installed pack ($installed)")

    /** Another file of the same date as the installed pack ([installed]): nothing changed. */
    class SameDateAsInstalled(val installed: String) : IOException("same date as the installed pack ($installed)")

    /** The file could not be read to the end (truncated or damaged download). */
    class Damaged(cause: Throwable) : IOException("damaged or incomplete file", cause)

    /** An OSM layer (ODbL) whose places core is missing or of another build ([PackLayers]). */
    class LayerWithoutCore(val problem: PackLayers.Problem) :
        IOException("OSM layer without its places pack ($problem)")

    /** The file is a pack of a schema this app does not read yet. */
    class NeedsAppUpdate : IOException("pack made for a newer version of the app")

    /**
     * Copies a pack chosen by the user, checks it, and replaces the pack of the same id unless it is the same file
     * (nothing to do) or an older one (refused: delete the installed pack first to go back).
     */
    @Synchronized
    fun import(context: Context, uri: Uri): Imported {
        val tmp = File(dir(context), "import.tmp")
        try {
            val input = context.contentResolver.openInputStream(uri)
            checkIo(input != null) { "Cannot open $uri" }
            copyPack(input!!, tmp)
            val info = PlacesPacks.nativeInspect(tmp.absolutePath)?.let(PlacesPackInfo::parse)
            if (info == null && declaresNewerSchema(tmp)) throw NeedsAppUpdate()
            checkIo(info != null && REGION.matches(info.region)) { "Not a VoltNav pack" }
            val kind = info!!.kind
            // Same name as a downloaded copy (DataPackEntry.fileName): never two files for one pack.
            val target = File(dir(context), info.id.replace('/', '-') + ".sqlite")
            val outcome = checkAgainstInstalled(context, info, tmp, target)
            if (outcome == PackImport.Outcome.SAME) return Imported(info.copy(path = target.absolutePath), outcome)
            dir(context).listFiles { f -> f.name == "$kind-${info.region}.sqlite" && f != target }
                ?.forEach { it.delete() }
            checkIo(tmp.renameTo(target)) { "Cannot store the pack" }
            File(target.path + INACTIVE).delete()
            reload(context)
            return Imported(info.copy(path = target.absolutePath), outcome)
        } finally {
            tmp.delete()
        }
    }

    /** Unzips when needed; a truncated or damaged file becomes [Damaged], not a raw zlib message. */
    private fun copyPack(input: java.io.InputStream, tmp: File) {
        try {
            unzipIfNeeded(input).use { src -> tmp.outputStream().use { src.copyTo(it) } }
        } catch (e: java.util.zip.ZipException) {
            throw Damaged(e)
        } catch (e: java.io.EOFException) {
            throw Damaged(e)
        }
    }

    /** What [tmp] does to the installed pack [target]; throws when it must not replace it or lacks its core. */
    private fun checkAgainstInstalled(
        context: Context,
        info: PlacesPackInfo,
        tmp: File,
        target: File,
    ): PackImport.Outcome {
        val installed = target.takeIf { it.exists() }
            ?.let { PlacesPacks.nativeInspect(it.absolutePath) }
            ?.let(PlacesPackInfo::parse)
        val outcome =
            PackImport.outcome(info.generated, sha256(tmp), installed?.generated, installed?.let { sha256(target) })
        val refusal = when (outcome) {
            PackImport.Outcome.OLDER -> OlderThanInstalled(installed!!.generated)
            PackImport.Outcome.SAME_DATE -> SameDateAsInstalled(installed!!.generated)
            else -> null
        }
        if (refusal != null) throw refusal
        if (info.kind == LAYER && outcome != PackImport.Outcome.SAME) {
            val core = File(dir(context), "$CORE-${info.region}.sqlite")
            PackLayers.problem(core.exists(), metaBuild(core), metaBuild(tmp))?.let { throw LayerWithoutCore(it) }
        }
        return outcome
    }

    /**
     * OSM layers whose core is missing or of another build (a core updated alone, files from an older app) are
     * renamed `.inactive`, out of the native loader's `.sqlite` files, and logged; importing a matching layer
     * replaces them. Never loads ODbL places without their core.
     */
    private fun setAsideLayersWithoutCore(dir: File) {
        val layers = dir.listFiles { f -> f.name.startsWith("$LAYER-") && f.name.endsWith(".sqlite") }.orEmpty()
        for (layer in layers) {
            val region = layer.name.removePrefix("$LAYER-").removeSuffix(".sqlite")
            val core = File(dir, "$CORE-$region.sqlite")
            val problem = PackLayers.problem(core.exists(), metaBuild(core), metaBuild(layer)) ?: continue
            val aside = File(dir, layer.name + INACTIVE)
            aside.delete()
            Logger.w(TAG, "OSM layer ${layer.name} set aside: $problem (moved=${layer.renameTo(aside)})")
        }
    }

    /**
     * meta.build of a pack; packs up to q3g have none, so their version and source date stand in for it (a q3g
     * core with an older layer is then refused too). Null when absent or unreadable.
     */
    private fun metaBuild(file: File): String? = if (!file.exists()) {
        null
    } else {
        try {
            SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                fun meta(key: String) = db.rawQuery("SELECT value FROM meta WHERE key = ?", arrayOf(key)).use {
                    if (it.moveToFirst()) it.getString(0)?.trim('"')?.takeIf(String::isNotEmpty) else null
                }
                PackLayers.identity(meta("build"), meta("version"), meta("source_date"))
            }
        } catch (_: SQLiteException) {
            null
        }
    }

    /** A database with a meta table whose schema is newer than this app reads ([PackImport.needsAppUpdate]). */
    private fun declaresNewerSchema(file: File): Boolean = try {
        SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            fun meta(key: String) = db.rawQuery("SELECT value FROM meta WHERE key = ?", arrayOf(key)).use {
                if (it.moveToFirst()) it.getString(0)?.trim('"') else null
            }
            PackImport.needsAppUpdate(meta("kind") ?: "places", meta("schema")?.toLongOrNull())
        }
    } catch (_: SQLiteException) {
        false
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @Synchronized
    fun delete(context: Context, pack: PlacesPackInfo) {
        VoltDataManager.removed(context, pack.id)
        PlacesPacks.nativeClear()
        File(pack.path).delete()
        // requires: the OSM layer of a zone goes with its places core.
        if (pack.kind == CORE) {
            File(dir(context), "$LAYER-${pack.region}.sqlite").delete()
            File(dir(context), "$LAYER-${pack.region}.sqlite$INACTIVE").delete()
        }
        reload(context)
    }

    private inline fun checkIo(condition: Boolean, message: () -> String) {
        if (!condition) throw IOException(message())
    }

    private fun unzipIfNeeded(input: InputStream): InputStream {
        val buffered = BufferedInputStream(input)
        buffered.mark(2)
        val gzip = buffered.read() == 0x1f && buffered.read() == 0x8b
        buffered.reset()
        return if (gzip) GZIPInputStream(buffered) else buffered
    }
}

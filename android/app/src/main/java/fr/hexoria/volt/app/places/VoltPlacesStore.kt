package fr.hexoria.volt.app.places

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.sdk.search.PlacesPacks
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * A Places or address pack on this phone, as described by the core (see [PlacesPacks]). [date] is the
 * generation date of a Places pack and the source batch date of an address pack.
 */
data class PlacesPackInfo(
    val region: String,
    val places: Int,
    val generated: String,
    val attribution: String,
    val path: String,
    val isAddresses: Boolean = false,
) {
    companion object {
        fun parse(description: String): PlacesPackInfo? {
            val f = description.split(PlacesPacks.FIELD_SEPARATOR)
            if (f.size < 5) return null
            return PlacesPackInfo(f[0], f[1].toIntOrNull() ?: 0, f[2], f[3], f[4], f.getOrNull(5) == "addresses")
        }
    }
}

/**
 * Offline Places and address packs: files in `files/places`, loaded into the native search when enabled.
 * There is no download server yet: packs are imported from a local file (.sqlite or .sqlite.gz).
 */
object VoltPlacesStore {
    const val KEY_ENABLED = "volt_places_enabled"
    private val REGION = Regex("[A-Z0-9-]{2,16}")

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
        Thread({ reload(app) }, "VoltPlaces").start()
    }

    @Synchronized
    fun reload(context: Context) {
        PlacesPacks.nativeClear()
        if (isEnabled(context)) PlacesPacks.nativeLoadDirectory(dir(context).absolutePath)
    }

    /** Packs found in the directory, loaded or not (the switch may be off). */
    fun installed(context: Context): List<PlacesPackInfo> =
        dir(context).listFiles { f -> f.name.endsWith(".sqlite") }.orEmpty()
            .mapNotNull { f -> PlacesPacks.nativeInspect(f.absolutePath)?.let(PlacesPackInfo::parse) }
            .sortedWith(compareBy({ it.isAddresses }, { it.region }))

    /** Copies a pack chosen by the user, checks it, and replaces the pack of the same region. */
    @Synchronized
    fun import(context: Context, uri: Uri): PlacesPackInfo {
        val tmp = File(dir(context), "import.tmp")
        try {
            val input = context.contentResolver.openInputStream(uri)
            checkIo(input != null) { "Cannot open $uri" }
            unzipIfNeeded(input!!).use { src -> tmp.outputStream().use { src.copyTo(it) } }
            val info = PlacesPacks.nativeInspect(tmp.absolutePath)?.let(PlacesPackInfo::parse)
            checkIo(info != null && REGION.matches(info.region)) { "Not a VoltNav pack" }
            val kind = if (info!!.isAddresses) "addresses" else "places"
            // Same name as a downloaded copy (DataPackEntry.fileName): never two files for one pack.
            val id = fr.hexoria.volt.ev.packs.InstalledDataPack.idOf(kind, info.region)
            val target = File(dir(context), id.replace('/', '-') + ".sqlite")
            dir(context).listFiles { f -> f.name == "$kind-${info.region}.sqlite" && f != target }
                ?.forEach { it.delete() }
            checkIo(tmp.renameTo(target)) { "Cannot store the pack" }
            reload(context)
            return info.copy(path = target.absolutePath)
        } finally {
            tmp.delete()
        }
    }

    @Synchronized
    fun delete(context: Context, pack: PlacesPackInfo) {
        PlacesPacks.nativeClear()
        File(pack.path).delete()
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

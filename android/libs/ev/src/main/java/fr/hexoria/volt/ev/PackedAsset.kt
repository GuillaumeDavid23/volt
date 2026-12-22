package fr.hexoria.volt.ev

import java.io.BufferedReader
import java.io.FileNotFoundException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Opens a data file shipped gzipped in the sources (`name.gz`) whatever the packaging did with it. The Android Gradle
 * plugin gunzips `.gz` assets when it merges them and drops the extension, so the APK holds `name` (deflated by the
 * APK zip itself): VoltNav looked for `volt/charge_tariffs.tsv.gz` and never found it (Alpha 3 and Alpha 4, charging
 * prices back to the defaults). The plain name is tried first, then the gzipped one (JVM tests, other packagings).
 */
object PackedAsset {
    /** [name] without `.gz`; [open] throws [FileNotFoundException] (or any IOException) for a missing file. */
    @JvmStatic
    fun reader(name: String, open: (String) -> InputStream): BufferedReader = stream(name, open).bufferedReader()

    /**
     * The uncompressed bytes of [name], for binary files: the national index was opened as `.gz` only and never
     * installed from the APK (campaign of 22/12).
     */
    @JvmStatic
    fun stream(name: String, open: (String) -> InputStream): InputStream {
        val plain = name.removeSuffix(GZ)
        val stream = try {
            open(plain)
        } catch (missing: FileNotFoundException) {
            try {
                GZIPInputStream(open(plain + GZ))
            } catch (alsoMissing: FileNotFoundException) {
                alsoMissing.addSuppressed(missing)
                throw alsoMissing
            }
        }
        return stream
    }

    private const val GZ = ".gz"
}

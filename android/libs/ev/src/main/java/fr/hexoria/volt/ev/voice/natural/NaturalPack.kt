package fr.hexoria.volt.ev.voice.natural

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** One downloaded file, checked against [sha256] before use. */
data class PackFile(val name: String, val url: String, val sha256: String, val bytes: Long)

/** Weight precision: int8 is the default candidate (4 times smaller, faster on the cloud CPU, see the report). */
enum class NaturalVariant { INT8, FP32 }

/**
 * A downloadable VoltNav Natural voice: model graphs, tokenizer and one precomputed voice. Nothing of it is in
 * the APK. [license] and [attribution] must be shown in the voice settings (CC BY 4.0 requires the credit).
 */
data class NaturalPack(
    val id: String,
    val version: String,
    val variant: NaturalVariant,
    val files: List<PackFile>,
    val license: String,
    val attribution: String,
) {
    val totalBytes: Long get() = files.sumOf { it.bytes }
}

sealed interface InstallState {
    data object NotInstalled : InstallState

    data class Downloading(val doneBytes: Long, val totalBytes: Long) : InstallState

    data object Ready : InstallState

    data class Failed(val reason: String) : InstallState
}

/** Downloads [url] into [dest], reporting the bytes written so far. Throws [IOException] on failure. */
fun interface Fetcher {
    fun fetch(url: String, dest: File, progress: (Long) -> Unit, isCancelled: () -> Boolean)
}

/**
 * Installs a [NaturalPack] in `<root>/<id>-<version>-<variant>/`: each file goes to a `.part` file, is checked
 * against its SHA-256 and only then renamed; a `READY` marker is written last. A pack without the marker, or
 * with a file of the wrong size, is not used. Integrity is checked once at download time, as for map files.
 */
class NaturalInstaller(private val root: File, private val fetcher: Fetcher) {
    fun dir(pack: NaturalPack) = File(root, "${pack.id}-${pack.version}-${pack.variant.name.lowercase()}")

    fun state(pack: NaturalPack): InstallState {
        val d = dir(pack)
        val ready = File(d, READY).isFile && pack.files.all { File(d, it.name).length() == it.bytes }
        return if (ready) InstallState.Ready else InstallState.NotInstalled
    }

    fun install(pack: NaturalPack, onState: (InstallState) -> Unit, isCancelled: () -> Boolean): InstallState {
        val d = dir(pack)
        val result = try {
            check(d.isDirectory || d.mkdirs()) { "cannot create $d" }
            File(d, READY).delete()
            val missing = pack.files.filter { File(d, it.name).length() != it.bytes }
            val needed = missing.sumOf { it.bytes }
            check(d.usableSpace >= needed + needed / FREE_SPACE_MARGIN_DIVISOR) { "not enough free space" }
            var done = pack.totalBytes - needed
            onState(InstallState.Downloading(done, pack.totalBytes))
            for (f in missing) {
                if (isCancelled()) return InstallState.Failed("cancelled").also(onState)
                val part = File(d, f.name + ".part")
                part.delete()
                val base = done
                fetcher.fetch(f.url, part, {
                    onState(InstallState.Downloading(base + it, pack.totalBytes))
                }, isCancelled)
                if (isCancelled()) return InstallState.Failed("cancelled").also(onState)
                val digest = sha256(part)
                if (part.length() != f.bytes || !digest.equals(f.sha256, ignoreCase = true)) {
                    part.delete()
                    return InstallState.Failed("integrity check failed for ${f.name}").also(onState)
                }
                val target = File(d, f.name)
                target.delete()
                check(part.renameTo(target)) { "cannot move ${f.name}" }
                done = base + f.bytes
            }
            File(d, READY).writeText(pack.files.joinToString("\n") { "${it.sha256}  ${it.name}" })
            InstallState.Ready
        } catch (e: IOException) {
            InstallState.Failed(e.message ?: "download failed")
        } catch (e: IllegalStateException) {
            InstallState.Failed(e.message ?: "install failed")
        }
        onState(result)
        return result
    }

    fun delete(pack: NaturalPack): Boolean = dir(pack).deleteRecursively()

    /**
     * Installs of the same voice other than [pack] (an older version or another variant), complete or not.
     * A non-empty list with [pack] missing means an update is available.
     */
    fun others(pack: NaturalPack): List<File> {
        val current = dir(pack).name
        return root.listFiles().orEmpty()
            .filter { it.isDirectory && it.name.startsWith("${pack.id}-") && it.name != current }
            .sortedBy { it.name }
    }

    /** Removes [others]: called once [pack] is ready, and when the driver deletes the voice. */
    fun deleteOthers(pack: NaturalPack) = others(pack).forEach { it.deleteRecursively() }

    /** Bytes used by every install of this voice, current and older. */
    fun bytesOnDisk(pack: NaturalPack): Long =
        (others(pack) + dir(pack)).sumOf { d -> d.walkTopDown().filter { it.isFile }.sumOf { it.length() } }

    companion object {
        const val READY = "READY"
        private const val FREE_SPACE_MARGIN_DIVISOR = 10
        private const val BUFFER = 1 shl 16

        fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(BUFFER)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

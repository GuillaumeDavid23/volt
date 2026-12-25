package fr.hexoria.volt.ev.packs

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * Downloads and installs one data pack, without Android: the app gives it the HTTP connection. An interrupted
 * download is resumed from its `.part` file; the installed pack is only replaced by a file whose two SHA-256
 * (compressed and decompressed) match the manifest, in one atomic rename. A failure at any step leaves the
 * previous pack in place.
 *
 * @param dir folder of the installed packs (the one the native search loads).
 * @param check refuses a decompressed file the native search cannot read (JNI inspect in the app).
 */
class DataPackInstaller(
    private val dir: File,
    private val check: (File) -> Boolean,
    private val rename: (File, File) -> Boolean = { from, to -> from.renameTo(to) },
) {
    /** An opened download. [offset] is where the body starts: 0, or the requested resume point. */
    class Download(val body: InputStream, val offset: Long)

    fun interface Opener {
        /** Opens [url] from byte [from]; a server ignoring the range answers with offset 0. */
        fun open(url: String, from: Long): Download
    }

    fun partFile(entry: DataPackEntry): File = File(dir, entry.fileName + ".part")

    /** Downloads (resuming if possible), checks and installs [entry]. Returns the installed file. */
    @Throws(IOException::class)
    fun install(entry: DataPackEntry, opener: Opener, isCancelled: () -> Boolean = { false }): File {
        val staged = prepare(entry, opener, isCancelled)
        try {
            ensure(!isCancelled()) { "Cancelled" }
            val target = File(dir, entry.fileName)
            ensure(rename(staged, target)) { "Cannot install ${entry.fileName}" }
            return target
        } finally {
            staged.delete()
        }
    }

    /** File where [prepare] leaves a checked pack, ready to be switched in. */
    fun stagedFile(entry: DataPackEntry): File = File(dir, entry.fileName + STAGED)

    /**
     * Downloads (resuming if possible) and checks [entry] without touching the installed pack: returns
     * [stagedFile], whose size and SHA-256 match the manifest and which [check] accepted. [DataPackTransaction]
     * switches several staged files in together.
     */
    @Throws(IOException::class)
    fun prepare(entry: DataPackEntry, opener: Opener, isCancelled: () -> Boolean = { false }): File {
        dir.mkdirs()
        val part = partFile(entry)
        val unpacked = File(dir, entry.fileName + ".tmp")
        val staged = stagedFile(entry)
        // Received before a cut, while the rest of its transaction was still to come.
        if (isStaged(entry) && sha256(staged) == entry.installedSha256 && check(staged)) return staged
        try {
            download(entry, part, opener, isCancelled)
            val downloadOk = sha256(part) == entry.sha256
            if (!downloadOk) part.delete()
            ensure(downloadOk) { "Pack ${entry.fileName}: checksum mismatch, download discarded" }
            if (entry.gzip) {
                GZIPInputStream(part.inputStream().buffered()).use { src ->
                    unpacked.outputStream().use { src.copyTo(it) }
                }
            } else {
                part.inputStream().use { src -> unpacked.outputStream().use { src.copyTo(it) } }
            }
            ensure(unpacked.length() == entry.installedSize && sha256(unpacked) == entry.installedSha256) {
                "Pack ${entry.fileName}: decompressed file does not match the manifest"
            }
            ensure(check(unpacked)) { "Pack ${entry.fileName}: not readable by this app" }
            ensure(!isCancelled()) { "Cancelled" }
            staged.delete()
            ensure(rename(unpacked, staged)) { "Cannot stage ${entry.fileName}" }
            part.delete()
            return staged
        } finally {
            unpacked.delete()
        }
    }

    /** A staged file that looks like [entry]; [prepare] checks its content before using it. */
    internal fun isStaged(entry: DataPackEntry): Boolean =
        stagedFile(entry).let { it.exists() && it.length() == entry.installedSize }

    /** Bytes still to download for [entry] (a partial download is resumed). */
    fun remainingDownload(entry: DataPackEntry): Long {
        // Checked and waiting for the rest of its transaction: nothing left to receive.
        if (isStaged(entry)) return 0L
        val have = partFile(entry).let { if (it.exists()) it.length() else 0L }
        return if (have > entry.size) entry.size else entry.size - have
    }

    private fun download(entry: DataPackEntry, part: File, opener: Opener, isCancelled: () -> Boolean) {
        var have = if (part.exists()) part.length() else 0L
        if (have > entry.size) {
            part.delete()
            have = 0L
        }
        if (have == entry.size) return
        val download = opener.open(entry.url, have)
        val append = download.offset == have && have > 0
        download.body.use { body ->
            FileOutputStream(part, append).use { out -> copy(body, out, isCancelled) }
        }
        ensure(part.length() == entry.size) {
            "Pack ${entry.fileName}: ${part.length()} of ${entry.size} bytes, will resume"
        }
    }

    private fun copy(input: InputStream, out: OutputStream, isCancelled: () -> Boolean) {
        val buffer = ByteArray(BUFFER)
        while (true) {
            ensure(!isCancelled()) { "Cancelled" }
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
        }
    }

    private inline fun ensure(condition: Boolean, message: () -> String) {
        if (!condition) throw IOException(message())
    }

    /** Removes decompression leftovers of a killed process; partial downloads are kept to be resumed. */
    fun cleanLeftovers() {
        dir.listFiles { f -> f.name.endsWith(".sqlite.tmp") }?.forEach { it.delete() }
    }

    companion object {
        private const val BUFFER = 64 * 1024
        internal const val STAGED = ".staged"

        fun sha256(file: File): String {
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
    }
}

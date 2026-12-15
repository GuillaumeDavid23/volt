package fr.hexoria.volt.ev

import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean

/** One place a pack can be read from (downloaded file, APK asset), most trusted last. */
class PackCandidate(val name: String, val open: () -> InputStream)

/** A pack that passed [IrvePackChecks.isUsable], and where it came from. */
class LoadedPack(val name: String, val pack: IrvePack.Result)

/** Rules shared by startup loading and the in-app update. */
object IrvePackChecks {
    /** A pack with more unparsable lines than this share of its stations is considered damaged. */
    private const val MAX_BROKEN_SHARE = 0.01

    /** Strict yyyy-MM-dd: a real calendar date, no trailing text. */
    fun isValidDate(date: String?): Boolean {
        if (date == null || !DATE.matches(date)) return false
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return runCatching { format.parse(date) }.getOrNull() != null
    }

    fun isUsable(pack: IrvePack.Result): Boolean = pack.stations.isNotEmpty() &&
        pack.brokenLines <= pack.stations.size * MAX_BROKEN_SHARE &&
        isValidDate(IrvePack.sourceDate(pack.header))

    /**
     * Reads the candidates newest source date first and returns the first usable one. A candidate whose header
     * looks fine but whose body is damaged is skipped, so a bad download falls back to the bundled pack.
     */
    fun loadNewest(candidates: List<PackCandidate>, onError: (String, Throwable?) -> Unit = { _, _ -> }): LoadedPack? {
        val dated = candidates.map { c ->
            val date = runCatching { c.open().use { IrvePack.sourceDate(IrvePack.readHeaderGzip(it)) } }
                .onFailure { onError(c.name, it) }
                .getOrNull()
            c to date.takeIf { isValidDate(it) }.orEmpty()
        }
        for ((candidate, _) in dated.sortedByDescending { it.second }) {
            val pack = runCatching { candidate.open().use { IrvePack.readGzip(it) } }
                .onFailure { onError(candidate.name, it) }
                .getOrNull()
            if (pack != null && isUsable(pack)) return LoadedPack(candidate.name, pack)
            if (pack != null) onError(candidate.name, null)
        }
        return null
    }

    private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")
}

/**
 * Downloads-and-converts pipeline for the in-app IRVE update, without Android: the app gives it the HTTP
 * stream. One update at a time; the installed pack is only replaced by a fully checked one.
 */
class IrvePackUpdater(private val target: File) {
    enum class Phase { DOWNLOADING, CHECKING, INSTALLING }

    fun interface Progress {
        /** [totalBytes] is null when the server did not send a length. Called on the updating thread. */
        fun onProgress(phase: Phase, bytesRead: Long, totalBytes: Long?)
    }

    /** What the currently loaded pack looks like, to refuse going backwards. */
    data class Current(val sourceDate: String?, val stationCount: Int)

    class CancelledException : IOException("Update cancelled")

    class AlreadyRunningException : IOException("An update is already running")

    private val running = AtomicBoolean(false)

    @Volatile
    private var cancelRequested = false

    val isRunning: Boolean get() = running.get()

    /** Asks the running update to stop at its next read; the installed pack stays untouched. */
    fun cancel() {
        cancelRequested = true
    }

    /**
     * Converts [csv] (closed here) into a new pack, checks it fully and installs it at [target].
     * Returns the checked pack so the caller can use it without reading the file again.
     *
     * @param totalBytes expected length of [csv] (Content-Length), checked at the end when known.
     * @param today yyyy-MM-dd, the latest acceptable source date.
     */
    @Throws(IOException::class)
    fun update(
        csv: InputStream,
        totalBytes: Long?,
        today: String,
        current: Current,
        progress: Progress,
    ): IrvePack.Result {
        if (!running.compareAndSet(false, true)) throw AlreadyRunningException()
        cancelRequested = false
        val tmp = File(target.path + ".tmp")
        try {
            target.parentFile?.mkdirs()
            val counting = CountingStream(csv, totalBytes, progress)
            counting.bufferedReader(Charsets.UTF_8).use { reader ->
                tmp.outputStream().use { IrveCsv.toPack(reader, it, today) }
            }
            if (totalBytes != null && counting.count != totalBytes) {
                throw IOException("Truncated download: ${counting.count} of $totalBytes bytes")
            }
            progress.onProgress(Phase.CHECKING, counting.count, totalBytes)
            val pack = tmp.inputStream().use { IrvePack.readGzip(it) }
            check(pack, today, current)
            checkCancelled()
            progress.onProgress(Phase.INSTALLING, counting.count, totalBytes)
            install(tmp)
            return pack
        } finally {
            tmp.delete()
            running.set(false)
        }
    }

    private fun check(pack: IrvePack.Result, today: String, current: Current) {
        val date = IrvePack.sourceDate(pack.header)
        val problem = when {
            date == null || !IrvePackChecks.isUsable(pack) ->
                "damaged or empty pack (${pack.stations.size} stations, date $date)"

            date > today -> "source date $date is in the future"

            current.sourceDate != null && date < current.sourceDate ->
                "source date $date older than ${current.sourceDate}"

            // Not an integrity proof (the checks above are), only a guard against a mostly empty source.
            pack.stations.size < current.stationCount * MIN_KEPT_SHARE -> "only ${pack.stations.size} stations"

            else -> null
        }
        if (problem != null) throw IOException("New pack refused: $problem")
    }

    /** Moves [tmp] over [target], keeping the old pack until the new one is in place. */
    private fun install(tmp: File) {
        val backup = File(target.path + ".bak")
        backup.delete()
        if (target.exists() && !target.renameTo(backup)) throw IOException("Cannot back up $target")
        if (!tmp.renameTo(target)) {
            backup.renameTo(target)
            throw IOException("Cannot install the new pack")
        }
        backup.delete()
    }

    private fun checkCancelled() {
        if (cancelRequested) throw CancelledException()
    }

    private inner class CountingStream(input: InputStream, private val total: Long?, private val progress: Progress) :
        FilterInputStream(input) {
        var count = 0L
            private set
        private var reported = 0L

        override fun read(): Int {
            checkCancelled()
            val b = super.read()
            if (b >= 0) advance(1)
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            checkCancelled()
            val n = super.read(b, off, len)
            if (n > 0) advance(n.toLong())
            return n
        }

        private fun advance(n: Long) {
            count += n
            if (count - reported >= REPORT_EVERY_BYTES) {
                reported = count
                progress.onProgress(Phase.DOWNLOADING, count, total)
            }
        }
    }

    private companion object {
        const val MIN_KEPT_SHARE = 0.8
        const val REPORT_EVERY_BYTES = 1L shl 20
    }
}

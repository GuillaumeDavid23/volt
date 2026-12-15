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
 * connection. One update at a time; the installed pack is only replaced by a fully checked one, in a single
 * atomic rename, so a killed process leaves either the old pack or the new one, never none.
 *
 * @param rename replaces the second file by the first; tests inject failures here.
 */
class IrvePackUpdater(
    private val target: File,
    private val rename: (File, File) -> Boolean = { from, to -> from.renameTo(to) },
) {
    enum class Phase { DOWNLOADING, CHECKING, INSTALLING }

    fun interface Progress {
        /** [totalBytes] is null when the server did not send a length. Called on the updating thread. */
        fun onProgress(phase: Phase, bytesRead: Long, totalBytes: Long?)
    }

    /** What the currently loaded pack looks like, to refuse going backwards. */
    data class Current(val sourceDate: String?, val stationCount: Int)

    /** An opened download: the CSV body and its Content-Length, if sent. */
    class Download(val body: InputStream, val totalBytes: Long?)

    /**
     * One update, from the click to the end, and where it reports [progress]. Created before anything starts,
     * so a cancel arriving while the connection is still opening, or before the worker thread picks the job,
     * is not lost.
     */
    class Run(val progress: Progress = Progress { _, _, _ -> }) {
        @Volatile
        var isCancelled = false
            private set
        private var onCancel: (() -> Unit)? = null

        /** Any thread. Stops the update at its next step; the installed pack stays untouched. */
        fun cancel() {
            val action = synchronized(this) {
                isCancelled = true
                onCancel.also { onCancel = null }
            }
            action?.invoke()
        }

        /** Runs [action] on cancel (at once if already cancelled), e.g. to abort a blocked connection. */
        fun whenCancelled(action: () -> Unit) {
            val now = synchronized(this) {
                if (!isCancelled) onCancel = action
                isCancelled
            }
            if (now) action()
        }

        internal fun throwIfCancelled() {
            if (isCancelled) throw CancelledException()
        }
    }

    class CancelledException : IOException("Update cancelled")

    class AlreadyRunningException : IOException("An update is already running")

    private val running = AtomicBoolean(false)

    val isRunning: Boolean get() = running.get()

    /**
     * Opens the download with [open], converts it into a new pack, checks it fully, builds what the caller
     * needs from it with [prepare] (the station index) and only then installs it at [target]. If [prepare]
     * fails, nothing is installed: the file on disk and the index in memory stay consistent.
     *
     * @param today yyyy-MM-dd, the latest acceptable source date.
     */
    @Throws(IOException::class)
    fun <T> update(
        run: Run,
        open: () -> Download,
        today: String,
        current: Current,
        prepare: (IrvePack.Result) -> T,
    ): T {
        if (!running.compareAndSet(false, true)) throw AlreadyRunningException()
        val tmp = File(target.path + ".tmp")
        try {
            run.throwIfCancelled()
            target.parentFile?.mkdirs()
            val download = open()
            // The first read checks for cancel again, inside use {} so the connection is closed.
            val counting = CountingStream(download.body, download.totalBytes, run)
            counting.bufferedReader(Charsets.UTF_8).use { reader ->
                tmp.outputStream().use { IrveCsv.toPack(reader, it, today) }
            }
            checkLength(counting.count, download.totalBytes)
            run.progress.onProgress(Phase.CHECKING, counting.count, download.totalBytes)
            val pack = tmp.inputStream().use { IrvePack.readGzip(it) }
            check(pack, today, current)
            val prepared = prepare(pack)
            run.throwIfCancelled()
            run.progress.onProgress(Phase.INSTALLING, counting.count, download.totalBytes)
            // Last point of no return: rename(2) replaces the old pack atomically on Android's file systems.
            if (!rename(tmp, target)) throw IOException("Cannot install the new pack")
            return prepared
        } finally {
            tmp.delete()
            running.set(false)
        }
    }

    private fun checkLength(read: Long, expected: Long?) {
        if (expected != null && read != expected) throw IOException("Truncated download: $read of $expected bytes")
    }

    /** Removes what a killed update may leave behind. Call before the first update of the process. */
    fun cleanLeftovers() {
        File(target.path + ".tmp").delete()
        // Written by an earlier version of this class, which swapped through a backup.
        File(target.path + ".bak").delete()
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

    private class CountingStream(input: InputStream, private val total: Long?, private val run: Run) :
        FilterInputStream(input) {
        var count = 0L
            private set
        private var reported = 0L

        override fun read(): Int {
            run.throwIfCancelled()
            val b = super.read()
            if (b >= 0) advance(1)
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            run.throwIfCancelled()
            val n = super.read(b, off, len)
            if (n > 0) advance(n.toLong())
            return n
        }

        private fun advance(n: Long) {
            count += n
            if (count - reported >= REPORT_EVERY_BYTES) {
                reported = count
                run.progress.onProgress(Phase.DOWNLOADING, count, total)
            }
        }
    }

    private companion object {
        const val MIN_KEPT_SHARE = 0.8
        const val REPORT_EVERY_BYTES = 1L shl 20
    }
}

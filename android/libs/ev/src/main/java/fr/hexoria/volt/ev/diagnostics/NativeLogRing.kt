package fr.hexoria.volt.ev.diagnostics

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The last native log lines (WARNING and above) of the running process, kept in files/diagnostics/ so that the next
 * native abort names its cause. In Debug builds a native LOG(LERROR) aborts the process right after the line is
 * logged (logging.cpp, `CHECK_LESS(level, g_LogAbortLevel)`): the line only reached logcat, which the tester cannot
 * read afterwards. Every line is written with one unbuffered write, so it is in the kernel before the abort; ERROR
 * lines are also synced to the disk.
 *
 * Two files of at most [maxBytes] each: `<name>.log` is written, and when it is full it becomes `<name>.1.log`
 * (the older one is dropped). Local only, like the rest of files/diagnostics/; numbers that could be coordinates
 * are coarsened by [LogRedaction].
 */
class NativeLogRing(
    private val dir: File,
    private val name: String = DiagnosticFiles.NATIVE_LOG,
    private val maxBytes: Int = DEFAULT_MAX_BYTES,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var out: FileOutputStream? = null
    private var size = 0L
    private val timeFormat =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }

    /** Writes that failed (full disk…): the ring never throws into the logging path. */
    @Volatile
    var failures = 0
        private set

    /** Message of the last failed write, for the diagnostics summary. */
    @Volatile
    var lastFailure: String? = null
        private set

    val current: File get() = File(dir, "$name.log")
    val previous: File get() = File(dir, "$name.1.log")

    /** One native log line; [priority] is the Android log priority (5 = WARN, 6 = ERROR). Lower ones are ignored. */
    @Synchronized
    fun append(priority: Int, thread: String, message: String) {
        if (priority < PRIORITY_WARN) return
        val line = "${timeFormat.format(Date(clock()))} ${priorityChar(priority)} ($thread) " +
            LogRedaction.redact(oneLine(message)) + "\n"
        write(line.toByteArray(Charsets.UTF_8), sync = priority >= PRIORITY_ERROR)
    }

    /** A separator line, e.g. the start of a process. */
    @Synchronized
    fun mark(text: String) {
        write("=== ${timeFormat.format(Date(clock()))} ${oneLine(text)}\n".toByteArray(Charsets.UTF_8), sync = false)
    }

    /** Existing files, oldest lines first. */
    fun files(): List<File> = listOf(previous, current).filter { it.isFile }

    @Synchronized
    fun close() {
        closeQuietly()
    }

    private fun write(bytes: ByteArray, sync: Boolean) {
        try {
            var stream = out ?: open()
            if (size > 0 && size + bytes.size > maxBytes) {
                closeQuietly()
                rotate()
                stream = open()
            }
            stream.write(bytes)
            size += bytes.size
            if (sync) stream.fd.sync()
        } catch (e: IOException) {
            failures++
            lastFailure = e.message
            closeQuietly()
        }
    }

    private fun open(): FileOutputStream {
        dir.mkdirs()
        val file = current
        size = if (file.isFile) file.length() else 0L
        return FileOutputStream(file, true).also { out = it }
    }

    private fun rotate() {
        previous.delete()
        current.renameTo(previous)
    }

    private fun closeQuietly() {
        try {
            out?.close()
        } catch (_: IOException) {
            // Nothing to do: the next write opens the file again.
        }
        out = null
    }

    private fun oneLine(text: String): String {
        val flat = text.replace('\n', ' ').replace('\r', ' ')
        return if (flat.length <= MAX_LINE_CHARS) flat else flat.take(MAX_LINE_CHARS) + " […]"
    }

    companion object {
        /** 64 KB per file, two files: a few hundred lines, cheap to keep and to share. */
        const val DEFAULT_MAX_BYTES = 64 * 1024
        const val MAX_LINE_CHARS = 1000

        /** android.util.Log priorities, the values the native logger passes to the Java one. */
        const val PRIORITY_WARN = 5
        const val PRIORITY_ERROR = 6

        private fun priorityChar(priority: Int) = when {
            priority >= PRIORITY_ERROR -> 'E'
            else -> 'W'
        }
    }
}

/** Coarsens what could locate the driver in free text: decimal numbers keep at most two decimals (about 1 km). */
object LogRedaction {
    private val PRECISE = Regex("""(-?\d+\.\d{2})\d+""")

    fun redact(text: String): String = PRECISE.replace(text) { it.groupValues[1] }
}

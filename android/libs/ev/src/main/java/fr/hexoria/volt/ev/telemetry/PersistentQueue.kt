package fr.hexoria.volt.ev.telemetry

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStreamWriter
import java.io.Writer

/**
 * Disk queue of telemetry records (one JSON object per line), split in segment files `seg-<n>.jsonl` so that a sent
 * segment is deleted as a whole. Survives process death and reboots: segments left on disk are sent at the next start.
 * A line cut by a crash in the middle of a write is skipped when read ([readSegment]).
 *
 * Bounded by [maxBytes]: when full, the oldest segments are deleted and counted in [droppedRecords] (oldest data is
 * the least useful during a test; crash records are written last and kept).
 *
 * Thread-safe: the writer thread appends, the upload thread rolls, reads and deletes.
 */
@Suppress("SwallowedException") // Telemetry never breaks the app: I/O failures lose records, counted.
class PersistentQueue(
    private val dir: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val segmentBytes: Long = DEFAULT_SEGMENT_BYTES,
    private val segmentRecords: Int = DEFAULT_SEGMENT_RECORDS,
) {
    private val lock = Any()
    private var writer: Writer? = null
    private var current: File? = null
    private var currentBytes = 0L
    private var currentRecords = 0
    private var nextIndex: Long

    /** Records deleted unsent because the queue was full (since this object was created). */
    var droppedRecords = 0L
        private set

    init {
        dir.mkdirs()
        nextIndex = (segments().maxOfOrNull { indexOf(it) } ?: 0L) + 1
    }

    /** Appends one record. [line] must be a single-line JSON object. */
    fun append(line: String) {
        synchronized(lock) {
            try {
                val w = writer ?: open()
                w.write(line)
                w.write("\n")
                currentBytes += line.length + 1
                currentRecords++
                if (currentBytes >= segmentBytes || currentRecords >= segmentRecords) closeCurrent()
            } catch (e: IOException) {
                // Disk full or folder removed: telemetry never breaks the app, the record is lost.
                droppedRecords++
                closeQuietly()
            }
        }
    }

    /** Pushes buffered records to the file system (records survive a crash after this). */
    fun flush() {
        synchronized(lock) {
            try {
                writer?.flush()
            } catch (e: IOException) {
                closeQuietly()
            }
        }
    }

    /** Closes the segment being written so it can be sent; the next record opens a new one. */
    fun roll() {
        synchronized(lock) { closeCurrent() }
    }

    /** Closed segments, oldest first. */
    fun closedSegments(): List<File> = synchronized(lock) { segments().filter { it != current } }

    fun delete(segment: File) {
        synchronized(lock) { segment.delete() }
    }

    /** Bytes waiting on disk, including the segment being written. */
    fun pendingBytes(): Long = synchronized(lock) { segments().sumOf { it.length() } }

    /** Rewrites what waits, record by record; null deletes a record (a consent level was withdrawn). */
    fun rewrite(change: (String) -> String?) {
        synchronized(lock) {
            closeCurrent()
            for (f in segments()) {
                val kept = readSegment(f).mapNotNull(change)
                val tmp = File(dir, f.name + ".tmp")
                try {
                    if (kept.isNotEmpty()) tmp.writeText(kept.joinToString("\n", postfix = "\n"))
                    if (kept.isEmpty() || !tmp.renameTo(f)) f.delete()
                } catch (e: IOException) {
                    f.delete() // no room to filter it: nothing withdrawn may leave
                    tmp.delete()
                }
            }
        }
    }

    /** Deletes everything (user switched telemetry off or asked for deletion). */
    fun clear() {
        synchronized(lock) {
            closeQuietly()
            segments().forEach { it.delete() }
        }
    }

    private fun open(): Writer {
        trim()
        val f = File(dir, "seg-${nextIndex++}.jsonl")
        val w = OutputStreamWriter(FileOutputStream(f, true), Charsets.UTF_8).buffered(BUFFER)
        current = f
        writer = w
        currentBytes = 0
        currentRecords = 0
        return w
    }

    private fun closeCurrent() {
        val w = writer ?: return
        try {
            w.close()
        } catch (e: IOException) {
            // Already counted when writing failed.
        }
        if (current?.length() == 0L) current?.delete()
        writer = null
        current = null
    }

    private fun closeQuietly() {
        try {
            writer?.close()
        } catch (e: IOException) {
            // Nothing more to do.
        }
        writer = null
        current = null
    }

    private fun trim() {
        val all = segments()
        var total = all.sumOf { it.length() }
        for (f in all) {
            if (total + segmentBytes <= maxBytes) break
            total -= f.length()
            droppedRecords += countLines(f)
            f.delete()
        }
    }

    private fun segments(): List<File> =
        (dir.listFiles { f -> f.name.startsWith("seg-") && f.name.endsWith(".jsonl") }?.toList() ?: emptyList())
            .sortedBy { indexOf(it) }

    companion object {
        const val DEFAULT_MAX_BYTES = 32L * 1024 * 1024
        const val DEFAULT_SEGMENT_BYTES = 256L * 1024
        const val DEFAULT_SEGMENT_RECORDS = 2_000
        private const val BUFFER = 16 * 1024

        private fun indexOf(f: File): Long = f.name.removePrefix("seg-").removeSuffix(".jsonl").toLongOrNull() ?: 0L

        private fun countLines(f: File): Long = try {
            f.useLines { it.count().toLong() }
        } catch (e: IOException) {
            0L
        }

        /** Complete records of a segment; a last line cut by a crash is skipped. */
        fun readSegment(f: File): List<String> = try {
            f.readLines(Charsets.UTF_8).filter { it.startsWith("{") && it.endsWith("}") }
        } catch (e: IOException) {
            emptyList()
        }
    }
}

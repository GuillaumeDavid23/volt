package fr.hexoria.volt.app.obd

import android.content.Context
import fr.hexoria.volt.ev.obd.ObdLog
import fr.hexoria.volt.ev.obd.ObdLogEntry
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Full OBD2 diagnostic journal on disk (one `.tsv` file per day in `files/obd`): every command sent, raw answer,
 * decoded value, error and link event with its absolute time ([ObdLog.line], anonymised). Unlike the in-memory
 * journal it keeps a whole road test. Writes happen on its own thread; files older than [KEEP_DAYS] or beyond
 * [MAX_BYTES] in total are deleted, oldest first, at start and every [PRUNE_EVERY] lines during a long session; a
 * single day never grows past [MAX_BYTES].
 */
class ObdDiagnosticJournal(context: Context) {
    private val dir = File(context.filesDir, "obd").apply { mkdirs() }
    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "volt-obd-diag").apply { isDaemon = true } }
    private var linesSincePrune = 0 // writer thread only

    init {
        writer.execute { prune() }
    }

    /** Called under the journal's lock: only queues the line. */
    fun append(entry: ObdLogEntry) {
        val line = ObdLog.line(entry)
        writer.execute {
            runCatching {
                if (++linesSincePrune >= PRUNE_EVERY) {
                    linesSincePrune = 0
                    prune()
                }
                val file = File(dir, "voltnav-obd-diag-${dayFormat.format(Date(entry.timestampMs))}.tsv")
                if (!file.exists()) file.writeText(ObdLog.LINE_HEADER + "\n")
                if (file.length() < MAX_BYTES) file.appendText(line + "\n")
            }
        }
    }

    fun files(): List<File> = dir.listFiles { f -> f.name.endsWith(".tsv") }.orEmpty().sortedBy { it.name }

    fun clear() = writer.execute { files().forEach { it.delete() } }

    private fun prune() {
        val limit = System.currentTimeMillis() - KEEP_DAYS * DAY_MS
        var files = files()
        files.filter { it.lastModified() < limit }.forEach { it.delete() }
        files = files()
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= MAX_BYTES) break
            total -= f.length()
            f.delete()
        }
    }

    private companion object {
        const val KEEP_DAYS = 14L
        const val DAY_MS = 24 * 60 * 60 * 1000L
        const val MAX_BYTES = 50L * 1024 * 1024
        const val PRUNE_EVERY = 2_000
    }
}

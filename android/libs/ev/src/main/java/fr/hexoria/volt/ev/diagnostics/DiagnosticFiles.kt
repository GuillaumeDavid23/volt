package fr.hexoria.volt.ev.diagnostics

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Names and handling of the files in files/diagnostics/ (Alpha 4 native crash, see
 * docs/volt/reviews/ALPHA4_GLOBAL_REVIEW.md §1 bis): exit records, tombstones, the native log ring and the
 * breadcrumbs, and the zip the driver shares from Settings > Privacy > Diagnostic.
 */
object DiagnosticFiles {
    const val NATIVE_LOG = "native-last"
    const val NATIVE_PREV = "native-prev"
    const val BREADCRUMBS = "breadcrumbs.log"
    const val BREADCRUMBS_PREV = "breadcrumbs-prev.log"

    /** Files written next to an exit record `<stem>.txt`, deleted with it. */
    val COMPANIONS = listOf(".tombstone.pb", ".native.log", ".breadcrumbs.log")

    /**
     * At process start, before anything logs: the files of the previous process become `*-prev*`, so that the exit
     * history (read on a background thread) can attach them to that process's exit record.
     */
    fun startSession(dir: File) {
        move(File(dir, "$NATIVE_LOG.log"), File(dir, "$NATIVE_PREV.log"))
        move(File(dir, "$NATIVE_LOG.1.log"), File(dir, "$NATIVE_PREV.1.log"))
        move(File(dir, BREADCRUMBS), File(dir, BREADCRUMBS_PREV))
    }

    /** `pid: N` from the first lines of a breadcrumbs file, or null. */
    fun pidOf(text: String): Int? =
        text.lineSequence().take(HEADER_LINES).firstNotNullOfOrNull { PID.matchEntire(it.trim()) }
            ?.groupValues?.get(1)?.toIntOrNull()

    /**
     * Copies the previous process's breadcrumbs and native log next to the exit record [stem] when that exit is the
     * previous process ([pid] matches the breadcrumbs header). Returns the names written.
     */
    fun attachPrevious(dir: File, stem: String, pid: Int): List<String> {
        val crumbs = File(dir, BREADCRUMBS_PREV)
        if (pid == 0 || !crumbs.isFile || pidOf(crumbs.readText()) != pid) return emptyList()
        val written = mutableListOf<String>()
        crumbs.copyTo(File(dir, "$stem.breadcrumbs.log"), overwrite = true)
        written += "$stem.breadcrumbs.log"
        val logs = listOf(File(dir, "$NATIVE_PREV.1.log"), File(dir, "$NATIVE_PREV.log")).filter { it.isFile }
        if (logs.isNotEmpty()) {
            File(dir, "$stem.native.log").outputStream().use { out ->
                logs.forEach { f -> f.inputStream().use { it.copyTo(out) } }
            }
            written += "$stem.native.log"
        }
        return written
    }

    /** Companion files of the exit records [deletedRecords] (names of `.txt` files). */
    fun companionsOf(deletedRecords: List<String>): List<String> =
        deletedRecords.flatMap { name -> COMPANIONS.map { name.removeSuffix(".txt") + it } }

    /** One summary line per incident file, grouped by what it means. */
    fun summary(records: Map<String, String>, otherFiles: List<String>, header: String): String = buildString {
        append(header.trimEnd()).append("\n\n")
        val exits = records.filterKeys { it.startsWith("exit-") }.mapNotNull { (name, text) -> parse(name, text) }
        val javaCrashes = records.keys.filter { it.startsWith("java-crash-") }.sorted()
        val names = (records.keys + otherFiles).toSet()
        for (kind in ExitKind.entries) {
            val list = exits.filter { it.kind == kind }.sortedBy { it.name }
            if (kind == ExitKind.CRASH) {
                append("${kind.label.uppercase(Locale.ROOT)}: ${list.size + javaCrashes.size}\n")
                for (e in list) append("  ").append(describe(e, names)).append('\n')
                for (j in javaCrashes) append("  ").append(j.removeSuffix(".txt")).append(" Java uncaught exception\n")
            } else if (list.isNotEmpty()) {
                append("${kind.label}: ${list.size}\n")
                for (e in list) append("  ").append(describe(e, names)).append('\n')
            }
        }
        append("\nnative log of the running process: ")
        append(if ("$NATIVE_LOG.log" in names) "$NATIVE_LOG.log" else "none").append('\n')
        append("\nfiles:\n")
        for (n in names.sorted()) append("  ").append(n).append('\n')
        append("\nA .tombstone.pb is symbolised with the native symbols of the same build, see docs/volt/BUILD.md.\n")
    }

    /** Writes [files] and a SUMMARY.txt into the zip [out]. */
    fun zip(files: List<File>, summary: String, out: File) {
        out.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(out)).use { zip ->
            zip.putNextEntry(ZipEntry("SUMMARY.txt"))
            zip.write(summary.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            for (f in files.filter { it.isFile }) {
                zip.putNextEntry(ZipEntry(f.name))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    fun zipName(nowMs: Long): String = "voltnav-diagnostics-${utc("yyyyMMdd-HHmmss").format(Date(nowMs))}.zip"

    fun iso(ms: Long): String = utc("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").format(Date(ms))

    private data class Exit(
        val name: String,
        val reason: String,
        val kind: ExitKind,
        val status: String,
        val importance: String,
    )

    private fun parse(name: String, text: String): Exit? {
        val fields = text.lineSequence().takeWhile { !it.startsWith("--- ") }.mapNotNull { line ->
            val i = line.indexOf(": ")
            if (i < 0) null else line.substring(0, i) to line.substring(i + 2)
        }.toMap()
        val code = REASON.find(fields["reason"].orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return Exit(
            name = name.removeSuffix(".txt"),
            reason = ExitRecords.reasonName(code),
            kind = ExitRecords.kind(code),
            status = fields["status"].orEmpty(),
            importance = fields["importance"].orEmpty().substringAfter("(", "").removeSuffix(")"),
        )
    }

    private fun describe(e: Exit, names: Set<String>): String = buildString {
        append(e.name).append(" status ").append(e.status)
        if (e.importance.isNotEmpty()) append(", ").append(e.importance)
        val extras = COMPANIONS.filter { "${e.name}$it" in names }
        if (extras.isNotEmpty()) append(" [+").append(extras.joinToString(" ") { it.removePrefix(".") }).append(']')
    }

    private fun move(from: File, to: File) {
        to.delete()
        if (from.isFile && !from.renameTo(to)) {
            try {
                from.copyTo(to, overwrite = true)
                from.delete()
            } catch (_: IOException) {
                // Keep going: a missing previous log only loses the attachment.
            }
        }
    }

    private const val HEADER_LINES = 5
    private val PID = Regex("""pid: (\d+)""")
    private val REASON = Regex("""\((\d+)\)""")

    private fun utc(pattern: String) =
        SimpleDateFormat(pattern, Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
}

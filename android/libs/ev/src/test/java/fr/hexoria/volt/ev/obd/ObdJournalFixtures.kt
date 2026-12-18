package fr.hexoria.volt.ev.obd

import java.io.File

/**
 * Reads real OBD2 journals put in test resources (`src/test/resources/obd/`), in both formats VoltNav writes: the
 * lab export ([ObdLog.export], times relative to the first line) and the on-disk diagnostic journal ([ObdLog.line],
 * UTC time and epoch ms). Dropping another export in the folder adds it to every test that uses [all].
 */
object ObdJournalFixtures {
    /** One journal: its header lines (without "# ") and its entries. */
    data class Journal(val name: String, val header: List<String>, val entries: List<ObdLogEntry>) {
        /** Profile named in the header ("# profile peugeot-e208-2020"), or the e-208 2020 of the first exports. */
        val profile: ObdVehicleProfile
            get() = header.firstOrNull { it.startsWith("profile ") }?.removePrefix("profile ")?.trim()
                ?.let(ObdProfiles::byId) ?: ObdProfiles.PEUGEOT_E208_2020

        val exchanges: List<ObdLogEntry> get() = entries.filter { it.kind == ObdLogEntry.Kind.EXCHANGE }
    }

    fun all(): List<Journal> {
        val dir = File(requireNotNull(javaClass.classLoader?.getResource(DIR)) { DIR }.toURI())
        return dir.listFiles { f -> f.isFile && (f.name.endsWith(".txt") || f.name.endsWith(".tsv")) }
            .orEmpty().sortedBy { it.name }.map { parse(it.name, it.readText()) }
    }

    fun parse(name: String, text: String): Journal {
        val header = mutableListOf<String>()
        val entries = mutableListOf<ObdLogEntry>()
        val lines = text.lines().filter { it.isNotBlank() }
        lines.filter { it.startsWith("#") }.forEach { header += it.removePrefix("#").trim() }
        // "time_utc…" is the column header of the on-disk journal.
        for (line in lines.filterNot { it.startsWith("#") || it.startsWith("time_utc") }) {
            val f = line.split('\t')
            val absolute = f.size >= ABSOLUTE_FIELDS && f[0].endsWith("Z")
            val (at, rest) = if (absolute) {
                f[1].toLong() to f.drop(2)
            } else {
                (f[0].toDouble() * MS_PER_S).toLong() to f.drop(1)
            }
            val kind = runCatching { ObdLogEntry.Kind.valueOf(rest[0]) }.getOrNull() ?: continue
            entries += ObdLogEntry(
                at,
                kind,
                rest.getOrNull(1)?.takeIf { it.isNotEmpty() },
                rest.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let(::unescape),
                rest.getOrNull(3)?.takeIf { it.isNotEmpty() },
            )
        }
        return Journal(name, header, entries)
    }

    private fun unescape(s: String) = s.replace("\\r", "\r").replace("\\n", "\n")

    private const val DIR = "obd"
    private const val ABSOLUTE_FIELDS = 6
    private const val MS_PER_S = 1000.0
}

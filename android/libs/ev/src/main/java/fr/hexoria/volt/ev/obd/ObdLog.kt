package fr.hexoria.volt.ev.obd

import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** One line of the diagnostic journal: an exchange with the adapter or an event of the link. */
data class ObdLogEntry(
    val timestampMs: Long,
    val kind: Kind,
    val command: String?,
    val raw: String?,
    val detail: String?,
) {
    enum class Kind { EXCHANGE, EVENT, ERROR }
}

/**
 * Bounded, thread-safe journal of what VoltNav sent and received, kept in memory; the OBD lab exports it on request.
 * [export] anonymises it so it can be shared to fix a decoding. [sink] also receives every entry, so the app can keep
 * a whole trip on disk ([line]).
 */
class ObdLog(private val capacity: Int = DEFAULT_CAPACITY, private val clock: () -> Long = System::currentTimeMillis) {
    private val entries = ArrayDeque<ObdLogEntry>()

    /** Receives every entry as it is added, under the journal's lock: hand it over, do not block. */
    @Volatile
    var sink: ((ObdLogEntry) -> Unit)? = null

    @Synchronized
    fun exchange(command: String, raw: String, detail: String?) =
        add(ObdLogEntry(clock(), ObdLogEntry.Kind.EXCHANGE, command, raw, detail))

    @Synchronized
    fun event(detail: String) = add(ObdLogEntry(clock(), ObdLogEntry.Kind.EVENT, null, null, detail))

    @Synchronized
    fun error(detail: String, command: String? = null) =
        add(ObdLogEntry(clock(), ObdLogEntry.Kind.ERROR, command, null, detail))

    @Synchronized
    fun snapshot(): List<ObdLogEntry> = entries.toList()

    @Synchronized
    fun clear() = entries.clear()

    private fun add(entry: ObdLogEntry) {
        if (entries.size >= capacity) entries.removeFirst()
        entries.addLast(entry)
        sink?.let { runCatching { it(entry) } }
    }

    /**
     * Plain-text journal with times relative to the first entry, Bluetooth addresses and anything shaped like a VIN
     * masked. VoltNav never asks for the VIN (service 09 PID 02), but an adapter could echo one.
     *
     * @param header free lines (app version, profile, adapter model), anonymised too.
     */
    fun export(header: List<String>): String {
        val list = snapshot()
        val t0 = list.firstOrNull()?.timestampMs ?: 0L
        val sb = StringBuilder()
        sb.append("# VoltNav OBD2 diagnostic log (anonymised)\n")
        header.forEach { sb.append("# ").append(anonymise(it)).append('\n') }
        ObdJournalSummary.of(list).lines().forEach { sb.append("# summary ").append(it).append('\n') }
        sb.append("# t(s)\tkind\tcommand\tresponse\tdetail\n")
        list.forEach { e ->
            sb.append(String.format(Locale.ROOT, "%.3f", (e.timestampMs - t0) / 1000.0)).append('\t')
            sb.append(e.kind.name).append('\t')
            sb.append(e.command.orEmpty()).append('\t')
            sb.append(anonymise(e.raw.orEmpty().replace("\r", "\\r").replace("\n", "\\n"))).append('\t')
            sb.append(anonymise(e.detail.orEmpty())).append('\n')
        }
        return sb.toString()
    }

    companion object {
        const val DEFAULT_CAPACITY = 2000
        private val MAC = Regex("(?i)\\b[0-9A-F]{2}([:-])(?:[0-9A-F]{2}\\1){4}[0-9A-F]{2}\\b")
        private val VIN = Regex("\\b[A-HJ-NPR-Z][A-HJ-NPR-Z0-9]{16}\\b")

        /** Column names of [line]. */
        const val LINE_HEADER = "time_utc\tepoch_ms\tkind\tcommand\tresponse\tdetail"

        /**
         * One anonymised, tab-separated line with the absolute time: UTC date, epoch milliseconds, kind, command sent
         * (AT commands included, so the selected header is known), raw answer and decoding or error.
         */
        @JvmStatic
        fun line(e: ObdLogEntry): String {
            val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT)
                .apply { timeZone = TimeZone.getTimeZone("UTC") }
                .format(Date(e.timestampMs))
            fun clean(s: String?) = anonymise(s.orEmpty().replace("\r", "\\r").replace("\n", "\\n").replace('\t', ' '))
            return listOf(iso, e.timestampMs.toString(), e.kind.name, clean(e.command), clean(e.raw), clean(e.detail))
                .joinToString("\t")
        }

        @JvmStatic
        fun anonymise(text: String): String = text.replace(MAC, "XX:XX:XX:XX:XX:XX").replace(VIN, "<VIN>")

        /** Bluetooth address shortened for the screen: last two bytes only. */
        @JvmStatic
        fun shortAddress(address: String): String = "…" + address.takeLast(5)
    }
}

/** Human-readable dump of [bytes] for the log ("62 D4 10 6E 3D"). */
internal fun hexString(bytes: IntArray): String = bytes.joinToString(" ") { String.format(Locale.ROOT, "%02X", it) }

/**
 * Counts over a journal, written at the top of every export so a shared file says at a glance what happened: exchanges,
 * values decoded or rejected per signal, adapter commands answered "?", errors by kind and link losses by
 * classification ([LinkEvent]). Works on any journal, also one read back from a file.
 */
data class ObdJournalSummary(
    val exchanges: Int,
    val decoded: Map<String, Int>,
    val invalid: Map<String, Int>,
    val unknownCommands: Map<String, Int>,
    val errors: Map<String, Int>,
    val linkLosses: Map<LinkLossKind, Int>,
    val linkLossesWhileMoving: Int,
    val stops: Int,
    val dormancies: Int,
) {
    fun lines(): List<String> = listOf(
        "exchanges $exchanges",
        "decoded " + counts(decoded),
        "invalid " + counts(invalid),
        "unknown_commands " + counts(unknownCommands),
        "errors " + counts(errors),
        "link_losses normal=${linkLosses[LinkLossKind.NORMAL] ?: 0}" +
            " abnormal=${linkLosses[LinkLossKind.ABNORMAL] ?: 0}" +
            " abnormal_while_moving=$linkLossesWhileMoving stops=$stops dormancy=$dormancies",
    )

    private fun counts(m: Map<String, Int>) =
        if (m.isEmpty()) "-" else m.entries.sortedBy { it.key }.joinToString(" ") { "${it.key}=${it.value}" }

    companion object {
        private val VALUE = Regex("([A-Z_]+)=(INVALID\\(|-?[0-9])")

        @JvmStatic
        fun of(entries: List<ObdLogEntry>): ObdJournalSummary {
            val decoded = mutableMapOf<String, Int>()
            val invalid = mutableMapOf<String, Int>()
            val unknown = mutableMapOf<String, Int>()
            val errors = mutableMapOf<String, Int>()
            val losses = mutableMapOf<LinkLossKind, Int>()
            var moving = 0
            var stops = 0
            var dormancies = 0
            var exchanges = 0
            for (e in entries) {
                val detail = e.detail.orEmpty()
                when (e.kind) {
                    ObdLogEntry.Kind.EXCHANGE -> {
                        exchanges++
                        if (Elm327.classify(e.raw.orEmpty()) == ResponseKind.UNKNOWN_COMMAND) {
                            unknown.merge(e.command.orEmpty(), 1, Int::plus)
                        }
                        VALUE.findAll(detail).forEach { m ->
                            val target = if (m.groupValues[2].startsWith("INVALID")) invalid else decoded
                            target.merge(m.groupValues[1], 1, Int::plus)
                        }
                    }

                    ObdLogEntry.Kind.ERROR -> errors.merge(errorKind(detail), 1, Int::plus)

                    ObdLogEntry.Kind.EVENT -> {
                        LinkQuality.parse(e.timestampMs, detail)?.let {
                            losses.merge(it.kind, 1, Int::plus)
                            if (it.kind == LinkLossKind.ABNORMAL && it.moving) moving++
                        }
                        if (detail == "stop") stops++
                        if (detail.startsWith("polling stopped (VEHICLE_ASLEEP)")) dormancies++
                    }
                }
            }
            return ObdJournalSummary(exchanges, decoded, invalid, unknown, errors, losses, moving, stops, dormancies)
        }

        /** First words of an error ("link lost", "timeout", "BLE scan failed"…), without the variable part. */
        private fun errorKind(detail: String): String =
            detail.substringBefore(':').trim().replace(' ', '_').ifEmpty { "error" }
    }
}

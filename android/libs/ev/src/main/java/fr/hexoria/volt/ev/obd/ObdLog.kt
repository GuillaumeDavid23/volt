package fr.hexoria.volt.ev.obd

import java.util.ArrayDeque
import java.util.Locale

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
 * Bounded, thread-safe journal of what VoltNav sent and received. Kept in memory only; the OBD lab exports it on
 * request. [export] anonymises it so it can be shared to fix a decoding.
 */
class ObdLog(private val capacity: Int = DEFAULT_CAPACITY, private val clock: () -> Long = System::currentTimeMillis) {
    private val entries = ArrayDeque<ObdLogEntry>()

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

        @JvmStatic
        fun anonymise(text: String): String = text.replace(MAC, "XX:XX:XX:XX:XX:XX").replace(VIN, "<VIN>")

        /** Bluetooth address shortened for the screen: last two bytes only. */
        @JvmStatic
        fun shortAddress(address: String): String = "…" + address.takeLast(5)
    }
}

/** Human-readable dump of [bytes] for the log ("62 D4 10 6E 3D"). */
internal fun hexString(bytes: IntArray): String = bytes.joinToString(" ") { String.format(Locale.ROOT, "%02X", it) }

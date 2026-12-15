package fr.hexoria.volt.ev.obd

/**
 * ELM327 helpers: a read-only command guard and a response parser.
 * Nothing here talks to Bluetooth; see [ObdTransport].
 */
object Elm327 {
    /**
     * Only these UDS/OBD services may ever reach the car: 0x01 (current data), 0x09 (vehicle info),
     * 0x22 (read data by identifier). Everything else (0x10 session, 0x11 reset, 0x14 clear DTC, 0x2E write,
     * 0x2F actuate, 0x31 routine, 0x3E tester present, 0x27 security...) is refused.
     */
    private val ALLOWED_SERVICES = setOf("01", "09", "22")

    /** Adapter-local AT commands we use. They configure the adapter and send nothing to the car. */
    private val ALLOWED_AT = Regex(
        "^AT(Z|WS|E0|L0|S0|H1|H0|CAF1|SP6|AT1|DPN|RV|I|ST[0-9A-F]{2}|SH[0-9A-F]{3}|CRA[0-9A-F]{3}|" +
            "FCSH[0-9A-F]{3}|FCSD[0-9A-F]{2,6}|FCSM1)$",
    )

    fun isAllowed(command: String): Boolean {
        val cmd = command.replace(" ", "").uppercase()
        if (cmd.startsWith("AT")) return ALLOWED_AT.matches(cmd)
        if (!cmd.matches(Regex("^[0-9A-F]+$")) || cmd.length < 4) return false
        return cmd.substring(0, 2) in ALLOWED_SERVICES
    }

    /** Throws if [command] is not a whitelisted read command. Call before every write to the adapter. */
    fun requireAllowed(command: String) {
        require(isAllowed(command)) { "Refused non read-only OBD command: $command" }
    }

    /**
     * Extract the UDS payload from an ELM327 answer (headers on, spaces off, CAN auto-formatting on).
     * Handles single frame ("6940562D4106E3D") and ISO-TP multi-frame lines.
     *
     * @return payload bytes starting at the positive response SID (e.g. 0x62), or null on NO DATA / negative / garbage.
     */
    fun parsePayload(raw: String, expectedRxHeader: String): ByteArray? {
        val lines = raw.uppercase()
            .split('\r', '\n')
            .map { it.replace(" ", "").trim('>') }
            .filter { it.isNotEmpty() }
            .filter { it.startsWith(expectedRxHeader.uppercase()) }
            .map { it.substring(expectedRxHeader.length) }
        if (lines.isEmpty()) return null
        val first = lines.first()
        if (first.length < 2) return null
        val pci = first.substring(0, 2).toInt(16)
        val data = when (pci shr 4) {
            // single frame: low nibble = length
            0 -> hex(first.substring(2)).take(pci and 0x0F)

            1 -> { // first frame: 12-bit length, then consecutive frames 0x21, 0x22...
                val total = ((pci and 0x0F) shl 8) or first.substring(2, 4).toInt(16)
                val bytes = hex(first.substring(4)).toMutableList()
                lines.drop(1).forEach { bytes += hex(it.substring(2)) }
                if (bytes.size < total) return null
                bytes.take(total)
            }

            else -> return null
        }
        if (data.isEmpty() || data[0] == NEGATIVE_RESPONSE) return null
        return data.toByteArray()
    }

    private fun hex(s: String): List<Byte> {
        if (s.length % 2 != 0 || !s.matches(Regex("^[0-9A-F]*$"))) return emptyList()
        return s.chunked(2).map { it.toInt(16).toByte() }
    }

    private const val NEGATIVE_RESPONSE: Byte = 0x7F
}

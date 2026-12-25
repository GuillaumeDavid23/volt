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
            // « Response pending » comes before the real answer (ISO 14229-1, code 0x78).
            .filterNot { PENDING_FRAME.matches(it) }
        if (lines.isEmpty()) return null
        // A line can be cut anywhere, or end with an error of the adapter ("<DATA ERROR"): no answer then.
        val first = lines.first()
        val pci = byteAt(first, 0) ?: return null
        val data = when (pci shr 4) {
            // single frame: low nibble = length
            0 -> hex(first.substring(2)).take(pci and 0x0F)

            1 -> { // first frame: 12-bit length, then consecutive frames 0x21, 0x22...
                val total = ((pci and 0x0F) shl 8) or (byteAt(first, 2) ?: return null)
                val bytes = hex(first.drop(4)).toMutableList()
                lines.drop(1).forEachIndexed { i, line ->
                    // Numbered 1 to 15 then 0 (ISO 15765-2): a frame lost, repeated or left by another answer.
                    if (byteAt(line, 0) != CONSECUTIVE + ((i + 1) and 0x0F)) return null
                    bytes += hex(line.drop(2))
                }
                if (bytes.size < total) return null
                bytes.take(total)
            }

            else -> return null
        }
        if (data.isEmpty() || data[0] == NEGATIVE_RESPONSE) return null
        return data.toByteArray()
    }

    /**
     * Classifies a raw adapter answer so the log and the poller can tell "car asleep" from "adapter confused".
     * [parsePayload] still decides whether the bytes are usable.
     */
    fun classify(raw: String): ResponseKind {
        val text = raw.uppercase().replace(">", "").trim()
        return when {
            text.isEmpty() -> ResponseKind.EMPTY

            text.contains("NO DATA") -> ResponseKind.NO_DATA

            text.contains("UNABLE TO CONNECT") || text.contains("CAN ERROR") || text.contains("BUS ") ->
                ResponseKind.BUS_ERROR

            text.contains("STOPPED") || text.contains("BUFFER FULL") -> ResponseKind.INTERRUPTED

            text == "?" -> ResponseKind.UNKNOWN_COMMAND

            text.endsWith("OK") || text.startsWith("ELM") -> ResponseKind.OK

            NEGATIVE_LINE.containsMatchIn(text.replace(" ", "")) -> ResponseKind.NEGATIVE

            else -> ResponseKind.DATA
        }
    }

    /** UDS negative response code (0x7F SID NRC) found in [raw], or null. 0x31 = request out of range. */
    fun negativeResponseCode(raw: String): Int? =
        NEGATIVE_LINE.find(raw.uppercase().replace(" ", ""))?.groupValues?.get(1)?.toInt(16)

    private val NEGATIVE_LINE = Regex("[0-9A-F]{3}0[0-9A-F]7F[0-9A-F]{2}([0-9A-F]{2})")

    /**
     * True when [raw] repeats [command]: VoltNav turns the echo off at start, so the adapter restarted by itself (low
     * voltage) and lost its settings, headers included. Its next answers would be those of another protocol.
     */
    fun wasReset(command: String, raw: String): Boolean =
        raw.split('\r', '\n').any { it.replace(" ", "").equals(command, ignoreCase = true) }

    /** The byte written at [index] of [s], or null when it is cut or not hexadecimal. */
    private fun byteAt(s: String, index: Int): Int? =
        hex(s.drop(index).take(2)).firstOrNull()?.let { it.toInt() and 0xFF }

    private fun hex(s: String): List<Byte> {
        if (s.length % 2 != 0 || !s.matches(Regex("^[0-9A-F]*$"))) return emptyList()
        return s.chunked(2).map { it.toInt(16).toByte() }
    }

    private val PENDING_FRAME = Regex("0[0-9A-F]7F[0-9A-F]{2}78[0-9A-F]*")
    private const val NEGATIVE_RESPONSE: Byte = 0x7F
    private const val CONSECUTIVE = 0x20

    /** Negative response code: the ECU needs more time, its answer follows. */
    const val NRC_PENDING = 0x78
}

/** Coarse class of an ELM327 answer, see [Elm327.classify]. */
enum class ResponseKind {
    /** Hex lines, maybe a usable answer. */
    DATA,

    /** Adapter acknowledged an AT command. */
    OK,

    /** The ECU did not answer: car off or asleep, or the DID is not supported. */
    NO_DATA,

    /** The ECU refused the request (UDS 0x7F). */
    NEGATIVE,

    /** No CAN traffic or wrong protocol: car off, wrong pins, or adapter not on the bus. */
    BUS_ERROR,

    /** The adapter stopped mid-answer (new command sent too early, buffer overflow). */
    INTERRUPTED,

    /** The adapter did not understand the command. */
    UNKNOWN_COMMAND,

    /** Nothing before the prompt. */
    EMPTY,
}

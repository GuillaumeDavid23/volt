package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.DataOrigin
import java.io.IOException

/** Byte link to an ELM327 adapter (Bluetooth Classic SPP, BLE GATT, or the simulator). Blocking calls. */
interface ObdTransport {
    /** Short adapter description for the log, without its address. */
    val description: String get() = this::class.simpleName.orEmpty()

    /**
     * The physical adapter this transport reaches (its Bluetooth address), or null for a private one (simulator):
     * every source of the process using the same key takes turns on it ([ObdLinks]).
     */
    val linkKey: String? get() = null

    /**
     * Opens the link. A [close] from another thread must abort a pending [open] promptly (it then throws), and never
     * leave a link open behind it.
     *
     * @throws IOException when the link cannot be opened.
     */
    fun open()

    /**
     * Send one command and return the raw text up to the '>' prompt. Implementations drop any late bytes left from
     * an earlier command before sending.
     *
     * @throws ObdTimeoutException when no prompt arrives in time, [IOException] on link loss.
     */
    fun exchange(command: String, timeoutMs: Long): String

    /**
     * Resynchronises after a timeout or an interrupted command: discards whatever the adapter still sends (a late
     * answer, the end of a fragment) for up to [maxMs], so it cannot be read as the answer to the next command.
     */
    fun drain(maxMs: Long) = Unit

    fun close()
}

/** The adapter did not answer in time. The link may still be usable. */
class ObdTimeoutException(message: String) : IOException(message)

/** The provider itself gave up the link for [reason] (too many failures, permission withdrawn). */
class ObdLinkLossException(val reason: LinkLossReason, message: String, cause: Throwable? = null) :
    IOException(message, cause)

/** One decoded value, with everything the UI needs to present it honestly. */
data class ObdReading(
    val signal: Signal,
    val value: Double,
    val timestampMs: Long,
    val confidence: PidConfidence,
    val origin: DataOrigin,
    val requestId: String,
)

/** Counters shown in the OBD lab. */
data class ObdStats(
    val exchanges: Int = 0,
    val validAnswers: Int = 0,
    val noData: Int = 0,
    val invalidAnswers: Int = 0,
    val timeouts: Int = 0,
    val reconnections: Int = 0,
    val adapterVersion: String? = null,
    val adapterVoltage: String? = null,
    val lastError: String? = null,
    val lastValidMs: Long? = null,
    val linkUpSinceMs: Long? = null,
)

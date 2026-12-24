package fr.hexoria.volt.ev.obd

import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock

/**
 * Why an attempt to reach the adapter failed. The Android Bluetooth stack reports most failures with one generic
 * message, so [classify] is a best guess from the text; the transports throw [ObdConnectException] with an exact cause
 * whenever they know it (Bluetooth off, not paired, permission, watchdog).
 */
enum class ObdFailureCause {
    /** Bluetooth is switched off on the phone. */
    BLUETOOTH_OFF,

    /** Nearby-devices (BLUETOOTH_CONNECT) permission missing or withdrawn. */
    PERMISSION,

    /** The adapter is no longer paired with the phone (Classic only: VoltNav never pairs or unpairs by itself). */
    NOT_PAIRED,

    /** The connection attempt hung and was cut by VoltNav's watchdog. */
    CONNECT_TIMEOUT,

    /** The adapter or the phone refused the connection (often: another app or device holds the adapter). */
    REFUSED,

    /** No answer from the adapter at all: asleep (car off, adapter power saving), unplugged or out of range. */
    UNREACHABLE,

    /** The Bluetooth link opened but the adapter answers no AT command. */
    ADAPTER_SILENT,

    /** An open link dropped while reading. */
    LINK_DROPPED,

    UNKNOWN,
    ;

    companion object {
        /** Best guess from an exception thrown while opening the link. */
        @JvmStatic
        fun classify(e: Throwable): ObdFailureCause = when {
            e is ObdConnectException -> e.failure
            e is SecurityException -> PERMISSION
            e is ObdLinkLossException && e.reason == LinkLossReason.PERMISSION -> PERMISSION
            e is ObdTimeoutException -> ADAPTER_SILENT
            else -> fromMessage((e.message ?: "").lowercase(Locale.ROOT))
        }

        private fun fromMessage(m: String): ObdFailureCause =
            MESSAGE_HINTS.firstOrNull { (_, words) -> words.any { it in m } }?.first ?: UNKNOWN

        // "read failed, socket might closed or timeout, read ret: -1" is what Android throws when the adapter does
        // not answer the page (asleep, out of range, powered off), as do "host is down" and SDP failures.
        private val MESSAGE_HINTS = listOf(
            BLUETOOTH_OFF to listOf("bluetooth is off", "adapter is off", "not enabled"),
            PERMISSION to listOf("permission"),
            REFUSED to listOf("refused", "busy", "in use"),
            UNREACHABLE to listOf(
                "read failed",
                "host is down",
                "timeout",
                "timed out",
                "service discovery",
                "page",
                "unreachable",
            ),
        )
    }
}

/** A connection attempt failed for a known [failure]. */
class ObdConnectException(val failure: ObdFailureCause, message: String) : IOException(message)

/** The last failure seen by a source, for the UI and the diagnostic journal. */
data class ObdFailure(val cause: ObdFailureCause, val atMs: Long, val attempt: Int, val detail: String?)

/**
 * What the driver is told about the adapter, in plain words ([ObdVehicleDataProvider.linkState]).
 * Each value maps to one sentence in the app; none of them asks the driver to unpair.
 */
enum class ObdLinkState {
    /** The source is stopped (app in the background without navigation or Android Auto). */
    PAUSED,

    CONNECTING,

    /** The car answers: live values. */
    CONNECTED,

    /** The adapter answers, the car does not (switched off or asleep). Polling stops soon after to spare the 12 V. */
    VEHICLE_SILENT,

    /** Polling stopped because the car stayed silent: resumes when driving, navigation or the app restarts it. */
    VEHICLE_ASLEEP,

    /** Waiting before the next attempt, after a failure shown by [ObdVehicleDataProvider.lastFailure]. */
    RETRYING,

    /** No attempt until the next trigger: the adapter could not be reached several times without driving. */
    ADAPTER_ASLEEP,
    BLUETOOTH_OFF,
    PERMISSION_MISSING,
    NOT_PAIRED,
    CONNECT_TIMEOUT,
    REFUSED,
    ADAPTER_SILENT,
}

/**
 * Timings of the adapter link. Retries follow [retryDelaysMs] then stay at its last value; a hung connection attempt
 * is cut after [openTimeoutMs]. Injectable so tests run in milliseconds.
 */
data class ObdLinkTiming(
    val retryDelaysMs: List<Long> = DEFAULT_RETRY_DELAYS_MS,
    val openTimeoutMs: Long = DEFAULT_OPEN_TIMEOUT_MS,
    /** Longest wait for the previous worker of the same adapter to release it before connecting anyway. */
    val handoverTimeoutMs: Long = DEFAULT_HANDOVER_TIMEOUT_MS,
) {
    fun retryDelay(failuresInARow: Int): Long = retryDelaysMs[(failuresInARow - 1).coerceIn(0, retryDelaysMs.lastIndex)]

    companion object {
        /** 2, 5, 10, 20 then every 30 s (the driver's request of 19/12; to adjust after the S26 measurements). */
        @JvmField
        val DEFAULT_RETRY_DELAYS_MS = listOf(2_000L, 5_000L, 10_000L, 20_000L, 30_000L)

        /** Android gives up a page after about 5 s; some stacks hang far longer on a sleeping adapter. */
        const val DEFAULT_OPEN_TIMEOUT_MS = 12_000L
        const val DEFAULT_HANDOVER_TIMEOUT_MS = 15_000L
    }
}

/**
 * One lock per adapter for the whole process, so two VoltNav components (an old source being replaced, a new one, the
 * lab) never hold or open two links to the same adapter at once: an ELM327 accepts a single RFCOMM channel, and a
 * second attempt while the first is still open or pending is refused or leaves the adapter stuck.
 */
object ObdLinks {
    private val locks = ConcurrentHashMap<String, ReentrantLock>()
    private val open = ConcurrentHashMap<String, Int>()

    @JvmStatic
    fun lockFor(key: String): ReentrantLock = locks.getOrPut(key.uppercase(Locale.ROOT)) { ReentrantLock() }

    internal fun opened(key: String) {
        open.merge(key.uppercase(Locale.ROOT), 1, Int::plus)
    }

    internal fun closed(key: String) {
        open.computeIfPresent(key.uppercase(Locale.ROOT)) { _, n -> if (n > 1) n - 1 else null }
    }

    /** Links VoltNav believes open, by adapter: more than 1 for an adapter is a bug (diagnostic journal, tests). */
    @JvmStatic
    fun openLinks(): Map<String, Int> = HashMap(open)
}

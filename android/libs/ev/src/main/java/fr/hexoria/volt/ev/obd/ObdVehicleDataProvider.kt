package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.BaseVehicleDataProvider
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.DataOrigin
import java.io.IOException

/** Byte link to an ELM327 adapter (Bluetooth SPP, BLE, or a fake in tests). Blocking calls. */
interface ObdTransport {
    /** @throws IOException when the link cannot be opened. */
    fun open()

    /** Send one command and return the raw text up to the '>' prompt. @throws IOException on link loss. */
    fun exchange(command: String, timeoutMs: Long): String

    fun close()
}

/**
 * Polls the e-CMP BMS through an ELM327 adapter.
 *
 * Runs [pollOnce] on its own thread every [pollIntervalMs] (default 10 s: the battery changes slowly and
 * Stellantis cars have shown dashboard warnings under heavy OBD traffic). On link loss it reconnects with a
 * backoff, keeping the last reading so the UI can show it as stale.
 */
class ObdVehicleDataProvider(
    private val transport: ObdTransport,
    private val pollIntervalMs: Long = 10_000,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleeper: (Long) -> Unit = Thread::sleep,
) : BaseVehicleDataProvider() {
    @Volatile
    private var running = false
    private var thread: Thread? = null
    private var initialised = false

    override fun start() {
        if (running) return
        running = true
        thread = Thread(::loop, "volt-obd").apply { isDaemon = true }.also { it.start() }
    }

    override fun stop() {
        running = false
        thread?.interrupt()
        thread = null
        runCatching { transport.close() }
        initialised = false
        publish(ConnectionState.DISCONNECTED)
    }

    private fun loop() {
        var backoffMs = MIN_BACKOFF_MS
        while (running) {
            try {
                pollOnce()
                backoffMs = MIN_BACKOFF_MS
                sleeper(pollIntervalMs)
            } catch (e: InterruptedException) {
                return
            } catch (e: IOException) {
                runCatching { transport.close() }
                initialised = false
                publish(ConnectionState.DISCONNECTED)
                try {
                    sleeper(backoffMs)
                } catch (ie: InterruptedException) {
                    return
                }
                backoffMs = minOf(backoffMs * 2, MAX_BACKOFF_MS)
            }
        }
    }

    /** One full read cycle. Public for tests. @throws IOException on link loss. */
    fun pollOnce() {
        if (!initialised) {
            publish(ConnectionState.CONNECTING)
            transport.open()
            (EcmpPids.INIT + EcmpPids.selectEcu(EcmpPids.BMS_TX, EcmpPids.BMS_RX)).forEach { send(it) }
            initialised = true
        }
        val soc = read(EcmpPids.SOC)
        if (soc == null || soc !in 0.0..100.0) {
            // BMS silent: car off / asleep. Not an error, keep the link and the last reading.
            publish(ConnectionState.VEHICLE_ASLEEP)
            return
        }
        val battery = BatteryState(
            socPercent = soc,
            timestampMs = clock(),
            origin = DataOrigin.MEASURED,
            packVoltageV = read(EcmpPids.PACK_VOLTAGE),
            // Single-source PIDs are read for logging/validation but not exposed until checked on a real car.
        )
        publish(ConnectionState.CONNECTED, battery)
    }

    private fun read(pid: UdsPid): Double? {
        val raw = send(pid.request + "1") // trailing "1": ELM327 stops after the first response frame
        val payload = Elm327.parsePayload(raw, pid.rxHeader) ?: return null
        return pid.decodePayload(payload)
    }

    private fun send(command: String): String {
        Elm327.requireAllowed(command)
        return transport.exchange(command, TIMEOUT_MS)
    }

    private companion object {
        const val TIMEOUT_MS = 2_000L
        const val MIN_BACKOFF_MS = 2_000L
        const val MAX_BACKOFF_MS = 60_000L
    }
}

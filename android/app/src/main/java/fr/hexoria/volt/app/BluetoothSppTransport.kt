package fr.hexoria.volt.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import fr.hexoria.volt.ev.obd.ElmStream
import fr.hexoria.volt.ev.obd.ObdConnectException
import fr.hexoria.volt.ev.obd.ObdFailureCause
import fr.hexoria.volt.ev.obd.ObdLog
import fr.hexoria.volt.ev.obd.ObdTransport
import java.io.IOException
import java.util.UUID

/**
 * ELM327 over Bluetooth Classic SPP (RFCOMM). Works alongside Android Auto over USB. The text protocol is
 * [ElmStream] (tested on the JVM); this class only opens and closes the socket.
 *
 * - [close] from any thread aborts a pending [open]: BluetoothSocket.connect() blocks and ignores interrupts, so
 *   the socket being connected is kept in [pending] and closed with the rest. A connection that completes after a
 *   close is closed at once, never kept.
 * - An adapter that is no longer paired is reported ([ObdFailureCause.NOT_PAIRED]) instead of connected to:
 *   connecting would make Android show a pairing prompt, possibly while driving.
 * - After a failure the next attempt alternates between a secure and an insecure RFCOMM socket. Some ELM327 clones
 *   reject one of the two after a power cycle (hypothesis to check on the S26 with the diagnostic journal: the mode of
 *   every attempt is logged).
 *
 * The caller checks BLUETOOTH_CONNECT before creating it (see [VoltSetup]).
 */
@SuppressLint("MissingPermission")
class BluetoothSppTransport(
    private val address: String,
    private val name: String? = null,
    private val log: ObdLog? = null,
) : ObdTransport {
    override val description: String get() = "SPP ${name ?: "?"} ${ObdLog.shortAddress(address)}"

    override val linkKey: String get() = address

    private val lock = Object()

    @Volatile
    private var socket: BluetoothSocket? = null

    @Volatile
    private var pending: BluetoothSocket? = null

    @Volatile
    private var stream: ElmStream? = null

    /** Bumped by [close]: an [open] that started before it must not keep its socket. */
    @Volatile
    private var epoch = 0

    /** Use the insecure socket for the next attempt; flipped after each failure, kept after a success. */
    @Volatile
    private var insecure = false

    override fun open() {
        // A reopen after a loss must never leave the previous RFCOMM socket open: the adapter accepts one at a time.
        close()
        val myEpoch = epoch
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: throw IOException("No Bluetooth adapter")
        if (!adapter.isEnabled) throw ObdConnectException(ObdFailureCause.BLUETOOTH_OFF, "Bluetooth is off")
        adapter.cancelDiscovery()
        val device = adapter.getRemoteDevice(address)
        if (device.bondState != BluetoothDevice.BOND_BONDED) {
            throw ObdConnectException(ObdFailureCause.NOT_PAIRED, "adapter not paired (bond state ${device.bondState})")
        }
        val mode = if (insecure) "insecure" else "secure"
        val s = if (insecure) {
            device.createInsecureRfcommSocketToServiceRecord(SPP_UUID)
        } else {
            device.createRfcommSocketToServiceRecord(SPP_UUID)
        }
        synchronized(lock) {
            if (epoch != myEpoch) throw IOException("closed while opening")
            pending = s
        }
        log?.event("rfcomm connect ($mode socket)")
        try {
            s.connect()
        } catch (e: IOException) {
            runCatching { s.close() }
            synchronized(lock) { if (pending === s) pending = null }
            // Closed by VoltNav while connecting: the adapter refused nothing.
            if (epoch == myEpoch) insecure = !insecure
            throw e
        }
        synchronized(lock) {
            if (pending === s) pending = null
            if (epoch != myEpoch) {
                runCatching { s.close() }
                throw IOException("closed while opening")
            }
            socket = s
            stream = ElmStream(s.inputStream, s.outputStream)
        }
        // Some adapters drop the first bytes sent right after the RFCOMM channel opens.
        Thread.sleep(SETTLE_MS)
        stream?.drain(SETTLE_MS)
    }

    override fun exchange(command: String, timeoutMs: Long): String {
        val s = stream ?: throw IOException("Not connected")
        return s.exchange(command, timeoutMs)
    }

    override fun drain(maxMs: Long) {
        stream?.drain(maxMs)
    }

    override fun close() {
        val toClose: List<BluetoothSocket>
        synchronized(lock) {
            epoch++
            toClose = listOfNotNull(pending, socket)
            pending = null
            socket = null
            stream = null
        }
        toClose.forEach { runCatching { it.close() } }
    }

    private companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        const val SETTLE_MS = 300L
    }
}

package fr.hexoria.volt.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothSocket
import fr.hexoria.volt.ev.obd.ElmStream
import fr.hexoria.volt.ev.obd.ObdLog
import fr.hexoria.volt.ev.obd.ObdTransport
import java.io.IOException
import java.util.UUID

/**
 * ELM327 over Bluetooth Classic SPP (RFCOMM). Works alongside Android Auto over USB. The text protocol is
 * [ElmStream] (tested on the JVM); this class only opens and closes the socket.
 * The caller checks BLUETOOTH_CONNECT before creating it (see [VoltSetup]).
 */
@SuppressLint("MissingPermission")
class BluetoothSppTransport(private val address: String, private val name: String? = null) : ObdTransport {
    override val description: String get() = "SPP ${name ?: "?"} ${ObdLog.shortAddress(address)}"

    private var socket: BluetoothSocket? = null
    private var stream: ElmStream? = null

    override fun open() {
        // A reopen after a loss must never leave the previous RFCOMM socket open: the adapter accepts one at a time.
        close()
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: throw IOException("No Bluetooth adapter")
        if (!adapter.isEnabled) throw IOException("Bluetooth is off")
        adapter.cancelDiscovery()
        val s = adapter.getRemoteDevice(address).createRfcommSocketToServiceRecord(SPP_UUID)
        try {
            s.connect()
        } catch (e: IOException) {
            runCatching { s.close() }
            throw e
        }
        socket = s
        stream = ElmStream(s.inputStream, s.outputStream)
    }

    override fun exchange(command: String, timeoutMs: Long): String {
        val s = stream ?: throw IOException("Not connected")
        return s.exchange(command, timeoutMs)
    }

    override fun drain(maxMs: Long) {
        stream?.drain(maxMs)
    }

    override fun close() {
        stream = null
        runCatching { socket?.close() }
        socket = null
    }

    private companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}

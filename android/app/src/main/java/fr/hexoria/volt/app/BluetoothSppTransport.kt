package fr.hexoria.volt.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothSocket
import fr.hexoria.volt.ev.obd.ObdTransport
import java.io.IOException
import java.util.UUID

/**
 * ELM327 over Bluetooth Classic SPP (RFCOMM). Works alongside Android Auto over USB.
 * The caller checks BLUETOOTH_CONNECT before creating it (see [VoltSetup]).
 */
@SuppressLint("MissingPermission")
class BluetoothSppTransport(private val address: String) : ObdTransport {
    private var socket: BluetoothSocket? = null

    override fun open() {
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
    }

    override fun exchange(command: String, timeoutMs: Long): String {
        val s = socket ?: throw IOException("Not connected")
        s.outputStream.write((command + "\r").toByteArray(Charsets.US_ASCII))
        s.outputStream.flush()
        val input = s.inputStream
        val out = StringBuilder()
        val deadline = System.currentTimeMillis() + timeoutMs
        // RFCOMM streams have no read timeout: poll available() until the '>' prompt or the deadline.
        while (System.currentTimeMillis() < deadline) {
            if (input.available() > 0) {
                val c = input.read()
                if (c < 0) throw IOException("Stream closed")
                if (c.toChar() == '>') return out.toString()
                out.append(c.toChar())
            } else {
                Thread.sleep(POLL_MS)
            }
        }
        throw IOException("Timeout waiting for ELM327 prompt after $command")
    }

    override fun close() {
        runCatching { socket?.close() }
        socket = null
    }

    private companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        const val POLL_MS = 10L
    }
}

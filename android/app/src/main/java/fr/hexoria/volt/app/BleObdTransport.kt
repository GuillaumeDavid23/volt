package fr.hexoria.volt.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import fr.hexoria.volt.ev.obd.BleSerialChannel
import fr.hexoria.volt.ev.obd.BleSerialProfiles
import fr.hexoria.volt.ev.obd.GattCharacteristicInfo
import fr.hexoria.volt.ev.obd.ObdLog
import fr.hexoria.volt.ev.obd.ObdTimeoutException
import fr.hexoria.volt.ev.obd.ObdTransport
import java.io.IOException
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * ELM327 over Bluetooth Low Energy (Vgate iCar Pro BLE 4.0 and similar). The adapter exposes a vendor GATT service:
 * commands are written to one characteristic, answers come back as notifications. [BleSerialProfiles] lists the
 * candidates; each is probed with "ATI" and the first that answers is kept.
 *
 * Blocking calls, made from the OBD worker thread only. GATT callbacks arrive on a binder thread and are handed over
 * through queues. The caller checks the Bluetooth permissions first (see [VoltSetup]).
 */
@SuppressLint("MissingPermission")
class BleObdTransport(
    private val context: Context,
    private val address: String,
    private val name: String?,
    private val log: ObdLog? = null,
    private val onLinkLost: () -> Unit = {},
) : ObdTransport {
    override val description: String get() = "BLE ${name ?: "?"} ${ObdLog.shortAddress(address)}"

    private sealed class Event {
        data class Connection(val connected: Boolean, val status: Int) : Event()

        data class Services(val status: Int) : Event()

        data class DescriptorWritten(val status: Int) : Event()

        data class Written(val status: Int) : Event()
    }

    private val events = LinkedBlockingQueue<Event>()
    private val incoming = LinkedBlockingQueue<ByteArray>()

    @Volatile
    private var gatt: BluetoothGatt? = null

    @Volatile
    private var connected = false
    private var channel: BleSerialChannel? = null
    private var writeChar: BluetoothGattCharacteristic? = null

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            connected = newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS
            events.offer(Event.Connection(connected, status))
            if (!connected) {
                incoming.offer(LINK_DOWN)
                if (gatt != null) onLinkLost() // not after our own close()
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            events.offer(Event.Services(status))
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            events.offer(Event.DescriptorWritten(status))
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            events.offer(Event.Written(status))
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            incoming.offer(value)
        }

        @Deprecated("Called before Android 13 only")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) incoming.offer(c.value ?: ByteArray(0))
        }
    }

    override fun open() {
        close()
        events.clear()
        incoming.clear()
        val manager = context.getSystemService(BluetoothManager::class.java) ?: throw IOException("No Bluetooth")
        val adapter = manager.adapter ?: throw IOException("No Bluetooth adapter")
        if (!adapter.isEnabled) throw IOException("Bluetooth is off")
        val device = adapter.getRemoteDevice(address)
        val g = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            ?: throw IOException("connectGatt refused")
        gatt = g
        try {
            val c = await<Event.Connection>(CONNECT_TIMEOUT_MS) ?: throw IOException("BLE connection timeout")
            if (!c.connected) throw IOException("BLE connection failed, status ${c.status}")
            if (!g.discoverServices()) throw IOException("Service discovery refused")
            val s = await<Event.Services>(DISCOVERY_TIMEOUT_MS) ?: throw IOException("Service discovery timeout")
            if (s.status !=
                BluetoothGatt.GATT_SUCCESS
            ) {
                throw IOException("Service discovery failed, status ${s.status}")
            }
            selectChannel(g)
        } catch (e: IOException) {
            close()
            throw e
        }
    }

    private fun selectChannel(g: BluetoothGatt) {
        val infos = g.services.flatMap { s ->
            s.characteristics.map { c ->
                val p = c.properties
                GattCharacteristicInfo(
                    s.uuid.toString(),
                    c.uuid.toString(),
                    p and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0,
                    p and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0,
                    p and BluetoothGattCharacteristic.PROPERTY_WRITE != 0,
                    p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0,
                )
            }
        }
        log?.event("GATT: " + infos.joinToString { "${it.serviceUuid.take(8)}/${it.uuid.take(8)}" })
        val candidates = BleSerialProfiles.candidates(infos)
        if (candidates.isEmpty()) throw IOException("No serial-like GATT service: not an OBD adapter?")
        for (candidate in candidates) {
            if (tryChannel(g, candidate)) {
                log?.event("BLE channel: ${candidate.origin}")
                return
            }
            log?.event("BLE channel ${candidate.origin}: no answer to ATI")
        }
        throw IOException("No GATT channel answered ATI")
    }

    private fun tryChannel(g: BluetoothGatt, candidate: BleSerialChannel): Boolean {
        val notify = find(g, candidate.notify) ?: return false
        val write = find(g, candidate.write) ?: return false
        if (!g.setCharacteristicNotification(notify, true)) return false
        val cccd = notify.getDescriptor(CCCD) ?: return false
        val value = if (candidate.notify.canNotify) {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        } else {
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        }
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(cccd, value) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            cccd.value = value
            @Suppress("DEPRECATION")
            g.writeDescriptor(cccd)
        }
        if (!started) return false
        val written = await<Event.DescriptorWritten>(GATT_OP_TIMEOUT_MS) ?: return false
        if (written.status != BluetoothGatt.GATT_SUCCESS) return false
        channel = candidate
        writeChar = write
        return try {
            exchange("ATI", PROBE_TIMEOUT_MS).isNotBlank()
        } catch (e: IOException) {
            log?.event("probe ${candidate.origin} failed: ${e.message}")
            channel = null
            writeChar = null
            false
        }
    }

    private fun find(g: BluetoothGatt, info: GattCharacteristicInfo): BluetoothGattCharacteristic? =
        g.getService(UUID.fromString(info.serviceUuid))?.getCharacteristic(UUID.fromString(info.uuid))

    override fun exchange(command: String, timeoutMs: Long): String {
        val g = gatt ?: throw IOException("Not connected")
        val c = writeChar ?: throw IOException("No BLE channel")
        val ch = channel ?: throw IOException("No BLE channel")
        if (!connected) throw IOException("BLE link down")
        incoming.clear() // late bytes from a command that timed out
        val bytes = (command + "\r").toByteArray(Charsets.US_ASCII)
        // Short ELM commands fit in one 20-byte packet (default MTU); split anyway to stay correct.
        bytes.toList().chunked(BLE_CHUNK).forEach { chunk -> write(g, c, ch, chunk.toByteArray()) }
        val out = StringBuilder()
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) throw ObdTimeoutException("No ELM327 prompt after $command")
            val packet = incoming.poll(left, TimeUnit.MILLISECONDS) ?: continue
            if (packet === LINK_DOWN) throw IOException("BLE link lost")
            val text = String(packet, Charsets.US_ASCII)
            val prompt = text.indexOf('>')
            if (prompt >= 0) {
                out.append(text, 0, prompt)
                return out.toString()
            }
            out.append(text)
        }
    }

    @Suppress("ThrowsCount") // Each failure has its own message for the diagnostic log.
    private fun write(g: BluetoothGatt, c: BluetoothGattCharacteristic, ch: BleSerialChannel, data: ByteArray) {
        val withResponse = ch.write.canWrite
        val type = if (withResponse) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        events.removeIf { it is Event.Written }
        val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(c, data, type) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            c.writeType = type
            @Suppress("DEPRECATION")
            c.value = data
            @Suppress("DEPRECATION")
            g.writeCharacteristic(c)
        }
        if (!ok) throw IOException("BLE write refused")
        // Waiting for the callback keeps a single GATT operation in flight. Android also reports writes without
        // response, but only once queued locally, so a missing callback is fatal only for acknowledged writes.
        val done = await<Event.Written>(GATT_OP_TIMEOUT_MS)
        if (done == null && withResponse) throw ObdTimeoutException("BLE write not confirmed")
        if (done != null && done.status != BluetoothGatt.GATT_SUCCESS) {
            throw IOException("BLE write failed, status ${done.status}")
        }
    }

    private inline fun <reified T : Event> await(timeoutMs: Long): T? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) return null
            val e = events.poll(left, TimeUnit.MILLISECONDS) ?: return null
            if (e is T) return e
            if (e is Event.Connection && !e.connected) throw IOException("BLE link lost (status ${e.status})")
        }
    }

    override fun close() {
        val g = gatt ?: return
        gatt = null
        channel = null
        writeChar = null
        connected = false
        runCatching { g.disconnect() }
        runCatching { g.close() }
    }

    private companion object {
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        val LINK_DOWN = ByteArray(0)
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val DISCOVERY_TIMEOUT_MS = 10_000L
        const val GATT_OP_TIMEOUT_MS = 3_000L
        const val PROBE_TIMEOUT_MS = 3_000L
        const val BLE_CHUNK = 20
    }
}

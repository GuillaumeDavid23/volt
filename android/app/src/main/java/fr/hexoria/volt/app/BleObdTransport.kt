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

    override val linkKey: String get() = address

    private sealed class Event {
        data class Connection(val connected: Boolean, val status: Int) : Event()

        data class Services(val status: Int) : Event()

        data class DescriptorWritten(val status: Int) : Event()

        data class Written(val status: Int) : Event()
    }

    /**
     * One GATT connection with its own callback and queues. Android may still deliver callbacks for a closed
     * connection; they land in that connection's queues, which nobody reads any more, and never in the next one.
     */
    private inner class Session {
        val events = LinkedBlockingQueue<Event>()
        val incoming = LinkedBlockingQueue<ByteArray>()

        @Volatile
        var gatt: BluetoothGatt? = null

        @Volatile
        var connected = false

        val callback = object : BluetoothGattCallback() {
            private fun mine(g: BluetoothGatt) = session === this@Session && (gatt == null || gatt === g)

            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                if (!mine(g)) return
                connected = newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS
                events.offer(Event.Connection(connected, status))
                if (!connected) {
                    incoming.offer(LINK_DOWN)
                    if (gatt != null) onLinkLost() // not after our own close(), which clears gatt first
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                if (mine(g)) events.offer(Event.Services(status))
            }

            override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
                if (mine(g)) events.offer(Event.DescriptorWritten(status))
            }

            override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
                if (mine(g)) events.offer(Event.Written(status))
            }

            override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
                if (mine(g)) incoming.offer(value)
            }

            @Deprecated("Called before Android 13 only")
            @Suppress("DEPRECATION")
            override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && mine(g)) {
                    incoming.offer(c.value ?: ByteArray(0))
                }
            }
        }
    }

    @Volatile
    private var session: Session? = null
    private var channel: BleSerialChannel? = null
    private var writeChar: BluetoothGattCharacteristic? = null

    /** Runs a Bluetooth call; a permission revoked while connected surfaces as a link failure, not a crash. */
    private inline fun <T> bt(block: () -> T): T = try {
        block()
    } catch (e: SecurityException) {
        throw IOException("Bluetooth permission revoked: ${e.message}", e)
    }

    override fun open() = bt { openSession() }

    @Suppress("ThrowsCount") // Each failure has its own message for the diagnostic log.
    private fun openSession() {
        close()
        val session = Session().also { this.session = it }
        val manager = context.getSystemService(BluetoothManager::class.java) ?: throw IOException("No Bluetooth")
        val adapter = manager.adapter ?: throw IOException("No Bluetooth adapter")
        if (!adapter.isEnabled) throw IOException("Bluetooth is off")
        val device = adapter.getRemoteDevice(address)
        val g = device.connectGatt(context, false, session.callback, BluetoothDevice.TRANSPORT_LE)
            ?: throw IOException("connectGatt refused")
        session.gatt = g
        if (this.session !== session) { // closed meanwhile, before it could release this connection
            release(g)
            throw IOException("Closed while connecting")
        }
        try {
            val c = await<Event.Connection>(session, CONNECT_TIMEOUT_MS) ?: throw IOException("BLE connection timeout")
            if (!c.connected) throw IOException("BLE connection failed, status ${c.status}")
            if (!g.discoverServices()) throw IOException("Service discovery refused")
            val s =
                await<Event.Services>(session, DISCOVERY_TIMEOUT_MS) ?: throw IOException("Service discovery timeout")
            if (s.status !=
                BluetoothGatt.GATT_SUCCESS
            ) {
                throw IOException("Service discovery failed, status ${s.status}")
            }
            selectChannel(session, g)
        } catch (e: IOException) {
            close()
            throw e
        }
    }

    private fun selectChannel(session: Session, g: BluetoothGatt) {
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
            if (tryChannel(session, g, candidate)) {
                log?.event("BLE channel: ${candidate.origin}")
                return
            }
            log?.event("BLE channel ${candidate.origin}: no answer to ATI")
        }
        throw IOException("No GATT channel answered ATI")
    }

    private fun tryChannel(session: Session, g: BluetoothGatt, candidate: BleSerialChannel): Boolean {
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
        val written = await<Event.DescriptorWritten>(session, GATT_OP_TIMEOUT_MS) ?: return false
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

    override fun exchange(command: String, timeoutMs: Long): String = bt { exchangeOnce(command, timeoutMs) }

    @Suppress("ThrowsCount") // Each failure has its own message for the diagnostic log.
    private fun exchangeOnce(command: String, timeoutMs: Long): String {
        val session = session ?: throw IOException("Not connected")
        val g = session.gatt ?: throw IOException("Not connected")
        val c = writeChar ?: throw IOException("No BLE channel")
        val ch = channel ?: throw IOException("No BLE channel")
        if (!session.connected) throw IOException("BLE link down")
        session.incoming.clear() // late bytes from a command that timed out
        val bytes = (command + "\r").toByteArray(Charsets.US_ASCII)
        // Short ELM commands fit in one 20-byte packet (default MTU); split anyway to stay correct.
        bytes.toList().chunked(BLE_CHUNK).forEach { chunk -> write(session, g, c, ch, chunk.toByteArray()) }
        val out = StringBuilder()
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (true) {
            val left = deadline - System.nanoTime()
            if (left <= 0) throw ObdTimeoutException("No ELM327 prompt after $command")
            val packet = session.incoming.poll(left, TimeUnit.NANOSECONDS) ?: continue
            if (packet === LINK_DOWN) throw IOException("BLE link lost")
            // The ELM327 may insert null bytes, to be ignored (data sheet).
            val text = String(packet, Charsets.US_ASCII).replace("\u0000", "")
            val prompt = text.indexOf('>')
            if (prompt >= 0) {
                out.append(text, 0, prompt)
                return out.toString()
            }
            out.append(text)
        }
    }

    /** Discards notifications until a '>' prompt or [maxMs]: a late answer never becomes the next one. */
    override fun drain(maxMs: Long) {
        val s = session ?: return
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(maxMs)
        while (true) {
            val left = deadline - System.nanoTime()
            if (left <= 0) return
            val packet = s.incoming.poll(left, TimeUnit.NANOSECONDS) ?: return
            if (packet === LINK_DOWN || packet.contains('>'.code.toByte())) return
        }
    }

    @Suppress("ThrowsCount") // Each failure has its own message for the diagnostic log.
    private fun write(
        session: Session,
        g: BluetoothGatt,
        c: BluetoothGattCharacteristic,
        ch: BleSerialChannel,
        data: ByteArray,
    ) {
        val withResponse = ch.write.canWrite
        val type = if (withResponse) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        session.events.removeIf { it is Event.Written }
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
        val done = await<Event.Written>(session, GATT_OP_TIMEOUT_MS)
        if (done == null && withResponse) throw ObdTimeoutException("BLE write not confirmed")
        if (done != null && done.status != BluetoothGatt.GATT_SUCCESS) {
            throw IOException("BLE write failed, status ${done.status}")
        }
    }

    private inline fun <reified T : Event> await(session: Session, timeoutMs: Long): T? {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (true) {
            val left = deadline - System.nanoTime()
            if (left <= 0) return null
            val e = session.events.poll(left, TimeUnit.NANOSECONDS) ?: return null
            if (e is T) return e
            if (e is Event.Connection && !e.connected) throw IOException("BLE link lost (status ${e.status})")
        }
    }

    override fun close() {
        val s = session ?: return
        session = null
        channel = null
        writeChar = null
        s.connected = false
        // Wakes whoever still waits on this session: a reader, or open() in another thread.
        s.incoming.offer(LINK_DOWN)
        s.events.offer(Event.Connection(false, BluetoothGatt.GATT_SUCCESS))
        val g = s.gatt ?: return
        s.gatt = null
        release(g)
    }

    private fun release(g: BluetoothGatt) {
        // SecurityException included: closing must never throw, even after the permission was revoked.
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

package fr.hexoria.volt.app.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.Context
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.ev.obd.AdapterCandidate
import fr.hexoria.volt.ev.obd.BtMajorClass
import fr.hexoria.volt.ev.obd.DeviceKind
import fr.hexoria.volt.ev.obd.ObdSetup

/**
 * Android side of the adapter pickers (assistant, adapter screen, OBD2 lab): turns a [BluetoothDevice] into an
 * [AdapterCandidate] with its type and major class, and asks before a device that is not an adapter (earbuds,
 * headset, watch: [fr.hexoria.volt.ev.obd.DeviceFilter]) is used. The rules themselves are in libs/ev.
 */
@SuppressLint("MissingPermission") // Callers hold BLUETOOTH_CONNECT; every read is guarded by runCatching anyway.
object ObdDevicePicker {
    @JvmStatic
    fun candidate(d: BluetoothDevice, bonded: Boolean, rssi: Int? = null, name: String? = null) = AdapterCandidate(
        address = d.address,
        name = name ?: runCatching { d.name }.getOrNull(),
        kind = kindOf(d),
        bonded = bonded,
        rssi = rssi,
        majorClass = majorClass(d),
    )

    @JvmStatic
    fun kindOf(d: BluetoothDevice): DeviceKind = when (runCatching { d.type }.getOrDefault(0)) {
        BluetoothDevice.DEVICE_TYPE_CLASSIC -> DeviceKind.CLASSIC
        BluetoothDevice.DEVICE_TYPE_LE -> DeviceKind.LE
        BluetoothDevice.DEVICE_TYPE_DUAL -> DeviceKind.DUAL
        else -> DeviceKind.UNKNOWN
    }

    @JvmStatic
    fun majorClass(d: BluetoothDevice): BtMajorClass =
        BtMajorClass.of(runCatching { d.bluetoothClass?.majorDeviceClass }.getOrNull())

    /** Runs [onConfirmed] at once for a likely adapter; asks first for an audio or wearable device. */
    @JvmStatic
    fun confirm(context: Context, candidate: AdapterCandidate, onConfirmed: () -> Unit) {
        if (!ObdSetup.needsConfirmation(candidate)) {
            onConfirmed()
            return
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.volt_obd_not_adapter_title)
            .setMessage(context.getString(R.string.volt_obd_not_adapter_message, candidate.name ?: "?"))
            .setPositiveButton(R.string.volt_obd_not_adapter_use) { _, _ -> onConfirmed() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}

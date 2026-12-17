package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.ConnectionState

/** Bluetooth side of a device as Android reports it (BluetoothDevice.DEVICE_TYPE_*). */
enum class DeviceKind { CLASSIC, LE, DUAL, UNKNOWN }

/**
 * A Bluetooth device found by the first-connection assistant: paired, or seen by a BLE scan. The address is kept for
 * the connection and never shown to the driver.
 */
data class AdapterCandidate(
    val address: String,
    val name: String?,
    val kind: DeviceKind,
    val bonded: Boolean,
    val rssi: Int? = null,
) {
    /** Name of a known OBD2 adapter family (Vgate, vLinker, OBDLink, ELM…). */
    val likelyObd: Boolean get() = BleSerialProfiles.looksLikeObdAdapter(name)

    /**
     * How VoltNav talks to it, never asked to the driver: Bluetooth Classic serial (SPP) for a classic adapter or a
     * paired dual one, BLE GATT for a BLE-only adapter (Vgate iCar Pro BLE) or an unpaired dual one seen by the scan.
     */
    val transport: ObdSetup.Transport
        get() = when (kind) {
            DeviceKind.CLASSIC -> ObdSetup.Transport.SPP
            DeviceKind.DUAL, DeviceKind.UNKNOWN -> if (bonded) ObdSetup.Transport.SPP else ObdSetup.Transport.BLE
            DeviceKind.LE -> ObdSetup.Transport.BLE
        }

    /** A Bluetooth Classic adapter must be paired before its serial link opens; Android asks for the PIN itself. */
    val needsPairing: Boolean get() = transport == ObdSetup.Transport.SPP && !bonded
}

/**
 * Logic of the first-connection assistant (Alpha 4): which devices to offer, and what the verification step means
 * for the driver. No technical choice reaches the driver: transport, protocol and AT commands are VoltNav's job.
 */
object ObdSetup {
    enum class Transport { BLE, SPP }

    /**
     * Devices to offer, best first: known OBD2 adapter names, then paired devices, then signal strength. Unnamed BLE
     * devices (beacons, watches) are hidden; [showAll] keeps every named device for generic adapters.
     */
    @JvmStatic
    @JvmOverloads
    fun rank(found: Collection<AdapterCandidate>, showAll: Boolean = false): List<AdapterCandidate> = found
        .groupBy { it.address.uppercase() }
        .map { (_, same) -> same.reduce(::merge) }
        .filter { it.name != null || it.bonded }
        .filter { showAll || it.likelyObd }
        .sortedWith(
            compareByDescending<AdapterCandidate> { it.likelyObd }
                .thenByDescending { it.bonded }
                .thenByDescending { it.rssi ?: Int.MIN_VALUE },
        )

    /** The device to preselect: the only likely adapter, or the one remembered for this vehicle. */
    @JvmStatic
    fun preselect(ranked: List<AdapterCandidate>, remembered: String?): AdapterCandidate? =
        ranked.firstOrNull { remembered != null && it.address.equals(remembered, true) }
            ?: ranked.filter { it.likelyObd }.singleOrNull()

    /**
     * Label for the driver: the device name, with a short suffix only when two devices share it. Never the full
     * address.
     */
    @JvmStatic
    fun label(candidate: AdapterCandidate, all: List<AdapterCandidate>): String {
        val name = candidate.name ?: "OBD2"
        val twins = all.count { it.name == candidate.name } > 1
        return if (twins) "$name (${candidate.address.takeLast(SUFFIX_CHARS).replace(":", "")})" else name
    }

    private fun merge(a: AdapterCandidate, b: AdapterCandidate) = a.copy(
        name = a.name ?: b.name,
        kind = if (a.kind == DeviceKind.UNKNOWN) b.kind else a.kind,
        bonded = a.bonded || b.bonded,
        rssi = listOfNotNull(a.rssi, b.rssi).maxOrNull(),
    )

    /** What the verification step tells the driver. */
    enum class Verdict {
        /** Still trying: show progress. */
        WAITING,

        /** The car answered with a battery level: success, shown with the value. */
        SUCCESS,

        /** The adapter answers but the car is silent: ignition off or car asleep. */
        CAR_ASLEEP,

        /** The car answers, but not with a battery level VoltNav knows: generic or unsupported car. */
        NO_BATTERY_DATA,

        /** The link opens but the adapter never answers like an ELM327: not an OBD2 adapter, or a faulty one. */
        ADAPTER_SILENT,

        /** The device cannot be reached: out of range, unplugged, or connected to another phone. */
        UNREACHABLE,

        /** No OBD2 profile for this vehicle: the adapter can be kept, the battery level is typed. */
        NO_PROFILE,
    }

    /** What the verification step observed since it started. */
    data class Observation(
        val state: ConnectionState?,
        val stats: ObdStats?,
        /** The profile's battery level was read since the step started. */
        val batteryRead: Boolean,
        /** Any value of the profile was read since the step started. */
        val anyVehicleAnswer: Boolean,
        val hasProfile: Boolean,
        val elapsedMs: Long,
    )

    /**
     * Verdict for [o]. Waits up to [VERIFY_TIMEOUT_MS] before any failure, so an adapter that takes a few seconds to
     * wake is not reported broken.
     */
    @JvmStatic
    @Suppress("ReturnCount") // One early answer per situation reads better than one long expression.
    fun verdict(o: Observation): Verdict {
        if (!o.hasProfile) return Verdict.NO_PROFILE
        if (o.batteryRead) return Verdict.SUCCESS
        if (o.state == ConnectionState.VEHICLE_ASLEEP) return Verdict.CAR_ASLEEP
        if (o.elapsedMs < VERIFY_TIMEOUT_MS) return Verdict.WAITING
        return when {
            o.anyVehicleAnswer -> Verdict.NO_BATTERY_DATA
            o.stats?.adapterVersion != null -> Verdict.CAR_ASLEEP
            o.stats?.linkUpSinceMs != null -> Verdict.ADAPTER_SILENT
            else -> Verdict.UNREACHABLE
        }
    }

    const val VERIFY_TIMEOUT_MS = 25_000L
    private const val SUFFIX_CHARS = 5
}

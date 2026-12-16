package fr.hexoria.volt.ev.obd

/** A GATT characteristic as discovered on an adapter, reduced to what the serial link needs. */
data class GattCharacteristicInfo(
    val serviceUuid: String,
    val uuid: String,
    val canNotify: Boolean,
    val canIndicate: Boolean,
    val canWrite: Boolean,
    val canWriteNoResponse: Boolean,
)

/** The pair of characteristics carrying the ELM327 text: we write commands to [write], answers arrive on [notify]. */
data class BleSerialChannel(val notify: GattCharacteristicInfo, val write: GattCharacteristicInfo, val origin: String)

/**
 * BLE ELM327 adapters have no standard serial service: each chip vendor picks its own UUIDs. Known layouts are tried
 * first, then any service that has a notifying and a writable characteristic. The transport probes each candidate
 * with "ATI" and keeps the first that answers, so a wrong guess costs a few seconds, not a failure.
 *
 * Sources (docs/volt/OBD2.md, "Adaptateur BLE"): UUIDs reported for the Vgate iCar Pro BLE on Stack Overflow #61427535;
 * FFF0 and FFE0 are the common layouts of ELM327 BLE clones.
 */
object BleSerialProfiles {
    private data class Known(val service: String, val notify: String, val write: String, val name: String)

    private val KNOWN = listOf(
        Known("e7810a71-73ae-499d-8c15-faa9aef0c3f2", BEF8, BEF8, "Vgate/vLinker E7810A71"),
        Known(uuid16("18f0"), uuid16("2af0"), uuid16("2af1"), "Vgate 18F0"),
        Known(uuid16("fff0"), uuid16("fff1"), uuid16("fff2"), "ELM327 BLE FFF0"),
        Known(uuid16("ffe0"), uuid16("ffe1"), uuid16("ffe1"), "HM-10 style FFE0"),
    )

    /** Generic Access, Generic Attribute, Device Information, Battery: never the serial link. */
    private val STANDARD_SERVICES = setOf("1800", "1801", "180a", "180f").map(::uuid16).toSet()

    fun uuid16(short: String) = "0000${short.lowercase()}-0000-1000-8000-00805f9b34fb"

    /** Candidates in the order to try. Empty when the device clearly is not a serial adapter. */
    fun candidates(characteristics: List<GattCharacteristicInfo>): List<BleSerialChannel> {
        val chars = characteristics.map {
            it.copy(serviceUuid = it.serviceUuid.lowercase(), uuid = it.uuid.lowercase())
        }
        val result = mutableListOf<BleSerialChannel>()
        for (k in KNOWN) {
            val n = chars.firstOrNull { it.serviceUuid == k.service && it.uuid == k.notify && it.notifies() }
            val w = chars.firstOrNull { it.serviceUuid == k.service && it.uuid == k.write && it.writes() }
            if (n != null && w != null) result += BleSerialChannel(n, w, k.name)
        }
        generic(chars).forEach { g ->
            val duplicate = result.any { it.notify == g.notify && it.write == g.write }
            if (!duplicate) result += g
        }
        return result
    }

    /** Any non-standard service with a notifying and a writable characteristic, the same one if possible. */
    private fun generic(chars: List<GattCharacteristicInfo>): List<BleSerialChannel> =
        chars.filter { it.serviceUuid !in STANDARD_SERVICES }
            .groupBy { it.serviceUuid }
            .mapNotNull { (service, list) ->
                val n = list.firstOrNull { it.notifies() } ?: return@mapNotNull null
                val w = list.firstOrNull { it.uuid == n.uuid && it.writes() } ?: list.firstOrNull { it.writes() }
                w?.let { BleSerialChannel(n, it, "generic $service") }
            }

    /** Adapter names worth showing first in the scan list. Matching is a hint only: any device can be picked. */
    fun looksLikeObdAdapter(name: String?): Boolean {
        val n = name?.lowercase() ?: return false
        return OBD_NAME_HINTS.any { n.contains(it) }
    }

    private fun GattCharacteristicInfo.notifies() = canNotify || canIndicate

    private fun GattCharacteristicInfo.writes() = canWrite || canWriteNoResponse

    private const val BEF8 = "bef8d6c9-9c21-4c9e-b632-bd58c1009f9f"
    private val OBD_NAME_HINTS = listOf("obd", "elm", "vlink", "v-link", "vgate", "icar", "vlinker", "obdlink", "kiwi")
}

package fr.hexoria.volt.ev.obd

/** How much we trust a PID definition. See docs/volt/OBD2.md for every source. */
enum class PidConfidence {
    /** Formula checked against real readings by at least two people. */
    CONFIRMED,

    /** Published once (or copied from one origin). Must be validated on the car before trusting it. */
    SINGLE_SOURCE,
}

/**
 * One UDS "read data by identifier" request.
 *
 * @param txHeader CAN id we send to (ATSH), [rxHeader] the id the ECU answers from (ATCRA).
 * @param did 2-byte data identifier as hex, request is "22" + did.
 * @param decode receives the data bytes after "62 DID DID" (A = index 0).
 */
class UdsPid(
    val txHeader: String,
    val rxHeader: String,
    val did: String,
    val confidence: PidConfidence,
    val minBytes: Int,
    val decode: (IntArray) -> Double,
) {
    val request: String get() = "22$did"

    /** Decode a full payload from [Elm327.parsePayload]; null if it is not the answer to this PID. */
    fun decodePayload(payload: ByteArray): Double? {
        val u = payload.map { it.toInt() and 0xFF }
        val didHi = did.substring(0, 2).toInt(16)
        val didLo = did.substring(2, 4).toInt(16)
        if (u.size < 3 + minBytes) return null
        if (u[0] != POSITIVE_READ_RESPONSE || u[1] != didHi || u[2] != didLo) return null
        return decode(u.drop(3).toIntArray())
    }

    private companion object {
        const val POSITIVE_READ_RESPONSE = 0x62
    }
}

/**
 * Stellantis e-CMP (Peugeot e-208 / e-2008, Opel Corsa-e, DS3 E-Tense) battery PIDs.
 * All are service 0x22 reads on CAN 11-bit 500 kbit/s. The car must be ON (READY): the BMS does not answer
 * when the car sleeps, even while charging. Sources: docs/volt/OBD2.md.
 */
object EcmpPids {
    const val BMS_TX = "6B4"
    const val BMS_RX = "694"

    /** Displayed SoC, (A*256+B)/512 %. Cross-checked against the app SoC by several owners. */
    @JvmField
    val SOC = UdsPid(BMS_TX, BMS_RX, "D410", PidConfidence.CONFIRMED, 2) { (it[0] * 256 + it[1]) / 512.0 }

    /** Pack voltage, (A*256+B)/16 V. */
    @JvmField
    val PACK_VOLTAGE =
        UdsPid(BMS_TX, BMS_RX, "D815", PidConfidence.CONFIRMED, 2) {
            (it[0] * 256 + it[1]) /
                16.0
        }

    /** SoH, (B*256+C)/16 %. Single source (WiCAN profiles). */
    @JvmField
    val SOH = UdsPid(BMS_TX, BMS_RX, "D860", PidConfidence.SINGLE_SOURCE, 3) { (it[1] * 256 + it[2]) / 16.0 }

    /** Pack current, 32-bit /64 - 1200 A, sign convention unknown. Single source (WiCAN Mokka-e). */
    @JvmField
    val PACK_CURRENT = UdsPid(BMS_TX, BMS_RX, "D816", PidConfidence.SINGLE_SOURCE, 4) {
        ((it[0].toLong() shl 24) or (it[1].toLong() shl 16) or (it[2].toLong() shl 8) or it[3].toLong()) / 64.0 - 1200.0
    }

    /** Available energy, raw/64, unit probably kWh. Single source (WiCAN Mokka-e). */
    @JvmField
    val ENERGY = UdsPid(BMS_TX, BMS_RX, "D865", PidConfidence.SINGLE_SOURCE, 2) {
        (it[0] * 256 + it[1]) /
            64.0
    }

    /** Average pack temperature, (A*256+B)/10 - 40 °C. Single source (WiCAN Mokka-e). */
    @JvmField
    val PACK_TEMP =
        UdsPid(BMS_TX, BMS_RX, "D877", PidConfidence.SINGLE_SOURCE, 2) {
            (it[0] * 256 + it[1]) /
                10.0 -
                40.0
        }

    /** Polled in this order; SoC first because it is the one value that matters most. */
    @JvmField
    val BATTERY = listOf(SOC, PACK_VOLTAGE, SOH, ENERGY, PACK_TEMP, PACK_CURRENT)

    /** Adapter setup (GoingElectric / WiCAN sequence). Only AT commands, nothing sent to the car. */
    @JvmField
    val INIT = listOf("ATWS", "ATE0", "ATL0", "ATS0", "ATH1", "ATCAF1", "ATSP6", "ATAT1", "ATFCSD300000", "ATFCSM1")

    fun selectEcu(tx: String, rx: String) = listOf("ATSH$tx", "ATFCSH$tx", "ATCRA$rx")
}

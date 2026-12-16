package fr.hexoria.volt.ev.obd

/** A battery value VoltNav knows how to name. Each profile says which ones its car exposes. */
enum class Signal(val unit: String) {
    /** SoC as shown on the dashboard. The one used by navigation. */
    SOC_DISPLAY("%"),

    /** Raw BMS SoC (Hyundai): differs from the dashboard value near 0 and 100 %. */
    SOC_BMS("%"),
    SOH("%"),
    PACK_VOLTAGE("V"),

    /** Sign convention is per profile: see [ObdSignalDef.note]. */
    PACK_CURRENT("A"),
    BATTERY_TEMP_AVG("°C"),
    BATTERY_TEMP_MIN("°C"),
    BATTERY_TEMP_MAX("°C"),
    AVAILABLE_ENERGY("kWh"),
}

/**
 * How much a decoding can be trusted. Ordered from strongest to weakest. Every level except
 * [VEHICLE_VALIDATED] comes from documents only: see docs/volt/OBD2.md for the sources.
 */
enum class PidConfidence {
    /** Compared with the dashboard on Guillaume's car and recorded in docs/volt/OBD2.md. */
    VEHICLE_VALIDATED,

    /** Same request and formula in at least two independent public sources. */
    CROSS_CHECKED,

    /** One public source (or several copied from one origin). */
    SINGLE_SOURCE,

    /** No source for this generation: borrowed from a sibling generation. A first test on the car decides. */
    ASSUMED,
    ;

    /**
     * Documented levels never reach range, planning or arrival estimates by themselves: the driver must first approve
     * the battery level in the OBD lab after comparing it with the dashboard (see ObdVehicleDataProvider).
     */
    val validatedOnVehicle: Boolean get() = this == VEHICLE_VALIDATED

    /** Found in public sources, not checked on a car. */
    val documentedOnly: Boolean get() = this != VEHICLE_VALIDATED
}

/**
 * One value inside the answer to an [ObdRequest].
 *
 * @param decode receives the data bytes after "62 DID DID" (index 0 = byte A); returns null if a byte is missing.
 * @param plausible values outside this range are logged as invalid and never published.
 * @param sources short references, detailed in docs/volt/OBD2.md.
 */
class ObdSignalDef(
    val signal: Signal,
    val confidence: PidConfidence,
    val plausible: ClosedFloatingPointRange<Double>,
    val sources: List<String>,
    val note: String? = null,
    val decode: (IntArray) -> Double?,
)

/**
 * One UDS "read data by identifier" (service 0x22) request and the values in its answer.
 *
 * @param txHeader CAN id we send to (ATSH), [rxHeader] the id the ECU answers from (ATCRA).
 * @param did 2-byte data identifier as 4 hex digits.
 * @param multiFrame the answer spans several CAN frames. Single-frame requests get a trailing "1" so the adapter
 * returns as soon as the first answer arrives instead of waiting for its timeout.
 * @param intervalMs how often to ask while the car answers.
 */
@Suppress("LongParameterList") // A plain description of one request, all fields named at the call sites.
class ObdRequest(
    val id: String,
    val txHeader: String,
    val rxHeader: String,
    val did: String,
    val multiFrame: Boolean,
    val intervalMs: Long,
    val signals: List<ObdSignalDef>,
) {
    init {
        require(did.matches(Regex("^[0-9A-F]{4}$"))) { "DID must be 4 hex digits: $did" }
    }

    /** Text sent to the adapter. Always a service 0x22 read, checked again by [Elm327.requireAllowed]. */
    val command: String get() = "22$did" + if (multiFrame) "" else "1"

    /** Data bytes after "62 DID DID", or null when [payload] is not the positive answer to this request. */
    fun dataBytes(payload: ByteArray): IntArray? {
        val u = payload.map { it.toInt() and 0xFF }
        if (u.size < 3) return null
        if (u[0] != POSITIVE_READ_RESPONSE) return null
        if (u[1] != did.substring(0, 2).toInt(16) || u[2] != did.substring(2, 4).toInt(16)) return null
        return u.drop(3).toIntArray()
    }

    private companion object {
        const val POSITIVE_READ_RESPONSE = 0x62
    }
}

/** Byte helpers for decoders. All return null when the answer is too short. */
internal object Bytes {
    fun u8(d: IntArray, i: Int): Int? = d.getOrNull(i)

    fun s8(d: IntArray, i: Int): Int? = d.getOrNull(i)?.let { if (it >= 0x80) it - 0x100 else it }

    fun u16(d: IntArray, i: Int): Int? = if (i + 1 < d.size) d[i] * 256 + d[i + 1] else null

    fun s16(d: IntArray, i: Int): Int? = u16(d, i)?.let { if (it >= 0x8000) it - 0x10000 else it }

    fun u32(d: IntArray, i: Int): Long? = if (i + 3 < d.size) {
        (d[i].toLong() shl 24) or (d[i + 1].toLong() shl 16) or (d[i + 2].toLong() shl 8) or d[i + 3].toLong()
    } else {
        null
    }
}

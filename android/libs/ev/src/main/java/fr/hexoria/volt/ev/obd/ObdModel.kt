package fr.hexoria.volt.ev.obd

/** A battery or fuel value VoltNav knows how to name. Each profile says which ones its car exposes. */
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

    /** Tank level as the engine computer reports it: % of the tank, not litres. */
    FUEL_LEVEL("%"),

    /** Fuel burnt now, engine stopped included (0). */
    FUEL_RATE("L/h"),

    /** SAE J1979 fuel type code: only used to notice that the adapter sits in another car ([StandardObd]). */
    FUEL_TYPE(""),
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
 * @param decode receives the data bytes after the echoed identifier (index 0 = byte A); returns null if a byte is
 * missing.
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
 * One read-only request and the values in its answer: UDS "read data by identifier" (service 0x22) by default, or
 * [Service.CURRENT_DATA], the standard OBD2 service 01.
 *
 * @param txHeader CAN id we send to (ATSH), [rxHeader] the id the ECU answers from (ATCRA).
 * @param did identifier in hex: 2 bytes for service 22, 1 byte (PID) for service 01.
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
    val service: Service = Service.READ_BY_ID,
) {
    /** The two read services VoltNav uses; [answer] is the first byte of a positive answer (service + 0x40). */
    enum class Service(val code: String, val idBytes: Int, val answer: Int) {
        CURRENT_DATA("01", 1, 0x41),
        READ_BY_ID("22", 2, 0x62),
    }

    init {
        require(did.matches(Regex("^[0-9A-F]{${2 * service.idBytes}}$"))) { "Bad identifier for $service: $did" }
    }

    /** Text sent to the adapter. Always a read, checked again by [Elm327.requireAllowed]. */
    val command: String get() = service.code + did + if (multiFrame) "" else "1"

    /** Data bytes after the echoed identifier, or null when [payload] is not the positive answer to this request. */
    fun dataBytes(payload: ByteArray): IntArray? {
        val u = payload.map { it.toInt() and 0xFF }
        val echo = listOf(service.answer) + did.chunked(2).map { it.toInt(16) }
        return if (u.take(echo.size) == echo) u.drop(echo.size).toIntArray() else null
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

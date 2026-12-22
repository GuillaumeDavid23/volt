package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.garage.FuelType

/**
 * Standard OBD2 parameters (service 01, SAE J1979 / ISO 15031-5) of a car with an engine. The formulas are the same
 * for every make, but each car chooses which parameters it has: it is asked first ([SupportedPids]), and a parameter
 * it does not declare is never requested nor replaced by a guess. Sources in docs/volt/OBD2.md.
 */
object StandardObd {
    const val PID_LEVEL = 0x2F
    const val PID_FUEL_TYPE = 0x51
    const val PID_RATE = 0x5E

    /** SAE J1979 fuel type codes. The others (gas, bi-fuel, hybrids) are too loosely used to conclude anything. */
    const val CODE_PETROL = 1
    const val CODE_DIESEL = 4

    /** Engine computer, physical address on 11-bit CAN (ISO 15765-4). */
    private const val ENGINE_TX = "7E0"
    private const val ENGINE_RX = "7E8"
    private const val POLL_LEVEL_MS = 30_000L

    /** Also what is probed when the car falls silent, so it cannot be rare. */
    private const val POLL_MAP_MS = 30_000L
    private const val MAX_LEVEL = 100.0

    /** 200 L/h is far above any car; the parameter itself goes to 3 277. */
    private const val MAX_RATE = 200.0
    private const val BYTE_MAX = 255.0
    private const val RATE_SCALE = 20.0
    private val SOURCES = listOf("SAE J1979, table published by Wikipedia (OBD-II PIDs)")

    private fun request(pid: Int, intervalMs: Long, signal: ObdSignalDef? = null): ObdRequest {
        val id = pid.toString(16).uppercase().padStart(2, '0')
        return ObdRequest(
            "std-$id",
            ENGINE_TX,
            ENGINE_RX,
            id,
            multiFrame = false,
            intervalMs,
            listOfNotNull(signal),
            ObdRequest.Service.CURRENT_DATA,
        )
    }

    private fun def(signal: Signal, max: Double, decode: (IntArray) -> Double?) =
        ObdSignalDef(signal, PidConfidence.SINGLE_SOURCE, 0.0..max, SOURCES, decode = decode)

    @JvmField
    val PROFILE = ObdVehicleProfile(
        id = "standard-fuel",
        displayName = "Standard OBD2 (petrol, diesel, hybrid)",
        generationNote = "Service 01 only, 11-bit CAN at 500 kbit/s (most cars sold in Europe since about 2008).",
        energyProfile = null,
        init = listOf("ATWS", "ATE0", "ATL0", "ATS0", "ATH1", "ATCAF1", "ATSP6", "ATAT1"),
        requests = listOf(
            request(0, POLL_MAP_MS),
            request(SupportedPids.BLOCK, ObdProfiles.POLL_RARE_MS),
            request(2 * SupportedPids.BLOCK, ObdProfiles.POLL_RARE_MS),
            request(
                PID_LEVEL,
                POLL_LEVEL_MS,
                def(Signal.FUEL_LEVEL, MAX_LEVEL) { d -> Bytes.u8(d, 0)?.let { it * MAX_LEVEL / BYTE_MAX } },
            ),
            request(
                PID_RATE,
                ObdProfiles.POLL_ENERGY_MS,
                def(Signal.FUEL_RATE, MAX_RATE) { d -> Bytes.u16(d, 0)?.div(RATE_SCALE) },
            ),
            request(
                PID_FUEL_TYPE,
                ObdProfiles.POLL_RARE_MS,
                def(Signal.FUEL_TYPE, BYTE_MAX) { d -> Bytes.u8(d, 0)?.toDouble() },
            ),
        ),
    )

    /** The car on the other side of the adapter cannot be this vehicle: its engine burns the other fuel. */
    fun isAnotherCar(code: Int, fuel: FuelType): Boolean = when (code) {
        CODE_PETROL -> fuel == FuelType.DIESEL
        CODE_DIESEL -> fuel != FuelType.DIESEL
        else -> false
    }
}

/**
 * What a car says it supports: parameters 00, 20 and 40 each answer 4 bytes, one bit for each of the 32 parameters
 * that follow, highest bit first (SAE J1979).
 */
internal class SupportedPids {
    private val maps = java.util.concurrent.ConcurrentHashMap<Int, Long>()

    val known: Boolean get() = maps.isNotEmpty()

    fun clear() = maps.clear()

    /** Keeps the list in [data] when [request] asked for one; false for any other request. */
    fun answered(request: ObdRequest, data: IntArray): Boolean {
        val pid = pid(request)?.takeIf { it % BLOCK == 0 } ?: return false
        maps[pid] = Bytes.u32(data, 0) ?: return false
        return true
    }

    /** Whether [request] may be sent: always outside service 01, else once the car declared it. */
    fun allows(request: ObdRequest): Boolean {
        val pid = pid(request) ?: return true
        return pid == 0 || declared(pid) == true
    }

    /** Asleep: probe with the first request only, the others would just add NO DATA lines. */
    fun candidates(profile: ObdVehicleProfile, asleep: Boolean): List<ObdRequest> =
        if (asleep) profile.requests.take(1) else profile.requests.filter(::allows)

    /** The car answered, and [request] is not in its list. */
    fun denies(request: ObdRequest): Boolean = pid(request)?.let { it != 0 && declared(it) == false } == true

    /** Null while the list that would hold [pid] was not read. A missing list denies what it would have held. */
    private fun declared(pid: Int): Boolean? {
        val from = (pid - 1) / BLOCK * BLOCK
        if (from > 0 && declared(from) == false) return false
        return maps[from]?.let { it shr (BLOCK - (pid - from)) and 1L == 1L }
    }

    private fun pid(request: ObdRequest): Int? =
        request.did.takeIf { request.service == ObdRequest.Service.CURRENT_DATA }?.toInt(16)

    companion object {
        const val BLOCK = 0x20
    }
}

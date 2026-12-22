package fr.hexoria.volt.ev.obd

import java.io.IOException
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Fake ELM327 adapter plugged into a fake car, so the whole OBD chain (queue, parser, decoders, reconnection, lab)
 * runs without hardware. Its readings must be published with DataOrigin.SIMULATED: they are never a measure.
 *
 * Answers are built from [state] with the inverse of each profile's documented formula, in the exact frame format of
 * a real adapter (headers on, spaces off, ISO-TP multi-frame for Hyundai).
 */
class SimulatedElm327(
    private val profile: ObdVehicleProfile,
    @Volatile var scenario: Scenario = Scenario.NORMAL,
    private val latencyMs: Long = 40,
    private val sleeper: (Long) -> Unit = Thread::sleep,
    private val driveKw: Double = 0.0,
    private val clock: () -> Long = System::currentTimeMillis,
) : ObdTransport {
    private var lastDriveMs = clock()

    enum class Scenario {
        /** Car on, answers everything. */
        NORMAL,

        /** Car off: the BMS answers NO DATA. */
        ASLEEP,

        /** One answer in three is garbage, a timeout or a negative response. */
        FLAKY,

        /** The link drops every 37 exchanges. */
        DROPS,

        /**
         * Every 4th read times out and its answer arrives late, in place of the next answer, until [drain] is
         * called: a desynchronised adapter.
         */
        LATE,
    }

    /** Values the fake car reports. Edit them from tests or let [drive] change them. */
    @Suppress("LongParameterList") // One value per thing a car can report, all with a default.
    class State(
        @Volatile var socPercent: Double = 64.0,
        @Volatile var sohPercent: Double = 96.5,
        @Volatile var packVoltageV: Double = 352.0,
        @Volatile var packCurrentA: Double = 18.0,
        @Volatile var batteryTempC: Double = 17.0,
        @Volatile var usableKwh: Double = 46.3,
        @Volatile var fuelPercent: Double = 62.0,
        @Volatile var fuelLh: Double = 5.0,
        /** Standard parameters the fake car declares; the others answer NO DATA, as a real one. */
        @Volatile var pids: Set<Int> = setOf(StandardObd.PID_LEVEL, StandardObd.PID_FUEL_TYPE, StandardObd.PID_RATE),
    )

    val state = State(usableKwh = profile.energyProfile?.usableCapacityKwh ?: DEFAULT_USABLE_KWH)

    override val description: String = "Simulator (${profile.id})"

    private var open = false
    private var header = ""
    private var count = 0

    override fun open() {
        pendingLate = null // a new link starts clean
        sleeper(latencyMs * 5)
        open = true
        count = 0
    }

    override fun close() {
        open = false
    }

    /** Drains the battery as if driving for [seconds] at [kw]. */
    fun drive(seconds: Double, kw: Double = 14.0) {
        state.socPercent = (state.socPercent - kw * seconds / 3600 / state.usableKwh * 100).coerceIn(0.0, 100.0)
        state.packCurrentA = kw * 1000 / state.packVoltageV
    }

    override fun exchange(command: String, timeoutMs: Long): String {
        if (!open) throw IOException("Simulator closed")
        sleeper(latencyMs)
        count++
        if (scenario == Scenario.DROPS && count % DROP_EVERY == 0) {
            open = false
            throw IOException("Simulated link loss")
        }
        val cmd = command.uppercase().replace(" ", "")
        if (cmd.startsWith("AT")) return at(cmd)
        if (scenario == Scenario.FLAKY && count % FLAKY_EVERY == 0) {
            when ((count / FLAKY_EVERY) % 3) {
                0 -> throw ObdTimeoutException("Simulated timeout after $command")
                1 -> return "STOPPED\r\r>"
                else -> return rx + "037F2231\r\r>"
            }
        }
        if (scenario == Scenario.ASLEEP) return "NO DATA\r\r>"
        if (driveKw > 0) {
            val now = clock()
            drive((now - lastDriveMs) / 1000.0, driveKw)
            lastDriveMs = now
        }
        val answer = answer(cmd) ?: return "NO DATA\r\r>"
        return if (scenario == Scenario.LATE) late(answer, command) else answer
    }

    private fun answer(cmd: String): String? {
        val request =
            profile.requests.firstOrNull { cmd.startsWith(it.service.code + it.did) && has(it) } ?: return null
        val standard = request.service == ObdRequest.Service.CURRENT_DATA
        val payload = intArrayOf(request.service.answer) + request.did.chunked(2).map { it.toInt(16) } +
            if (standard) standard(request.did.toInt(16)) else data(request)
        return frames(request.rxHeader, payload) + "\r>"
    }

    /** [Scenario.LATE]: returns the answer left over from the previous command, keeps this one for later. */
    private fun late(answer: String, command: String): String {
        val late = pendingLate
        pendingLate = answer
        if (count % LATE_EVERY == 0) throw ObdTimeoutException("Simulated timeout after $command, answer comes late")
        if (late == null) pendingLate = null
        return late ?: answer
    }

    private var pendingLate: String? = null

    /** Number of [drain] calls, for tests. */
    var drains = 0
        private set

    override fun drain(maxMs: Long) {
        drains++
        pendingLate = null
    }

    private var rx = ""

    private fun at(cmd: String): String {
        when {
            cmd == "ATZ" || cmd == "ATWS" -> return "\r\rELM327 v1.5 (simulated)\r\r>"
            cmd == "ATI" -> return "ELM327 v1.5 (simulated)\r\r>"
            cmd == "ATRV" -> return "12.6V\r\r>"
            cmd.startsWith("ATSH") -> header = cmd.substring(4)
            cmd.startsWith("ATCRA") -> rx = cmd.substring(5)
        }
        return "OK\r\r>"
    }

    private fun standard(pid: Int): IntArray = when (pid) {
        StandardObd.PID_LEVEL -> intArrayOf((state.fuelPercent * 255 / 100).roundToInt())
        StandardObd.PID_FUEL_TYPE -> intArrayOf(StandardObd.CODE_PETROL)
        StandardObd.PID_RATE -> u16((state.fuelLh * 20).roundToInt())
        else -> pidMap(pid)
    }

    private fun has(request: ObdRequest): Boolean {
        if (request.service != ObdRequest.Service.CURRENT_DATA) return true
        val pid = request.did.toInt(16)
        return pid == 0 || pid in state.pids || (pid % SupportedPids.BLOCK == 0 && state.pids.any { it > pid })
    }

    private fun pidMap(from: Int): IntArray {
        var bits = 0L
        val declared =
            state.pids + setOf(SupportedPids.BLOCK, 2 * SupportedPids.BLOCK).filter { b -> state.pids.any { it > b } }
        declared.filter { it in from + 1..from + SupportedPids.BLOCK }
            .forEach { bits = bits or (1L shl (SupportedPids.BLOCK - (it - from))) }
        return u32(bits)
    }

    /** Data bytes after the echoed identifier, inverse of the formulas in [ObdProfiles]. */
    private fun data(request: ObdRequest): IntArray = when (request.did) {
        "D410" -> u16((state.socPercent * 512).toInt())

        "D815" -> u16((state.packVoltageV * 16).toInt())

        "D816" -> u32(((state.packCurrentA + 1200) * 64).toLong())

        "D877" -> intArrayOf((state.batteryTempC + 40).toInt() and 0xFF)

        "D865" -> u16((state.socPercent / 100 * state.usableKwh * 64).toInt())

        "D860" -> intArrayOf(0) + u16((state.sohPercent * 16).toInt())

        "0101" -> IntArray(HKMC_0101_LEN).also { d ->
            d[4] = (state.socPercent * 2).toInt() and 0xFF
            put16(d, 10, (state.packCurrentA * 10).toInt())
            put16(d, 12, (state.packVoltageV * 10).toInt())
            d[14] = (state.batteryTempC.toInt() + 1) and 0xFF
            d[15] = (state.batteryTempC.toInt() - 1) and 0xFF
        }

        "0105" -> IntArray(HKMC_0105_LEN).also { d ->
            put16(d, 25, (state.sohPercent * 10).toInt())
            d[31] = (state.socPercent * 2).toInt() and 0xFF
        }

        else -> IntArray(0)
    }

    private fun u16(v: Int) = intArrayOf((v shr 8) and 0xFF, v and 0xFF)

    private fun u32(v: Long) = intArrayOf(
        ((v shr 24) and 0xFF).toInt(),
        ((v shr 16) and 0xFF).toInt(),
        ((v shr 8) and 0xFF).toInt(),
        (v and 0xFF).toInt(),
    )

    private fun put16(d: IntArray, i: Int, v: Int) {
        d[i] = (v shr 8) and 0xFF
        d[i + 1] = v and 0xFF
    }

    companion object {
        private const val DROP_EVERY = 37
        private const val FLAKY_EVERY = 3
        private const val LATE_EVERY = 4
        private const val HKMC_0101_LEN = 59
        private const val HKMC_0105_LEN = 42
        private const val DEFAULT_USABLE_KWH = 50.0

        /** ISO-TP frames as an ELM327 prints them with ATH1 ATS0 ATCAF1. */
        @JvmStatic
        fun frames(rxHeader: String, payload: IntArray): String {
            fun hex(b: Int) = String.format(Locale.ROOT, "%02X", b)
            if (payload.size <= SINGLE_FRAME_MAX) {
                return rxHeader + hex(payload.size) + payload.joinToString("") { hex(it) } + "\r"
            }
            val sb = StringBuilder()
            sb.append(rxHeader).append(hex(0x10 or (payload.size shr 8))).append(hex(payload.size and 0xFF))
            payload.take(FIRST_FRAME_DATA).forEach { sb.append(hex(it)) }
            sb.append('\r')
            payload.drop(FIRST_FRAME_DATA).chunked(CONSECUTIVE_FRAME_DATA).forEachIndexed { i, chunk ->
                sb.append(rxHeader).append(hex(0x20 or ((i + 1) and 0x0F)))
                chunk.forEach { sb.append(hex(it)) }
                repeat(CONSECUTIVE_FRAME_DATA - chunk.size) { sb.append("AA") } // padding, as real ECUs do
                sb.append('\r')
            }
            return sb.toString()
        }

        private const val SINGLE_FRAME_MAX = 7
        private const val FIRST_FRAME_DATA = 6
        private const val CONSECUTIVE_FRAME_DATA = 7
    }
}

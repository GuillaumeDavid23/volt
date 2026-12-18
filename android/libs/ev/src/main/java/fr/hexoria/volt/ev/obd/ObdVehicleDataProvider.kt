package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.BaseVehicleDataProvider
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.TelemetrySource
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Byte link to an ELM327 adapter (Bluetooth Classic SPP, BLE GATT, or the simulator). Blocking calls. */
interface ObdTransport {
    /** Short adapter description for the log, without its address. */
    val description: String get() = javaClass.simpleName

    /** @throws IOException when the link cannot be opened. */
    fun open()

    /**
     * Send one command and return the raw text up to the '>' prompt. Implementations drop any late bytes left from
     * an earlier command before sending.
     *
     * @throws ObdTimeoutException when no prompt arrives in time, [IOException] on link loss.
     */
    fun exchange(command: String, timeoutMs: Long): String

    /**
     * Resynchronises after a timeout or an interrupted command: discards whatever the adapter still sends (a late
     * answer, the end of a fragment) for up to [maxMs], so it cannot be read as the answer to the next command.
     */
    fun drain(maxMs: Long) = Unit

    fun close()
}

/** The adapter did not answer in time. The link may still be usable. */
class ObdTimeoutException(message: String) : IOException(message)

/** The provider itself gave up the link for [reason] (too many failures, permission withdrawn). */
class ObdLinkLossException(val reason: LinkLossReason, message: String, cause: Throwable? = null) :
    IOException(message, cause)

/** One decoded value, with everything the UI needs to present it honestly. */
data class ObdReading(
    val signal: Signal,
    val value: Double,
    val timestampMs: Long,
    val confidence: PidConfidence,
    val origin: DataOrigin,
    val requestId: String,
)

/** Counters shown in the OBD lab. */
data class ObdStats(
    val exchanges: Int = 0,
    val validAnswers: Int = 0,
    val noData: Int = 0,
    val invalidAnswers: Int = 0,
    val timeouts: Int = 0,
    val reconnections: Int = 0,
    val adapterVersion: String? = null,
    val adapterVoltage: String? = null,
    val lastError: String? = null,
    val lastValidMs: Long? = null,
    val linkUpSinceMs: Long? = null,
)

/**
 * Reads battery values through an ELM327 adapter, for any [ObdVehicleProfile].
 *
 * Requests run one at a time from a single thread (the adapter cannot interleave them), each at its own interval.
 * Only service 0x22 reads and adapter-local AT commands are sent, all checked by [Elm327.requireAllowed].
 *
 * - Car asleep (every answer is NO DATA or a bus error): state [ConnectionState.VEHICLE_ASLEEP], last reading kept
 *   with its age, one probe every [ASLEEP_PROBE_MS] for [SLEEP_GRACE_MS] (a car switched off and on again). Then
 *   polling STOPS: the link is closed and nothing at all is sent ([dormancy]) until [wake]: navigation starts, the
 *   phone starts moving at driving speed ([active]), or the driver asks in the OBD lab. Spaced probes could still
 *   wake the car's ECUs and drain the 12 V battery; no probe cannot.
 * - Timeouts and garbage: logged and counted; [MAX_CONSECUTIVE_FAILURES] in a row reopen the link.
 * - Link loss: reconnect with an exponential backoff, from 2 s to 60 s. Without navigation or driving, polling stops
 *   after [MAX_IDLE_LINK_ATTEMPTS] failed attempts in a row, until [wake] (Bluetooth switched on, driving...).
 *
 * Navigation only receives the profile's [ObdVehicleProfile.navigationSoc] when it is validated on the vehicle, either
 * in the code ([PidConfidence.VEHICLE_VALIDATED]) or by the driver in the OBD lab ([navigationApproved]). Simulated
 * readings always flow, tagged SIMULATED. Every value still reaches [readings] and [recorder] for the lab.
 */
class ObdVehicleDataProvider @JvmOverloads constructor(
    private val transport: ObdTransport,
    val profile: ObdVehicleProfile,
    private val origin: DataOrigin = DataOrigin.MEASURED,
    val log: ObdLog = ObdLog(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleeper: ((Long) -> Unit)? = null,
) : BaseVehicleDataProvider() {
    private val asleepProbeMs = ASLEEP_PROBE_MS

    @Volatile
    private var asleepSinceMs: Long? = null

    /** Why polling is stopped, or null while it runs. Nothing is sent to the adapter while it is set. */
    enum class Dormancy { VEHICLE_ASLEEP, LINK_UNAVAILABLE }

    @Volatile
    var dormancy: Dormancy? = null
        private set

    private var failedLinkAttempts = 0

    /**
     * Set by the app while navigation runs or the phone moves at driving speed. Turning it on wakes a stopped poller:
     * the car is probably on. While it is on, a lost link is retried without limit.
     */
    @Volatile
    var active: Boolean = false
        set(value) {
            val rising = value && !field
            field = value
            if (rising) wake("navigation or driving started")
        }

    @Volatile
    private var running = false
    private var thread: Thread? = null
    private var initialised = false
    private var currentEcu: String? = null
    private var consecutiveFailures = 0
    private val nextDue = ConcurrentHashMap<String, Long>()
    private val wakeUp = Object()
    private val readingsMap = ConcurrentHashMap<Signal, ObdReading>()

    /** Which signals of [profile] this car really provides, learnt from its answers (partial compatibility). */
    val availability = SignalAvailability()

    /** Latest value of every signal decoded so far, including those navigation does not use. */
    val readings: Map<Signal, ObdReading> get() = HashMap(readingsMap)

    @Volatile
    var stats = ObdStats()
        private set

    /**
     * Set when the driver confirmed in the OBD lab that this profile's battery level matches the dashboard.
     * Revoking takes effect at once: a battery level published on the strength of the approval is withdrawn.
     */
    @Volatile
    var navigationApproved: Boolean = false
        set(value) {
            synchronized(this) {
                field = value
                if (!value && lastBattery?.trust == DataTrust.APPROVED_BY_DRIVER) {
                    log.event("approval revoked: battery level withdrawn from navigation")
                    invalidate(connectionState)
                }
            }
        }

    /**
     * Automatic check that the remaining energy tracks the battery level on this car ([EnergyCheck]): set by the app
     * with the stored check for this profile and adapter, or a new one. Null: the energy is never sampled.
     */
    @Volatile
    var energyCheck: EnergyCheck? = null

    /** Receives [energyCheck] each time it gains a pair, to store it. Called on the OBD thread. */
    @Volatile
    var onEnergyCheck: ((EnergyCheck) -> Unit)? = null

    /** Usable capacity of the vehicle (new battery), needed by [EnergyCheck.evaluate]; null: energy kept out. */
    @Volatile
    var usableCapacityKwh: Double? = null

    /** Whether the remaining energy read on this car passed [EnergyCheck] and may replace level × capacity. */
    val energyValidated: Boolean
        get() {
            val capacity = usableCapacityKwh ?: return false
            return energyCheck?.evaluate(capacity) == EnergyCheck.Result.VALIDATED
        }

    private var lastEnergySampleMs = Long.MIN_VALUE

    /**
     * Energy integrated from voltage and current ([MeasuredEnergyIntegrator]). The app may share one across providers
     * so a trip keeps its meter when the settings change.
     */
    @Volatile
    var energyIntegrator: MeasuredEnergyIntegrator = MeasuredEnergyIntegrator()

    /** Classified link losses and reconnection times of this source. */
    val linkQuality = LinkQuality()

    /** The single seam for measurements and link events (telemetry); called on the OBD thread. */
    @Volatile
    var measurementListener: ObdMeasurementListener? = null

    /** Receives one CSV line ([ObdCsv]) per decoded value and per link event. Called on the OBD thread. */
    @Volatile
    var recorder: ((String) -> Unit)? = null

    private val session = java.lang.Long.toString(clock(), Character.MAX_RADIX)

    val transportDescription: String get() = transport.description

    override fun start() {
        if (running) return
        running = true
        log.event("start: profile=${profile.id} origin=$origin transport=${transport.description}")
        thread = Thread(::loop, "volt-obd").apply { isDaemon = true }.also { it.start() }
    }

    override fun stop() {
        if (!running) return
        running = false
        thread?.interrupt()
        thread = null
        closeLink()
        log.event("stop")
        linkDown(LinkLossReason.STOPPED, "stop")
        publish(ConnectionState.DISCONNECTED)
    }

    /** Ask every value again now, unless polling is stopped ([dormancy]): only [wake] restarts it. */
    fun pollNow() {
        if (dormancy != null) return
        nextDue.clear()
        synchronized(wakeUp) { wakeUp.notifyAll() }
    }

    /** Restarts a stopped poller ([dormancy]) for [reason], or asks every value again now if it runs. */
    fun wake(reason: String) {
        if (dormancy != null) {
            dormancy = null
            failedLinkAttempts = 0
            if (connectionState == ConnectionState.VEHICLE_ASLEEP) asleepSinceMs = clock() // a new grace period
            log.event("polling resumed: $reason")
            record(ObdCsv.event(clock(), session, profile.id, "polling_resumed", reason))
        }
        nextDue.clear()
        synchronized(wakeUp) { wakeUp.notifyAll() }
    }

    /** Stops every request and closes the link, so the adapter and the car can sleep. Only [wake] undoes it. */
    private fun suspend(why: Dormancy, detail: String) {
        dormancy = why
        closeLink()
        if (why == Dormancy.VEHICLE_ASLEEP) linkDown(LinkLossReason.VEHICLE_ASLEEP, detail)
        log.event("polling stopped (${why.name}): $detail")
        record(ObdCsv.event(clock(), session, profile.id, "polling_stopped", "${why.name}: $detail"))
    }

    private fun loop() {
        var backoffMs = MIN_BACKOFF_MS
        while (running) {
            val failure = try {
                val waitMs = pollOnce() // stopped: sends nothing and waits, woken early by wake()
                backoffMs = MIN_BACKOFF_MS
                pause(waitMs)
                null
            } catch (e: InterruptedException) {
                return
            } catch (e: IOException) {
                e
            } catch (e: SecurityException) {
                // Bluetooth permission revoked while running: same as a lost link, the thread must not die.
                ObdLinkLossException(LinkLossReason.PERMISSION, "permission: ${e.message}", e)
            } ?: continue
            onLinkLost(failure)
            try {
                pause(backoffMs)
            } catch (ie: InterruptedException) {
                return
            }
            backoffMs = minOf(backoffMs * 2, MAX_BACKOFF_MS)
        }
    }

    private fun pause(ms: Long) {
        val s = sleeper
        if (s != null) {
            s(ms)
        } else {
            synchronized(wakeUp) { wakeUp.wait(ms.coerceAtLeast(1)) }
        }
    }

    /** Closes the link after [e]; the next [pollOnce] reopens it. Internal for tests. */
    internal fun onLinkLost(e: IOException) {
        log.error("link lost: ${e.message}")
        val reason = (e as? ObdLinkLossException)?.reason ?: LinkLossReason.LINK_ERROR
        if (!linkDown(reason, e.message)) linkQuality.attemptFailed()
        stats = stats.copy(reconnections = stats.reconnections + 1, lastError = e.message, linkUpSinceMs = null)
        closeLink()
        record(ObdCsv.event(clock(), session, profile.id, "link_lost", e.message))
        publish(ConnectionState.DISCONNECTED)
        failedLinkAttempts++
        if (!active && failedLinkAttempts >= MAX_IDLE_LINK_ATTEMPTS) {
            suspend(Dormancy.LINK_UNAVAILABLE, "$failedLinkAttempts failed attempts without navigation or driving")
        }
    }

    /**
     * Records the loss of an open link (nothing if it was not up: a failed reopen is not a loss), classified with
     * whether the car was moving. Returns whether a loss was recorded.
     */
    private fun linkDown(reason: LinkLossReason, detail: String?): Boolean {
        val now = clock()
        energyIntegrator.interrupt(now)
        if (stats.linkUpSinceMs == null) return false
        stats = stats.copy(linkUpSinceMs = null)
        val event = linkQuality.lost(now, reason, active, connectionState == ConnectionState.VEHICLE_ASLEEP, detail)
        log.event(event.journalText())
        record(
            ObdCsv.event(now, session, profile.id, "link_loss", "${event.kind} ${event.reason} moving=${event.moving}"),
        )
        measurementListener?.let { l -> runCatching { l.onLinkLoss(event) } }
        return true
    }

    private fun closeLink() {
        runCatching { transport.close() }
        initialised = false
        currentEcu = null
        consecutiveFailures = 0
    }

    /**
     * Runs every request that is due, publishes the result and returns how long to wait before the next one.
     * Public for tests.
     *
     * @throws IOException on link loss or after too many consecutive failures.
     */
    fun pollOnce(): Long {
        if (dormancy != null) return DORMANT_WAIT_MS // nothing is ever sent while stopped
        if (!initialised) connect()
        val now = clock()
        val asleep = connectionState == ConnectionState.VEHICLE_ASLEEP
        // Asleep: probe with the first request only, the others would just add NO DATA lines.
        val candidates = if (asleep) profile.requests.take(1) else profile.requests
        // A due time further away than any interval means the wall clock went back: run it now rather than wait.
        val due = candidates.filter { (nextDue[it.id] ?: 0L).let { at -> at <= now || at - now > MAX_INTERVAL_MS } }
        val outcomes = due.map { request ->
            val outcome = execute(request)
            val interval = if (outcome == Outcome.SILENT) asleepProbeMs else request.intervalMs
            nextDue[request.id] = clock() + interval
            outcome
        }
        if (outcomes.isNotEmpty()) updateState(outcomes)
        if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
            throw ObdLinkLossException(
                LinkLossReason.POLL_FAILURES,
                "$consecutiveFailures failed exchanges in a row, reopening the link",
            )
        }
        failedLinkAttempts = 0
        val silentSince = asleepSinceMs
        if (connectionState == ConnectionState.VEHICLE_ASLEEP && silentSince != null &&
            clock() - silentSince >= SLEEP_GRACE_MS
        ) {
            suspend(Dormancy.VEHICLE_ASLEEP, "vehicle silent for ${(clock() - silentSince) / MS_PER_S} s")
            return DORMANT_WAIT_MS
        }
        val next = candidates.minOf { nextDue[it.id] ?: 0L }
        return (next - clock()).coerceIn(MIN_WAIT_MS, asleepProbeMs)
    }

    private fun connect() {
        publish(ConnectionState.CONNECTING)
        log.event("open ${transport.description}")
        transport.open()
        for (cmd in profile.init) {
            val raw = send(cmd)
            if (cmd == "ATWS" || cmd == "ATZ") stats = stats.copy(adapterVersion = answerLine(raw))
        }
        stats = stats.copy(adapterVoltage = answerLine(send("ATRV")))
        initialised = true
        consecutiveFailures = 0
        val upAt = clock()
        stats = stats.copy(linkUpSinceMs = upAt)
        val reconnectMs = linkQuality.up(upAt)
        record(ObdCsv.event(upAt, session, profile.id, "link_up", stats.adapterVersion))
        log.event(
            "adapter ready: ${stats.adapterVersion} ${stats.adapterVoltage}" +
                (reconnectMs?.let { " (reconnected after ${it / MS_PER_S} s)" } ?: ""),
        )
        measurementListener?.let { l -> runCatching { l.onLinkUp(upAt, reconnectMs) } }
    }

    private enum class Outcome { OK, SILENT, INVALID }

    /** The car answered a request with a plausible value within the last [AWAKE_WINDOW_MS]. */
    private fun carAwake(): Boolean = stats.lastValidMs?.let { clock() - it <= AWAKE_WINDOW_MS } == true

    private fun execute(request: ObdRequest): Outcome {
        if (currentEcu != request.txHeader) {
            profile.selectEcu(request).forEach { send(it) }
            currentEcu = request.txHeader
        }
        val raw = try {
            send(request.command, if (request.multiFrame) MULTI_FRAME_TIMEOUT_MS else TIMEOUT_MS)
        } catch (e: ObdTimeoutException) {
            log.error("timeout: ${e.message}", request.command)
            stats = stats.copy(timeouts = stats.timeouts + 1, lastError = "timeout ${request.command}")
            consecutiveFailures++
            transport.drain(DRAIN_MS)
            return Outcome.INVALID
        }
        val kind = Elm327.classify(raw)
        if (kind == ResponseKind.INTERRUPTED) transport.drain(DRAIN_MS)
        return when (kind) {
            ResponseKind.NO_DATA, ResponseKind.BUS_ERROR -> {
                availability.silent(request.signals.map { it.signal }, carAwake())
                stats = stats.copy(noData = stats.noData + 1)
                log.exchange(request.command, raw, kind.name)
                consecutiveFailures = 0
                Outcome.SILENT
            }

            else -> decode(request, raw, kind)
        }
    }

    private fun decode(request: ObdRequest, raw: String, kind: ResponseKind): Outcome {
        val data = Elm327.parsePayload(raw, request.rxHeader)?.let { request.dataBytes(it) }
        if (data == null) {
            val nrc = Elm327.negativeResponseCode(raw)
            val why = if (nrc !=
                null
            ) {
                String.format(Locale.ROOT, "negative response NRC=0x%02X", nrc)
            } else {
                "unparsable (${kind.name})"
            }
            log.exchange(request.command, raw, why)
            if (nrc != null) availability.silent(request.signals.map { it.signal }, carAwake())
            stats = stats.copy(invalidAnswers = stats.invalidAnswers + 1, lastError = "${request.command}: $why")
            consecutiveFailures++
            return Outcome.INVALID
        }
        val now = clock()
        val decoded = mutableListOf<String>()
        var anyValid = false
        for (def in request.signals) {
            val value = def.decode(data)
            if (value == null || !value.isFinite() || value !in def.plausible) {
                availability.answered(def.signal, ok = false)
                decoded += "${def.signal}=INVALID($value)"
                continue
            }
            availability.answered(def.signal, ok = true)
            anyValid = true
            val reading = ObdReading(def.signal, value, now, def.confidence, origin, request.id)
            readingsMap[def.signal] = reading
            record(ObdCsv.reading(reading, session, profile.id, feedsNavigation(reading)))
            measured(reading)
            decoded += "${def.signal}=${String.format(Locale.ROOT, "%.2f", value)}${def.signal.unit}"
        }
        log.exchange(request.command, raw, "data=${hexString(data)} | ${decoded.joinToString(" ")}")
        consecutiveFailures = 0
        return if (anyValid) {
            stats = stats.copy(validAnswers = stats.validAnswers + 1, lastValidMs = now)
            Outcome.OK
        } else {
            stats = stats.copy(invalidAnswers = stats.invalidAnswers + 1, lastError = "${request.command}: implausible")
            Outcome.INVALID
        }
    }

    private fun updateState(outcomes: List<Outcome>) {
        if (outcomes.all { it == Outcome.SILENT }) {
            if (connectionState != ConnectionState.VEHICLE_ASLEEP) {
                asleepSinceMs = clock()
                log.event("vehicle silent: asleep or off")
                record(ObdCsv.event(clock(), session, profile.id, "vehicle_asleep", null))
            }
            publish(ConnectionState.VEHICLE_ASLEEP)
            return
        }
        if (connectionState == ConnectionState.VEHICLE_ASLEEP) {
            nextDue.clear() // woke up: read everything now
            asleepSinceMs = null
        }
        sampleEnergy()
        // Same lock as a revocation, so a level computed just before it is never published after it.
        synchronized(this) { publish(ConnectionState.CONNECTED, navigationBattery()) }
    }

    /** Feeds [energyCheck] with a new energy reading and the level read at the same moment. Real car only. */
    private fun sampleEnergy() {
        if (origin != DataOrigin.MEASURED) return
        val check = energyCheck ?: return
        val energy = readingsMap[Signal.AVAILABLE_ENERGY] ?: return
        val soc = readingsMap[profile.navigationSoc] ?: return
        if (energy.timestampMs == lastEnergySampleMs) return
        if (kotlin.math.abs(soc.timestampMs - energy.timestampMs) > EnergyCheck.PAIR_WINDOW_MS) return
        lastEnergySampleMs = energy.timestampMs
        val next = check.with(soc.value, energy.value)
        if (next == check) return
        val before = usableCapacityKwh?.let(check::evaluate)
        energyCheck = next
        val after = usableCapacityKwh?.let(next::evaluate)
        if (before != after) log.event("energy check: $before -> $after at levels ${next.levels}")
        onEnergyCheck?.let { store ->
            runCatching { store(next) }.onFailure { log.error("energy check: ${it.message}") }
        }
    }

    /** Hands [reading] to the energy integrator and the listener: the one place both are fed. */
    private fun measured(reading: ObdReading) {
        val sample = energyIntegrator.onReading(reading)
        val l = measurementListener ?: return
        runCatching {
            l.onReading(reading)
            sample?.let(l::onPowerSample)
        }.onFailure { log.error("listener: ${it.message}") }
    }

    /** Battery for navigation, only from trusted values read in this cycle. */
    private fun navigationBattery(): BatteryState? {
        val soc = readingsMap[profile.navigationSoc] ?: return null
        if (!feedsNavigation(soc) || soc.timestampMs < clock() - FRESH_IN_CYCLE_MS) return null
        if (!consistent(soc)) return null
        // Other values only once validated in the code, or for the energy by [EnergyCheck] on this car: approving the
        // battery level does not approve them.
        val energyChecked = energyValidated
        fun trusted(signal: Signal) = readingsMap[signal]
            ?.takeIf {
                (
                    it.confidence.validatedOnVehicle || origin == DataOrigin.SIMULATED ||
                        (signal == Signal.AVAILABLE_ENERGY && energyChecked)
                    ) &&
                    soc.timestampMs - it.timestampMs < FRESH_IN_CYCLE_MS
            }
            ?.value
        return BatteryState(
            socPercent = soc.value,
            timestampMs = soc.timestampMs,
            origin = origin,
            energyKwh = trusted(Signal.AVAILABLE_ENERGY),
            sohPercent = trusted(Signal.SOH),
            packVoltageV = trusted(Signal.PACK_VOLTAGE),
            // Current stays out until its sign is checked on the car.
            batteryTempC = trusted(Signal.BATTERY_TEMP_AVG),
            source = if (origin == DataOrigin.SIMULATED) TelemetrySource.SIMULATOR else TelemetrySource.OBD2,
            trust = when {
                origin == DataOrigin.SIMULATED -> DataTrust.SIMULATED
                soc.confidence.validatedOnVehicle -> DataTrust.VALIDATED_ON_VEHICLE
                else -> DataTrust.APPROVED_BY_DRIVER
            },
            vehicleId = profile.vehicleId,
        )
    }

    private var jumpCandidate: Double? = null

    /**
     * A battery level that jumps by more than [MAX_SOC_JUMP_POINTS] from the last published one within a minute is
     * held back until a second read confirms it: a corrupt or misrouted answer must not move the navigation.
     * Charging adds about 1 point a minute at most on these cars, so a real change is confirmed on the next read.
     */
    private fun consistent(soc: ObdReading): Boolean {
        val last = lastBattery
        if (last == null || soc.timestampMs - last.timestampMs > JUMP_WINDOW_MS ||
            kotlin.math.abs(soc.value - last.socPercent) <= MAX_SOC_JUMP_POINTS
        ) {
            jumpCandidate = null
            return true
        }
        val candidate = jumpCandidate
        if (candidate != null && kotlin.math.abs(candidate - soc.value) <= CONFIRM_POINTS) {
            jumpCandidate = null
            return true
        }
        log.error("battery level jump ${last.socPercent} -> ${soc.value}: held until confirmed")
        jumpCandidate = soc.value
        return false
    }

    /** Whether [reading] may reach range, planning and arrival estimates. */
    fun feedsNavigation(reading: ObdReading): Boolean = reading.signal == profile.navigationSoc &&
        (origin == DataOrigin.SIMULATED || reading.confidence.validatedOnVehicle || navigationApproved)

    private fun record(line: String) {
        val r = recorder ?: return
        runCatching { r(line) }.onFailure { log.error("recorder: ${it.message}") }
    }

    private fun send(command: String, timeoutMs: Long = TIMEOUT_MS): String {
        Elm327.requireAllowed(command)
        val raw = transport.exchange(command, timeoutMs)
        stats = stats.copy(exchanges = stats.exchanges + 1)
        if (command.startsWith("AT")) log.exchange(command, raw, null)
        return raw
    }

    private fun answerLine(raw: String) =
        raw.split('\r', '\n').map { it.trim('>', ' ') }.lastOrNull { it.isNotEmpty() && !it.startsWith("AT") }

    companion object {
        const val TIMEOUT_MS = 2_000L
        const val MULTI_FRAME_TIMEOUT_MS = 4_000L
        const val ASLEEP_PROBE_MS = 30_000L

        /** Silent this long (3 probes: at 0, 30 and 60 s) and polling stops until [wake]. */
        const val SLEEP_GRACE_MS = 60_000L

        /** Failed connections in a row (2+4+8+16 s apart) before polling stops, without navigation or driving. */
        const val MAX_IDLE_LINK_ATTEMPTS = 5
        private const val DORMANT_WAIT_MS = 60_000L
        private const val MS_PER_S = 1_000L
        const val MIN_BACKOFF_MS = 2_000L
        const val MAX_BACKOFF_MS = 60_000L
        const val MIN_WAIT_MS = 200L
        const val MAX_CONSECUTIVE_FAILURES = 5
        private const val FRESH_IN_CYCLE_MS = 90_000L

        /** A plausible answer this recent means the car is on: a silent request then says the car lacks it. */
        private const val AWAKE_WINDOW_MS = 2 * 60_000L

        /** Longer than any request interval ([ObdProfiles.POLL_RARE_MS]) and the asleep probe. */
        private const val MAX_INTERVAL_MS = 15 * 60_000L
        private const val MAX_SOC_JUMP_POINTS = 5.0
        private const val CONFIRM_POINTS = 1.0
        private const val JUMP_WINDOW_MS = 60_000L

        /** Longest wait for leftovers after a timeout: a late multi-frame answer ends well within it. */
        private const val DRAIN_MS = 500L
    }
}

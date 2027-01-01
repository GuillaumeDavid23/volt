package fr.hexoria.volt.ev.telemetry

import java.io.File
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Entry point of the test telemetry. Any component publishes with [emit]; nothing else is needed:
 *
 * ```
 * VoltTelemetry.emit(TelemetryTypes.ENERGY_PREDICTION, mapOf("trip" to tripId, "soc_arrival_pct" to 34.0))
 * ```
 *
 * Guarantees for callers (map thread, Android Auto, navigation):
 * - [emit] never blocks and never throws: it checks a flag, applies the sampling interval of the type (and signal,
 *   [SAMPLING_KEY]), and hands the record to a bounded in-memory buffer. A full buffer drops the record and counts it.
 * - When telemetry is off ([active] false, the default), [emit] returns at the first line. Callers that build costly
 *   field maps check [active] first.
 * - Encoding, privacy filtering ([TelemetryPolicy]) and disk writes happen on one low-priority background thread.
 * - Telemetry never feeds back into the app: nothing here changes an energy parameter or a navigation decision.
 *
 * The app ([start] / [stop]) owns the lifecycle, the consent and the upload; see docs/volt/TEST_TELEMETRY.md.
 */
object VoltTelemetry {
    @Volatile
    var active: Boolean = false
        private set

    @Volatile
    private var consent: TelemetryConsent = TelemetryConsent.OFF

    @Volatile
    private var queue: PersistentQueue? = null

    @Volatile
    private var worker: Thread? = null

    @Volatile
    private var clock: () -> Long = System::currentTimeMillis

    @Volatile
    var sessionId: String = ""
        private set

    private val buffer = ArrayBlockingQueue<Pending>(BUFFER_CAPACITY)

    /** Wakes the writer without taking a record out of [buffer]: it does that under [writing] only. */
    private val arrived = Semaphore(0)

    /** Held from the buffer to the disk and the journal: a crash then never misses a record half way. */
    private val writing = Any()
    private val seq = AtomicLong(0)
    private val lastByType = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val sampledOut = AtomicLong(0)
    private val overflowed = AtomicLong(0)
    private val rejected = AtomicLong(0)
    val breadcrumbs = Breadcrumbs()

    @Volatile
    private var breadcrumbsFile: File? = null

    @Volatile
    private var threadCpuMs: () -> Long = { 0L }

    /**
     * Last records of the previous session, read from disk at [start]: what happened before a native crash or a
     * system kill, which no handler in the process could record. Null when there was none.
     */
    @Volatile
    var previousBreadcrumbs: String? = null
        private set

    /** CPU time used so far by the writer thread of this session (ms), to measure what the telemetry costs. */
    @Volatile
    var writerCpuMs: Long = 0L
        private set

    private class Pending(val type: String, val timeMs: Long, val fields: Map<String, Any?>, val seq: Long)

    /**
     * Starts a telemetry session (process start or consent given). [sessionStart] lands as the first record: version,
     * commit, pseudonymous ids, phone and vehicle model.
     */
    @Synchronized
    @Suppress("LongParameterList")
    fun start(
        queue: PersistentQueue,
        consent: TelemetryConsent,
        sessionId: String,
        sessionStart: Map<String, Any?>,
        breadcrumbsFile: File? = null,
        threadCpuMs: () -> Long = { 0L },
        // Last, so callers (tests) can pass the clock as a trailing lambda.
        clock: () -> Long = System::currentTimeMillis,
    ) {
        stop()
        if (!consent.enabled) return
        previousBreadcrumbs = breadcrumbsFile?.let(::readAndDelete)
        this.breadcrumbsFile = breadcrumbsFile
        this.threadCpuMs = threadCpuMs
        writerCpuMs = 0L
        breadcrumbs.clear()
        this.queue = queue
        this.consent = consent
        this.sessionId = sessionId
        this.clock = clock
        seq.set(0)
        lastByType.clear()
        // Drop counters belong to the session they are reported in (session_end).
        sampledOut.set(0)
        overflowed.set(0)
        rejected.set(0)
        buffer.clear()
        active = true
        worker = Thread(::drainLoop, "volt-telemetry").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
            start()
        }
        emit(
            TelemetryTypes.SESSION_START,
            sessionStart + mapOf("consent_version" to consent.version, "location" to consent.location),
        )
    }

    /** Ends the session: writes what is buffered and stops the writer. Records emitted afterwards are ignored. */
    @Synchronized
    fun stop(reason: String = "stop") {
        if (!active) return
        emit(TelemetryTypes.SESSION_END, mapOf("reason" to reason) + counters())
        active = false
        worker?.interrupt()
        try {
            worker?.join(STOP_JOIN_MS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        worker = null
        drainNow()
        queue?.flush()
        queue?.roll()
        queue = null
        // A clean stop leaves no journal: the next session must not take this one for a crash.
        breadcrumbsFile?.delete()
        breadcrumbsFile = null
    }

    /** The levels a tester agreed to; null on a phone set up by hand, or when nothing runs. */
    val levels: Set<ConsentLevel>? get() = consent.levels

    /** Whether records of [type] are wanted now: lets a caller skip building them. */
    fun wants(type: String): Boolean = active && allows(type)

    private fun allows(type: String) = consent.levels.let { l ->
        l == null ||
            ConsentLevels.TYPES[type].orEmpty().any { it in l }
    }

    /** Publishes one record. See the class comment for the guarantees. [timeMs]: when it happened, if not now. */
    fun emit(type: String, fields: Map<String, Any?> = emptyMap(), timeMs: Long? = null) {
        if (!active) return
        if (!TelemetryPolicy.validType(type)) {
            rejected.incrementAndGet()
            return
        }
        if (!allows(type)) return
        val now = timeMs ?: clock()
        val min = TelemetryTypes.minIntervalMs(type)
        if (min > 0) {
            // Per signal when the record names one: an OBD2 cycle reads several PIDs within milliseconds.
            val key = fields[SAMPLING_KEY]?.let { "$type/$it" } ?: type
            val last = lastByType[key]
            if (last != null && now - last in 0 until min) {
                sampledOut.incrementAndGet()
                return
            }
            lastByType[key] = now
        }
        if (buffer.offer(Pending(type, now, fields, seq.incrementAndGet()))) {
            arrived.release()
        } else {
            overflowed.incrementAndGet()
        }
    }

    /**
     * Writes a crash record synchronously, on the crashing thread, with the last [breadcrumbs]. Called from the
     * uncaught exception handler before the process dies; the next start uploads it.
     */
    fun crash(threadName: String, error: Throwable, extra: Map<String, Any?> = emptyMap()) {
        if (!active) return
        val q = queue ?: return
        drainNow()
        val fields = LinkedHashMap<String, Any?>()
        fields["thread"] = threadName
        fields["exception"] = error.javaClass.name
        fields["message"] = error.message
        fields["stack"] = error.stackTraceToString()
        fields["breadcrumbs"] = breadcrumbs.snapshot().joinToString("\n")
        fields.putAll(extra)
        write(q, Pending(TelemetryTypes.CRASH, clock(), fields, seq.incrementAndGet()))
        q.flush()
    }

    /** Drop counters, also sent in [TelemetryTypes.QUEUE] and [TelemetryTypes.SESSION_END] records. */
    fun counters(): Map<String, Any?> = mapOf(
        "sampled_out" to sampledOut.get(),
        "overflowed" to overflowed.get(),
        "rejected" to rejected.get(),
        "dropped_full" to (queue?.droppedRecords ?: 0L),
    )

    private fun drainLoop() {
        var lastFlush = clock()
        var savedVersion = -1L
        val cpuAtStart = threadCpuMs()
        while (active) {
            try {
                if (arrived.tryAcquire(FLUSH_MS, TimeUnit.MILLISECONDS)) {
                    arrived.drainPermits() // before the records: one that comes meanwhile wakes the writer again
                    drainNow()
                }
            } catch (e: InterruptedException) {
                break
            }
            val now = clock()
            if (now - lastFlush >= FLUSH_MS) {
                queue?.flush()
                if (breadcrumbs.version != savedVersion) {
                    savedVersion = breadcrumbs.version
                    saveBreadcrumbs()
                }
                writerCpuMs = threadCpuMs() - cpuAtStart
                lastFlush = now
            }
        }
    }

    /** Persistent ring of the last records (written at most every [FLUSH_MS]), read back by the next session. */
    private fun saveBreadcrumbs() {
        val file = breadcrumbsFile ?: return
        @Suppress("SwallowedException")
        try {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(breadcrumbs.snapshot().joinToString("\n"))
            tmp.renameTo(file)
        } catch (e: IOException) {
            // The journal is a diagnostic aid: a full disk must not stop the telemetry.
        }
    }

    @Suppress("SwallowedException")
    private fun readAndDelete(file: File): String? = try {
        if (file.exists()) file.readText().ifEmpty { null }.also { file.delete() } else null
    } catch (e: IOException) {
        null
    }

    private fun drainNow() {
        val q = queue ?: return
        synchronized(writing) {
            while (true) write(q, buffer.poll() ?: break)
        }
    }

    private fun write(q: PersistentQueue, p: Pending) {
        @Suppress("TooGenericExceptionCaught", "SwallowedException")
        try {
            val allowed = consent.levels.let { if (it == null) p.fields else ConsentLevels.keep(p.type, p.fields, it) }
                ?: return
            val clean = TelemetryPolicy.sanitize(allowed, consent.location)
            val record = LinkedHashMap<String, Any?>(clean.size + RECORD_HEADER)
            record["id"] = "$sessionId:${p.seq}"
            record["sid"] = sessionId
            record["seq"] = p.seq
            record["t"] = p.timeMs
            record["type"] = p.type
            record["f"] = clean
            q.append(Json.write(record))
            if (p.type != TelemetryTypes.CRASH) breadcrumbs.add(p.timeMs, p.type, summary(told(p.type, clean)))
        } catch (e: RuntimeException) {
            // A caller's odd value must never take the app down.
            rejected.incrementAndGet()
        }
    }

    /** The journal leaves with a crash, under the technical level: of a tester it holds only what that level covers. */
    private fun told(type: String, clean: Map<String, Any?>): Map<String, Any?> =
        if (consent.levels == null) clean else ConsentLevels.keep(type, clean, setOf(ConsentLevel.TECH)).orEmpty()

    private fun summary(fields: Map<String, Any?>): String =
        fields.entries.take(SUMMARY_FIELDS).joinToString(" ") { "${it.key}=${it.value}" }

    private const val BUFFER_CAPACITY = 4_096

    /** A record with this field is sampled per value of it (`obd_sample` per signal), others per type. */
    const val SAMPLING_KEY = "signal"
    private const val FLUSH_MS = 2_000L
    private const val STOP_JOIN_MS = 1_000L
    private const val RECORD_HEADER = 6
    private const val SUMMARY_FIELDS = 6
}

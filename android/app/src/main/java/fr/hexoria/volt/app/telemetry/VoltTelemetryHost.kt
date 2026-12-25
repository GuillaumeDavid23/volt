package fr.hexoria.volt.app.telemetry

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.Location
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Base64
import android.view.Window
import app.organicmaps.BuildConfig
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.location.LocationListener
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.diagnostics.VoltDiagnostics
import fr.hexoria.volt.app.ui.home.VoltPlaceStore
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.places.ShortcutKind
import fr.hexoria.volt.ev.telemetry.ConsentLevel
import fr.hexoria.volt.ev.telemetry.ConsentLevels
import fr.hexoria.volt.ev.telemetry.CrashReportFiles
import fr.hexoria.volt.ev.telemetry.CrashReportSender
import fr.hexoria.volt.ev.telemetry.CrashSendOutcome
import fr.hexoria.volt.ev.telemetry.ExitFiles
import fr.hexoria.volt.ev.telemetry.FrameStats
import fr.hexoria.volt.ev.telemetry.PersistentQueue
import fr.hexoria.volt.ev.telemetry.Pseudonym
import fr.hexoria.volt.ev.telemetry.TelemetryTypes
import fr.hexoria.volt.ev.telemetry.TelemetryUploader
import fr.hexoria.volt.ev.telemetry.TraceGuard
import fr.hexoria.volt.ev.telemetry.TracePoint
import fr.hexoria.volt.ev.telemetry.VoltTelemetry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

/**
 * App side of the test telemetry (docs/volt/TEST_TELEMETRY.md): consent, session, upload, and the collectors that
 * need Android (position, frames, memory, Android Auto, exit history). Producers elsewhere only call
 * [VoltTelemetry.emit].
 *
 * Exists only in builds where BuildConfig.VOLT_TELEMETRY_ALLOWED is true (debug, playtest); off until the tester
 * turns it on.
 * All work happens on one low-priority background thread, except the location and snapshot reads, which are main
 * thread APIs and cost a map allocation at most once a second.
 */
@Suppress("TooManyFunctions")
object VoltTelemetryHost {
    private const val UPLOAD_PERIOD_S = 60L
    private const val MEMORY_PERIOD_S = 60L
    private const val PERF_PERIOD_S = 10L
    private const val EXIT_SCAN_DELAY_S = 15L
    private const val COST_PERIOD_S = 600L
    private const val HTTP_OK_MIN = 200
    private const val HTTP_OK_MAX = 299
    private const val VEHICLE_PERIOD_MS = 10_000L
    private const val GPS_IDLE_MS = 5_000L
    private const val KB_PER_MB = 1024.0
    private const val MS_PER_S = 1000.0
    private const val BYTES_PER_MB = 1024.0 * 1024.0

    private var app: Application? = null
    private var started = false
    private var uploader: TelemetryUploader? = null
    private var queue: PersistentQueue? = null
    private val frames = FrameStats()
    private val main = Handler(Looper.getMainLooper())
    private var frameThread: HandlerThread? = null
    private var lastFix: Location? = null
    private var lastGpsMs = 0L
    private var carSince = 0L
    private var costBase = longArrayOf(0, 0, 0, 0)

    /** What the settings screen shows: whether it runs, the last success, the last error, what is waiting. */
    data class Status(
        val running: Boolean,
        val lastOkMs: Long,
        val lastError: String,
        val pendingBytes: Long,
        val pendingReports: Int,
        val olderReports: Int,
        val lastCrash: CrashSendOutcome?,
    )

    /** Whether this build may offer telemetry at all (test builds only). */
    @JvmStatic
    val allowed: Boolean get() = BuildConfig.VOLT_TELEMETRY_ALLOWED

    /** From Application.onCreate (VoltAppStart.beforeCore): no native call, no disk read on this thread. */
    @JvmStatic
    fun init(application: Application) {
        if (!allowed || app != null) return
        app = application
        application.registerActivityLifecycleCallbacks(FrameWatcher)
        if (TelemetryPrefs(application).consent.enabled) start()
    }

    /** From VoltAppStart.onCoreReady: the location helper exists. */
    @JvmStatic
    fun onCoreReady(application: Application) {
        if (!allowed) return
        MwmApplication.from(application).locationHelper.addListener(Gps)
        RoutingController.get().addNavigationStateListener { active -> trace(application, active) }
        MapManager.nativeSubscribe(MapDownloads)
    }

    /** Whether the app is shown on a car screen now: a trip record says so. */
    @Volatile
    var carConnected = false
        private set

    /** From AndroidAutoSession.onCreate / onDestroy. */
    @JvmStatic
    fun onCarSession(connected: Boolean) {
        carConnected = connected
        if (!VoltTelemetry.active) return
        val now = System.currentTimeMillis()
        if (connected) {
            carSince = now
            VoltTelemetry.emit(TelemetryTypes.AA_CONNECT, mapOf("nav" to isNavigating()))
        } else {
            VoltTelemetry.emit(
                TelemetryTypes.AA_DISCONNECT,
                mapOf("duration_ms" to if (carSince > 0) now - carSince else null),
            )
            carSince = 0
        }
    }

    /** Applies the settings screen: starts, restarts with the new consent, or stops and deletes the local queue. */
    @Synchronized
    fun apply() {
        val a = app ?: return
        val consent = TelemetryPrefs(a).consent
        if (consent.enabled) {
            stop(clearLocal = false)
            // Records of a level that was withdrawn do not wait for the next upload: they go now.
            consent.levels?.let { kept -> io.execute { queue(a).rewrite { ConsentLevels.refilter(it, kept) } } }
            start()
        } else {
            stop(clearLocal = true)
        }
    }

    /** Sends what is waiting now (settings screen button). [done] runs on the main thread. */
    fun uploadNow(done: (String) -> Unit) {
        if (!started) return done("off")
        io.execute {
            val r = upload(force = true)
            main.post { done(r) }
        }
    }

    fun pendingBytes(): Long = queue?.pendingBytes() ?: 0L

    /** Reads files: call off the main thread. */
    fun status(context: Context): Status {
        val prefs = TelemetryPrefs(context)
        val all = CrashReportFiles.list(VoltDiagnostics.dir(context))
        val unsent = all.filter { it.stem !in prefs.sentReports }
        val since = if (prefs.crashReports) prefs.crashReportsSinceMs else Long.MAX_VALUE
        val newer = unsent.count { (readOrNull(it.text)?.let(CrashReportFiles::exitMs) ?: 0L) >= since }
        return Status(
            started,
            prefs.lastOkMs,
            prefs.lastError,
            pendingBytes(),
            newer,
            unsent.size - newer,
            CrashSendOutcome.decode(prefs.lastCrashOutcome),
        )
    }

    /**
     * Sends the crash reports still on the phone, including those from before the consent (the driver asked for it on
     * the settings screen). [done] gets what the server acknowledged.
     */
    fun sendExistingCrashReports(done: (CrashSendOutcome) -> Unit) {
        val a = app ?: return done(CrashSendOutcome(0, 0, failed = true))
        io.execute {
            val outcome = sendCrashReports(a, includeOlder = true)
            main.post { done(outcome) }
        }
    }

    /** One thread for the whole process: starts, stops and uploads run in order. */
    private val io: ScheduledExecutorService by lazy {
        Executors.newSingleThreadScheduledExecutor { r ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                r.run()
            }, "volt-telemetry-io").apply { isDaemon = true }
        }
    }
    private val tasks = mutableListOf<ScheduledFuture<*>>()

    @Synchronized
    private fun start() {
        val a = app ?: return
        val prefs = TelemetryPrefs(a)
        val consent = prefs.consent
        val first = sessionStart(a, prefs) // VoltVehicle is read on the calling (main) thread, like the screens
        // Disk work (queue folder) off the main thread: Application.onCreate must stay fast.
        io.execute {
            val q = queue(a)
            uploader = TelemetryUploader(
                q,
                { body -> TelemetryHttp.post(prefs.serverUrl, prefs.deviceToken, body) },
                allowed = { started },
            )
            VoltTelemetry.start(
                q,
                consent,
                UUID.randomUUID().toString(),
                first,
                breadcrumbsFile = File(a.filesDir, "telemetry/breadcrumbs.txt"),
                threadCpuMs = SystemClock::currentThreadTimeMillis,
            )
            costBase = costNow()
            main.post(VehicleSampler)
        }
        tasks +=
            io.scheduleWithFixedDelay({ upload(force = false) }, UPLOAD_PERIOD_S, UPLOAD_PERIOD_S, TimeUnit.SECONDS)
        tasks += io.scheduleWithFixedDelay({ memory(a) }, 1, MEMORY_PERIOD_S, TimeUnit.SECONDS)
        tasks += io.scheduleWithFixedDelay(::perf, PERF_PERIOD_S, PERF_PERIOD_S, TimeUnit.SECONDS)
        tasks += io.schedule({ scanExits(a, prefs, consent.grantedAtMs) }, EXIT_SCAN_DELAY_S, TimeUnit.SECONDS)
        tasks += io.scheduleWithFixedDelay(::cost, COST_PERIOD_S, COST_PERIOD_S, TimeUnit.SECONDS)
        started = true
    }

    @Synchronized
    private fun stop(clearLocal: Boolean) {
        main.removeCallbacks(VehicleSampler)
        tasks.forEach { it.cancel(false) }
        tasks.clear()
        if (!started && !clearLocal) return
        started = false
        io.execute {
            VoltTelemetry.stop(if (clearLocal) "consent_off" else "restart")
            uploader = null
            if (clearLocal) app?.let { queue(it).clear() }
        }
    }

    /** The server is away or refuses this phone: the crash reports would fail too. */
    private val FAILED = setOf(TelemetryUploader.Outcome.AUTH_FAILED, TelemetryUploader.Outcome.BACKING_OFF)
    private val crashSender = CrashReportSender()

    /** Its own lock: the main thread must never wait for the network behind [apply]. */
    private val choiceLock = Any()

    private fun queue(a: Context): PersistentQueue =
        queue ?: PersistentQueue(File(a.filesDir, "telemetry/queue")).also { queue = it }

    /** Tells the server what the tester chose, if it does not know yet. Any background thread; true once it knows. */
    fun sendChoice(context: Context): Boolean = synchronized(choiceLock) {
        val prefs = TelemetryPrefs(context)
        val made = prefs.choiceMs
        if (made == 0L || prefs.deviceToken.isEmpty()) return@synchronized true
        val code = TelemetryHttp.postChoice(prefs.serverUrl, prefs.deviceToken, prefs.choice())
        if (code in HTTP_OK_MIN..HTTP_OK_MAX) prefs.choiceSent(made)
        code in HTTP_OK_MIN..HTTP_OK_MAX
    }

    private fun upload(force: Boolean): String {
        val a = app ?: return "off"
        val prefs = TelemetryPrefs(a)
        if (!TelemetryHttp.validUrl(prefs.serverUrl) || prefs.deviceToken.isEmpty()) return "not_configured"
        if (!force && prefs.wifiOnly && metered(a)) return "waiting_wifi"
        // The server applies the choice again to what arrives: it must know it first.
        if (!sendChoice(a)) return TelemetryUploader.Outcome.BACKING_OFF.name
        if (force) uploader?.retryNow() // the tester pressed "Send now": no waiting for the back-off
        val outcome = uploader?.runOnce(rollCurrent = true) ?: return "off"
        // IDLE: nothing was waiting, no request left; the other outcomes come from a request.
        if (outcome != TelemetryUploader.Outcome.IDLE) record(prefs, TelemetryHttp.lastCode)
        if (outcome !in FAILED && (force || crashSender.ready())) sendCrashReports(a, includeOlder = false)
        return outcome.name
    }

    private fun metered(a: Context) =
        a.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false

    private fun record(prefs: TelemetryPrefs, code: Int) {
        val now = System.currentTimeMillis()
        prefs.lastAttemptMs = now
        if (code in HTTP_OK_MIN..HTTP_OK_MAX) {
            prefs.lastOkMs = now
            prefs.lastError = ""
        } else if (code != 0) {
            prefs.lastError = code.toString()
        }
    }

    /**
     * Native crash tombstones, ANRs, system kills and Java crashes recorded by VoltDiagnostics, one request each, with
     * the crash-report consent only. Telemetry thread. Stops at the first failure ([CrashReportSender]); the
     * outcome is kept for the screen when something was tried.
     */
    private fun sendCrashReports(a: Context, includeOlder: Boolean): CrashSendOutcome {
        val prefs = TelemetryPrefs(a)
        if (!started || (!prefs.crashReports && !includeOlder)) return CrashSendOutcome.NONE
        val all = CrashReportFiles.list(VoltDiagnostics.dir(a))
        val pending = CrashReportFiles.pending(all, prefs.sentReports, prefs.crashReportsSinceMs, includeOlder) {
            readOrNull(it.text)?.let(CrashReportFiles::exitMs)
        }
        // Stops as soon as telemetry is turned off: nothing new leaves after the switch.
        val outcome = crashSender.run(
            pending,
            allowed = { started },
            send = { incident ->
                sendOne(prefs, incident)?.let { (code, traced) ->
                    record(prefs, code)
                    CrashReportSender.Reply(TelemetryHttp.classify(code), traced)
                }
            },
            settle = { prefs.sentReports = prefs.sentReports + it.stem },
        )
        if (pending.isNotEmpty()) prefs.lastCrashOutcome = outcome.encode()
        return outcome
    }

    /** HTTP status of one report and whether its trace went with it, or null if its file can no longer be read. */
    private fun sendOne(prefs: TelemetryPrefs, incident: CrashReportFiles.Incident): Pair<Int, Boolean>? {
        val text = readOrNull(incident.text) ?: return null
        val trace = incident.tombstone?.let(::gzipBase64)
        val body = CrashReportFiles.body(
            incident,
            text,
            trace,
            VoltTelemetry.sessionId,
            BuildConfig.VERSION_NAME,
            BuildConfig.VERSION_CODE,
            BuildConfig.VOLT_COMMIT,
            CrashReportFiles.journalFor(CrashReportFiles.exitMs(text), VoltTelemetry.previousBreadcrumbs),
        )
        return TelemetryHttp.postCrashReport(prefs.serverUrl, prefs.deviceToken, body) to (trace != null)
    }

    @Suppress("SwallowedException")
    private fun gzipBase64(f: File): String? = try {
        if (f.length() > CrashReportFiles.MAX_TOMBSTONE_BYTES) {
            null
        } else {
            val out = ByteArrayOutputStream()
            GZIPOutputStream(out).use { it.write(f.readBytes()) }
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
    } catch (e: IOException) {
        null
    }

    /** Bytes sent, requests, CPU of the writer thread and of this thread: what the telemetry itself costs. */
    private fun costNow() = longArrayOf(
        TelemetryHttp.bytesSent.get(),
        TelemetryHttp.requests.get(),
        VoltTelemetry.writerCpuMs,
        SystemClock.currentThreadTimeMillis(),
    )

    private fun cost() {
        val now = costNow()
        val d = LongArray(now.size) { now[it] - costBase[it] }
        costBase = now
        VoltTelemetry.emit(
            TelemetryTypes.QUEUE,
            mapOf(
                "bytes_sent" to d[0],
                "requests" to d[1],
                "cpu_ms" to d[2] + d[3],
                "pending_kb" to (queue?.pendingBytes() ?: 0L) / 1024,
                "period_s" to COST_PERIOD_S,
            ) + VoltTelemetry.counters(),
        )
    }

    private fun sessionStart(a: Context, prefs: TelemetryPrefs): Map<String, Any?> {
        val vehicle = VoltVehicle.snapshot().vehicle
        val garage = VoltGarage.selected(a)
        return mapOf(
            "app_version" to BuildConfig.VERSION_NAME,
            "version_code" to BuildConfig.VERSION_CODE,
            "commit" to BuildConfig.VOLT_COMMIT,
            "build_type" to BuildConfig.BUILD_TYPE,
            "flavor" to BuildConfig.FLAVOR,
            "vehicle" to Pseudonym.of(prefs.salt, "vehicle:" + VoltGarage.telemetryProfile(a, vehicle.id)),
            "vehicle_profile" to VoltGarage.telemetryProfile(a, vehicle.id),
            "vehicle_id" to garage?.id,
            "powertrain" to garage?.powertrain?.name,
            "fuel" to garage?.fuel?.fuel?.name,
            "usable_kwh" to vehicle.usableCapacityKwh.takeIf { garage?.powertrain?.hasBattery != false },
            "install" to Pseudonym.of(prefs.salt, "install"),
            "device_model" to Build.MODEL,
            "android_sdk" to Build.VERSION.SDK_INT,
            "package" to a.packageName,
            "emulator" to isEmulator(),
            "crash_reports" to prefs.crashReports,
        )
    }

    /** Sessions from an emulator are kept apart from real ones on the server. */
    private fun isEmulator(): Boolean {
        val fp = Build.FINGERPRINT.orEmpty()
        return fp.startsWith("generic") || fp.contains("emulator") || Build.HARDWARE in setOf("goldfish", "ranchu") ||
            Build.PRODUCT.orEmpty().contains("sdk_gphone")
    }

    private fun isNavigating(): Boolean = RoutingController.get().isNavigating

    // ---- collectors ----------------------------------------------------------------------------------------------

    /** Writes a position of a tester, without its coordinates when [TraceGuard] hides it. */
    private val guard = TraceGuard { p, visible ->
        // Without the energy level nothing is left of a hidden position: not even its time is written.
        if (!visible && VoltTelemetry.levels?.contains(ConsentLevel.ENERGY) == false) return@TraceGuard
        val place = if (visible) mapOf("lat" to p.lat, "lon" to p.lon) else emptyMap()
        VoltTelemetry.emit(TelemetryTypes.GPS, p.fields.filterKeys { visible || it != "bearing_deg" } + place, p.timeMs)
    }

    private fun trace(context: Context, active: Boolean) {
        if (!active) return guard.finish()
        guard.begin(ShortcutKind.entries.mapNotNull { VoltPlaceStore.get(context, it) }.map { it.lat to it.lon })
    }

    /** A map that could not be downloaded. The region is not said: it would tell where the tester is. */
    private object MapDownloads : MapManager.StorageCallback {
        override fun onStatusChanged(data: List<MapManager.StorageCallbackData>) {
            data.filter { it.isLeafNode && it.newStatus == CountryItem.STATUS_FAILED }.forEach {
                VoltTelemetry.emit(
                    TelemetryTypes.DOWNLOAD_ERROR,
                    mapOf("kind" to "map", "reason" to "core_${it.errorCode}"),
                )
            }
        }

        override fun onProgress(countryId: String, progress: MapManager.Progress) = Unit
    }

    /**
     * Position, speed, altitude, acceleration: 1 s in navigation, 5 s otherwise. A tester of the programme is only
     * followed during guidance, and [TraceGuard] decides which coordinates may be written. Main thread.
     */
    private object Gps : LocationListener {
        override fun onLocationUpdated(location: Location) {
            if (!VoltTelemetry.active) return
            val nav = isNavigating()
            val now = System.currentTimeMillis()
            val levels = VoltTelemetry.levels
            if (!nav && (levels != null || now - lastGpsMs < GPS_IDLE_MS)) return
            val accel = lastFix?.let { acceleration(it, location) }
            lastFix = location
            lastGpsMs = now
            val fields = mapOf(
                "alt_m" to if (location.hasAltitude()) location.altitude else null,
                "speed_mps" to if (location.hasSpeed()) location.speed.toDouble() else null,
                "accel_mps2" to accel,
                "bearing_deg" to if (location.hasBearing()) location.bearing.toDouble() else null,
                "accuracy_m" to if (location.hasAccuracy()) location.accuracy.toDouble() else null,
                "nav" to nav,
            )
            when {
                levels == null -> VoltTelemetry.emit(
                    TelemetryTypes.GPS,
                    mapOf("lat" to location.latitude, "lon" to location.longitude) + fields,
                )

                ConsentLevel.TRACE in levels ->
                    guard.add(TracePoint(now, location.latitude, location.longitude, fields))

                else -> VoltTelemetry.emit(TelemetryTypes.GPS, fields)
            }
        }
    }

    private fun acceleration(prev: Location, cur: Location): Double? {
        if (!prev.hasSpeed() || !cur.hasSpeed() || cur.time <= prev.time) return null
        return (cur.speed - prev.speed) / ((cur.time - prev.time) / MS_PER_S)
    }

    /** Battery as VoltNav sees it (source, trust, estimate), every 10 s. Main thread, like the screens. */
    private object VehicleSampler : Runnable {
        override fun run() {
            if (!VoltTelemetry.active) return
            val s = VoltVehicle.snapshot()
            VoltTelemetry.emit(
                TelemetryTypes.VEHICLE,
                mapOf(
                    "soc_pct" to s.battery?.socPercent,
                    "usable" to s.usable,
                    "status" to s.status,
                    "source" to s.source,
                    "trust" to s.trust,
                    "confidence" to s.confidence,
                    "age_ms" to s.ageMs,
                    "uncertainty_pts" to s.uncertaintyPoints,
                    "range_km" to s.rangeKm,
                    "soh_pct" to s.battery?.sohPercent,
                    "battery_temp_c" to s.battery?.batteryTempC,
                    "outside_temp_c" to s.battery?.outsideTempC,
                    "nav" to isNavigating(),
                ),
            )
            main.removeCallbacks(this) // two choices in a row start it twice
            main.postDelayed(this, VEHICLE_PERIOD_MS)
        }
    }

    private fun perf() {
        val f = frames.drain() ?: return
        VoltTelemetry.emit(TelemetryTypes.PERF, f + ("nav" to isNavigating()))
    }

    private fun memory(a: Context) {
        // Measuring costs: not for a record the choice of the tester would drop.
        if (TelemetryPrefs(a).levels?.contains(ConsentLevel.TECH) == false) return
        val rt = Runtime.getRuntime()
        val battery = a.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            a.getSystemService(PowerManager::class.java)?.currentThermalStatus
        } else {
            null
        }
        VoltTelemetry.emit(
            TelemetryTypes.MEMORY,
            mapOf(
                "pss_mb" to Debug.getPss() / KB_PER_MB,
                "java_heap_mb" to (rt.totalMemory() - rt.freeMemory()) / BYTES_PER_MB,
                "native_heap_mb" to Debug.getNativeHeapAllocatedSize() / BYTES_PER_MB,
                "device_battery_pct" to if (level >= 0 && scale > 0) level * 100.0 / scale else null,
                "charging" to plugged,
                "thermal" to thermal,
                "pending_kb" to (queue?.pendingBytes() ?: 0L) / 1024,
                // Context for leak hunting (ALPHA4_GLOBAL_REVIEW §8): what was alive when the sample was taken.
                "nav" to isNavigating(),
                "car" to fr.hexoria.volt.app.VoltLifecycle.carConnected,
                "natural_voice" to fr.hexoria.volt.app.voice.VoltNavVoice.naturalLoaded,
            ),
        )
    }

    /** Native crashes, ANRs and system kills recorded by VoltDiagnostics since the last scan. */
    private fun scanExits(a: Context, prefs: TelemetryPrefs, consentSinceMs: Long) {
        val files = VoltDiagnostics.dir(a).listFiles { f -> ExitFiles.isExitFile(f.name) } ?: return
        // Exits from before the consent stay on the phone.
        val start = maxOf(prefs.exitWatermarkMs, consentSinceMs)
        val exits = files.sortedBy { it.name }
            .mapNotNull { f -> readOrNull(f)?.let { ExitFiles.parse(it, f.name.removeSuffix(".txt")) } }
            .filter { (it["exit_ms"] as Long) > start }
        val journal = VoltTelemetry.previousBreadcrumbs
        exits.forEach { exit ->
            val crumbs = CrashReportFiles.journalFor(exit["exit_ms"] as Long, journal)
            VoltTelemetry.emit(TelemetryTypes.APP_EXIT, if (crumbs != null) exit + ("breadcrumbs" to crumbs) else exit)
        }
        val watermark = exits.maxOfOrNull { it["exit_ms"] as Long } ?: start
        prefs.exitWatermarkMs = watermark
    }

    @Suppress("SwallowedException")
    private fun readOrNull(f: File): String? = try {
        f.readText()
    } catch (e: IOException) {
        null
    }

    /** Frame durations of the visible activity (API 24+), measured on a background handler. */
    private object FrameWatcher : Application.ActivityLifecycleCallbacks {
        private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            frames.add(metrics.getMetric(android.view.FrameMetrics.TOTAL_DURATION))
        }

        override fun onActivityResumed(activity: Activity) {
            if (!VoltTelemetry.active || Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
            val t = frameThread ?: HandlerThread("volt-telemetry-frames", Process.THREAD_PRIORITY_BACKGROUND)
                .also {
                    it.start()
                    frameThread = it
                }
            runCatching { activity.window.addOnFrameMetricsAvailableListener(listener, Handler(t.looper)) }
        }

        override fun onActivityPaused(activity: Activity) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
            runCatching { activity.window.removeOnFrameMetricsAvailableListener(listener) }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityStarted(activity: Activity) = Unit

        override fun onActivityStopped(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
    }
}

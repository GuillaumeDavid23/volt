package fr.hexoria.volt.app.obd

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.VoltAutoStops
import fr.hexoria.volt.app.VoltDevTools
import fr.hexoria.volt.app.VoltNavBattery
import fr.hexoria.volt.app.VoltTripPrep
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.TripConditions
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.energy.ArrivalCheck
import fr.hexoria.volt.ev.energy.ArrivalJournal
import fr.hexoria.volt.ev.energy.ArrivalTracker
import fr.hexoria.volt.ev.energy.DepartureForecast
import fr.hexoria.volt.ev.energy.LevelReading
import fr.hexoria.volt.ev.energy.OutsideTemperature
import fr.hexoria.volt.ev.energy.PredictionBasis
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Energy lab, "departure vs arrival" (docs/volt/ENERGY_MODEL.md §11): at each guidance start the arrival VoltNav
 * predicts, at the arrival the level found, kept in a small local file the driver can delete. Nothing is sent and
 * nothing changes an estimate; the test telemetry keeps its own records. Debug builds only, like the lab itself.
 * Rules (what counts as measured, the cap, abandoned trips) live in `fr.hexoria.volt.ev.energy.ArrivalCheck`.
 * Main thread; the file is written on [io].
 */
object ArrivalCheckRecorder {
    private const val RETRY_MS = 15_000L
    private const val SPEED_KMH = 50.0
    private const val FILE = "volt/arrival_checks.jsonl"

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val tracker = ArrivalTracker()
    private var app: Context? = null
    private var chargeStops = 0

    @Volatile
    private var cache: List<ArrivalCheck>? = null

    /** From VoltSetup once, after the telemetry. */
    @JvmStatic
    fun install(context: Context) {
        if (app != null || !VoltDevTools.enabled) return
        app = context.applicationContext
        val controller = RoutingController.get()
        controller.addNavigationStateListener { active -> if (active) start() else stop() }
        controller.addRouteBuiltListener { onRouteBuilt() }
        io.execute { load() }
        if (controller.isNavigating) start()
    }

    /** The trips recorded, oldest first. Reads the file on first use. */
    @JvmStatic
    fun checks(): List<ArrivalCheck> = cache ?: load()

    /** The driver types the level read on the dashboard for [check]; false when refused (too late, already known). */
    @JvmStatic
    fun typeArrivalLevel(check: ArrivalCheck, percent: Double): Boolean {
        val typed = check.withManualArrival(percent, System.currentTimeMillis()) ?: return false
        save(ArrivalJournal.replace(checks(), typed))
        return true
    }

    @JvmStatic
    fun clear() {
        cache = emptyList()
        val f = file() ?: return
        io.execute { f.delete() }
    }

    private val capture = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            if (!tracker.wantsForecast(now)) return
            if (!forecast(now)) main.postDelayed(this, RETRY_MS)
        }
    }

    private fun start() {
        val end = RoutingController.get().endPoint
        tracker.started(
            UUID.randomUUID().toString(),
            System.currentTimeMillis(),
            end?.lat ?: Double.NaN,
            end?.lon ?: Double.NaN,
        )
        chargeStops = chargeStopsTotal()
        main.removeCallbacks(capture)
        main.post(capture)
    }

    private fun stop() {
        main.removeCallbacks(capture)
        tracker.stopped()
    }

    private fun onRouteBuilt() {
        if (tracker.pendingTripId == null || !RoutingController.get().isNavigating) return
        RoutingController.get().endPoint?.let { tracker.routeBuilt(it.lat, it.lon) }
        val stops = chargeStopsTotal()
        if (stops != chargeStops) tracker.planChanged()
        chargeStops = stops
    }

    /** Called by VoltArrival just before the guidance ends at the destination. */
    @JvmStatic
    fun onArrived() {
        if (app == null) return
        main.removeCallbacks(capture)
        val now = System.currentTimeMillis()
        val reading = VoltVehicle.snapshot(nowMs = now).battery?.let(::level)
        val check = tracker.arrived(now, reading) ?: return
        save(ArrivalJournal.append(checks(), check))
    }

    /** The prediction the screens give right now; false when not available yet (no level, no route info). */
    private fun forecast(now: Long): Boolean {
        val id = tracker.pendingTripId ?: return true
        val info = runCatching { Framework.nativeGetRouteFollowingInfo() }.getOrNull() ?: return false
        val km = VoltNavBattery.remainingKm(info) ?: return false
        val battery = VoltVehicle.freshBattery(now) ?: return false
        val stops = VoltNavBattery.chargingStopsAheadCount()
        val (central, prudent) = if (stops > 0) {
            val arrivals = VoltTripPrep.lastCheck?.arrivals() ?: return false
            (arrivals.finalCentralPercent ?: return false) to arrivals.finalPrudentPercent
        } else {
            val range = VoltVehicle.arrivalRange(km, info.totalTimeInSeconds.toDouble(), now) ?: return false
            range.centralSocPercent to range.prudentSocPercent
        }
        val (tempC, tempSource) = outside(now)
        return tracker.forecast(
            DepartureForecast(
                tripId = id,
                startedAtMs = tracker.startedAt,
                capturedAtMs = now,
                destination = RoutingController.get().endPoint?.title,
                distanceKm = km,
                departure = level(battery),
                centralPercent = central,
                prudentPercent = prudent,
                plannedStops = stops,
                basis = if (stops > 0) PredictionBasis.CHARGE_PLAN else PredictionBasis.DIRECT,
                engineVersion = VoltVehicle.estimator.engineVersion,
                vehicleId = VoltVehicle.profile.id,
                outsideTempC = tempC,
                outsideSource = tempSource,
            ),
        )
    }

    /** Outside temperature where the car is, as the model resolves it (car sensor, forecast or seasonal default). */
    private fun outside(now: Long): Pair<Double?, String?> {
        val location = app?.let { MwmApplication.from(it).locationHelper.savedLocation } ?: return null to null
        val measured = OutsideTemperature.of(VoltVehicle.freshBattery(now), now)
        val env = VoltVehicle.environment.copy(
            departureMs = now,
            measuredOutsideC = measured?.tempC,
            measuredOutsideAtMs = measured?.atMs,
        )
        val here = RouteSegment(1.0, SPEED_KMH, startS = 0.0, lat = location.latitude, lon = location.longitude)
        val (conditions, source) = env.resolve(here, TripConditions())
        return conditions.outsideTempC to source.name
    }

    private fun level(b: BatteryState) = LevelReading(b.socPercent, b.origin, b.source, b.timestampMs)

    private fun chargeStopsTotal(): Int =
        runCatching { Framework.nativeGetRoutePoints().count { VoltAutoStops.isChargingStop(it) } }.getOrDefault(0)

    private fun file(): File? = app?.let { File(it.filesDir, FILE) }

    @Synchronized
    private fun load(): List<ArrivalCheck> {
        cache?.let { return it }
        val f = file()
        val list = if (f != null && f.exists()) ArrivalJournal.parse(f.readText()) else emptyList()
        cache = list
        return list
    }

    internal fun save(list: List<ArrivalCheck>) {
        cache = list
        val f = file() ?: return
        val text = ArrivalJournal.format(list)
        io.execute {
            f.parentFile?.mkdirs()
            val tmp = File(f.path + ".tmp")
            tmp.writeText(text)
            tmp.renameTo(f)
        }
    }

    /** Tests: use [context] without the routing listeners. */
    internal fun useContextForTests(context: Context?) {
        app = context?.applicationContext
        cache = null
    }

    /** Tests: wait for the pending writes. */
    internal fun flushForTests() {
        io.submit {}.get()
    }
}

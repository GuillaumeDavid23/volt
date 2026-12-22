package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.obd.EnergyLabRecorder
import fr.hexoria.volt.app.telemetry.TelemetryPrefs
import fr.hexoria.volt.app.telemetry.VoltTelemetryHost
import fr.hexoria.volt.app.traffic.TrafficCenter
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.TripConditions
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.energy.EnergyPrediction
import fr.hexoria.volt.ev.energy.OutsideTemperature
import fr.hexoria.volt.ev.obd.LinkEvent
import fr.hexoria.volt.ev.obd.ObdMeasurementListener
import fr.hexoria.volt.ev.obd.ObdReading
import fr.hexoria.volt.ev.obd.PowerSample
import fr.hexoria.volt.ev.obd.Signal
import fr.hexoria.volt.ev.range.LearnedConsumption
import fr.hexoria.volt.ev.telemetry.EnergyTelemetryFields
import fr.hexoria.volt.ev.telemetry.EnergyTripTelemetry
import fr.hexoria.volt.ev.telemetry.Pseudonym
import fr.hexoria.volt.ev.telemetry.ScreenArrival
import fr.hexoria.volt.ev.telemetry.TelemetryTypes
import fr.hexoria.volt.ev.telemetry.TripPrediction
import fr.hexoria.volt.ev.telemetry.TripSoc
import fr.hexoria.volt.ev.telemetry.TripTank
import fr.hexoria.volt.ev.telemetry.TripVehicle
import fr.hexoria.volt.ev.telemetry.VoltTelemetry
import java.util.UUID

/**
 * Producer side of the test telemetry for the energy model and the OBD2 measure (docs/volt/TEST_TELEMETRY.md §3):
 * trip records, predictions, contributions, weather, calibration, OBD2 samples and link events. Field rules live in
 * `fr.hexoria.volt.ev.telemetry.EnergyTripTelemetry` (pure, tested); this only reads the app state and forwards.
 *
 * Nothing runs while telemetry is off ([VoltTelemetry.active], off by default and only offered in test builds), and
 * nothing here changes an estimate: navigation never depends on it. Main thread, except [obdListener] (OBD thread).
 */
object VoltEnergyTelemetry {
    private const val TICK_MS = 15_000L
    private const val WEATHER_MS = 300_000L
    private const val FRESH_TEMP_MS = 5 * 60_000L
    private const val M_PER_KM = 1000.0
    private const val SPEED_KMH = 50.0

    private var app: Context? = null
    private val main = Handler(Looper.getMainLooper())
    private const val KEY_OPEN_TRIP = "volt_telemetry_open_trip"
    private val trips = EnergyTripTelemetry(VoltTelemetry::emit, { UUID.randomUUID().toString() }, ::keepOpenTrip)

    /** The open trip id survives a process death, so the next trip can name the one a crash left open. */
    private fun keepOpenTrip(id: String?) {
        val ctx = app ?: return
        PreferenceManager.getDefaultSharedPreferences(ctx).edit { putString(KEY_OPEN_TRIP, id) }
    }
    private var stopsAhead = 0
    private var lastWeatherMs = 0L
    private var planSent = false

    @Volatile
    private var lastSoc: ObdReading? = null

    @Volatile
    private var lastEnergy: ObdReading? = null

    @Volatile
    private var lastBatteryTemp: ObdReading? = null

    /** From [VoltSetup] once, after [EnergyLabRecorder.install] (its trip and meter restart first). */
    @JvmStatic
    fun install(context: Context) {
        if (app != null) return
        app = context.applicationContext
        val controller = RoutingController.get()
        controller.addNavigationStateListener { active -> if (active) start() else stop() }
        controller.addRouteBuiltListener { onRouteBuilt() }
        if (controller.isNavigating) start()
    }

    private val ticker = object : Runnable {
        override fun run() {
            tick()
            if (trips.tripId != null) main.postDelayed(this, TICK_MS)
        }
    }

    private fun start() {
        if (!VoltTelemetry.active) return
        val battery = VoltVehicle.snapshot().battery
        val ctx = app ?: return
        val garage = VoltGarage.selected(ctx)
        val battered = garage?.powertrain?.hasBattery ?: true
        val leftOpen = PreferenceManager.getDefaultSharedPreferences(ctx).getString(KEY_OPEN_TRIP, null)
        trips.navigationStarted(
            System.currentTimeMillis(),
            TripVehicle(
                pseudonym = vehiclePseudonym() ?: "",
                profileId = VoltGarage.telemetryProfile(ctx, VoltVehicle.profile.id),
                usableKwh = VoltVehicle.profile.usableCapacityKwh.takeIf { battered },
                sohPercent = battery?.sohPercent,
                engineVersion = VoltVehicle.estimator.engineVersion,
                capacity = VoltVehicle.capacity().takeIf { battered },
                heater = VoltVehicle.energyParams?.heater?.name.takeIf { battered },
                garage = garage,
                tank = tank(ctx).takeIf { garage?.powertrain?.burnsFuel == true },
            ),
            leftOpen,
            // Navigating: the core exists, so its map version can be read (never from session_start, before the core).
            mapOf(
                "map_version" to MapManager.nativeGetDataVersion(),
                "car_screen" to VoltTelemetryHost.carConnected,
                "obd_paired" to (VoltSetup.isObdEnabled(ctx) && VoltSetup.obdAddress(ctx) != null),
                "powertrain" to garage?.powertrain?.name,
                "fuel" to garage?.fuel?.fuel?.name,
            ),
        )
        stopsAhead = VoltNavBattery.chargingStopsAheadCount()
        planSent = false
        lastWeatherMs = 0L
        main.removeCallbacks(ticker)
        main.post(ticker)
    }

    /** Main thread, like every navigation event and [ticker]. */
    private fun tank(context: Context) =
        TripTank({ VoltFuel.level(context) }, { VoltFuel.outlook(context)?.fuel?.liters })

    private fun stop() {
        main.removeCallbacks(ticker)
        if (trips.tripId == null) return
        val km = EnergyLabRecorder.trip?.samples()?.lastOrNull()?.kmDriven
        trips.navigationStopped(System.currentTimeMillis(), soc(), km?.let { it * M_PER_KM })
    }

    private fun tick() {
        if (!VoltTelemetry.active || trips.tripId == null) return
        val now = System.currentTimeMillis()
        if (trips.tick(now, soc(), prediction())) contributions(EnergyTripTelemetry.REASON_INITIAL)
        if (!planSent) chargePlan(EnergyTripTelemetry.REASON_INITIAL)
        if (now - lastWeatherMs >= WEATHER_MS) {
            lastWeatherMs = now
            weather(now)
        }
    }

    private fun onRouteBuilt() {
        val controller = RoutingController.get()
        if (!VoltTelemetry.active || trips.tripId == null || !controller.isNavigating) return
        val stops = VoltNavBattery.chargingStopsAheadCount()
        val chargePlan = stops != stopsAhead
        stopsAhead = stops
        trips.recalculated(if (chargePlan) "charge_stops_changed" else "rebuilt", chargePlan, prediction())
        contributions(EnergyTripTelemetry.REASON_RECALC)
        if (chargePlan) chargePlan(EnergyTripTelemetry.REASON_RECALC)
    }

    /** `charge_plan`: per-leg arrivals of the checked plan, once per trip and after each change of the stops. */
    private fun chargePlan(reason: String) {
        if (VoltNavBattery.chargingStopsAheadCount() == 0) return
        val arrivals = VoltTripPrep.lastCheck?.arrivals() ?: return
        trips.chargePlan(reason, arrivals)
        planSent = true
    }

    /** Fresh battery level with its origin, as the screens use it; null when none may be used. */
    private fun soc(): TripSoc? {
        val s = VoltVehicle.snapshot()
        val battery = s.battery?.takeIf { s.usable } ?: return null
        return TripSoc(battery.socPercent, battery.origin)
    }

    /**
     * The arrival as the navigation shows it (central) and warns on it (prudent). With VoltNav charging stops ahead
     * the screens show none; the checked plan's final arrival is given instead (`plan_arrival_pct`, central, and the
     * prudent one), assuming every stop charges as planned.
     */
    private fun prediction(): TripPrediction? {
        val info = runCatching { Framework.nativeGetRouteFollowingInfo() }.getOrNull() ?: return null
        val remainingKm = VoltNavBattery.remainingKm(info) ?: return null
        val stops = VoltNavBattery.chargingStopsAheadCount()
        if (stops > 0) {
            val arrivals = VoltTripPrep.lastCheck?.arrivals()
            val plan = VoltTripPrep.lastPlan?.takeIf { it.feasible }
            return TripPrediction(
                centralPercent = null,
                prudentPercent = arrivals?.finalPrudentPercent ?: plan?.arrivalSocPercent,
                remainingM = remainingKm * M_PER_KM,
                soc = soc(),
                chargeStops = stops,
                planCentralPercent = arrivals?.finalCentralPercent,
                traffic = TrafficCenter.exposure(),
            )
        }
        val range = VoltVehicle.arrivalRange(remainingKm, info.totalTimeInSeconds.toDouble())
            // The distance alone still tells when the trip starts, moves and ends.
            ?: return TripPrediction(null, null, remainingKm * M_PER_KM)
        val inTrip = VoltVehicle.inTripEstimate()?.takeIf { it.predictedKwh > 0 }
        return TripPrediction(
            centralPercent = range.centralSocPercent,
            prudentPercent = range.prudentSocPercent,
            remainingM = remainingKm * M_PER_KM,
            soc = TripSoc(range.socPercent, range.origin),
            ratio = inTrip?.ratio,
            fromMeter = inTrip?.fromMeter,
            observedKwh = inTrip?.observedKwh,
            predictedKwh = inTrip?.predictedKwh,
            remainingKwh = inTrip?.remainingKwh,
            kwhPerPoint = inTrip?.kwhPerPoint,
            traffic = TrafficCenter.exposure(),
            screen = onScreen(),
        )
    }

    private fun onScreen(): ScreenArrival? {
        val now = System.currentTimeMillis()
        return VoltVehicle.shownArrival?.let {
            ScreenArrival(
                shown = it,
                ageMs = now - it.atMs,
                effectiveKwh = VoltVehicle.capacity(now).effectiveKwh,
                batteryTempC = lastBatteryTemp?.takeIf { t -> now - t.timestampMs < FRESH_TEMP_MS }?.value,
                chargeNeed = VoltEnRouteCharge.need?.name,
            )
        }
    }

    /** `energy_contrib` of the route still ahead, by the estimator the screens use. */
    private fun contributions(reason: String) {
        if (app?.let(VoltGarage::selected)?.powertrain?.hasBattery == false) return
        val (segments, elevationKnown) = VoltSetup.reportSegments() ?: return
        val prediction = EnergyPrediction.of(VoltVehicle.estimator, segments, elevationKnown) ?: return
        VoltTelemetry.emit(
            TelemetryTypes.ENERGY_CONTRIBUTIONS,
            EnergyTelemetryFields.contributions(trips.tripId, prediction, reason),
        )
    }

    /** `weather` where the car is, as the model resolves it (forecast, cache, car's sensor or seasonal default). */
    private fun weather(now: Long) {
        val location = app?.let { MwmApplication.from(it).locationHelper.savedLocation } ?: return
        val outside = OutsideTemperature.of(VoltVehicle.freshBattery(now), now)
        val env = VoltVehicle.environment.copy(
            departureMs = now,
            measuredOutsideC = outside?.tempC,
            measuredOutsideAtMs = outside?.atMs,
        )
        val here = RouteSegment(1.0, SPEED_KMH, startS = 0.0, lat = location.latitude, lon = location.longitude)
        val (conditions, source) = env.resolve(here, TripConditions())
        val fetched = env.weather?.at(location.latitude, location.longitude, now)?.first?.fetchedMs
        VoltTelemetry.emit(
            TelemetryTypes.WEATHER,
            EnergyTelemetryFields.weather(conditions, source, fetched?.let { now - it }),
        )
    }

    /** A learning window was recorded on the active vehicle ([VoltSetup]'s learner). */
    @JvmStatic
    fun onLearning(learned: LearnedConsumption) {
        if (!VoltTelemetry.active) return
        VoltTelemetry.emit(TelemetryTypes.CALIBRATION, EnergyTelemetryFields.calibration(vehiclePseudonym(), learned))
    }

    /** Same pseudonym as the session's `vehicle` field (VoltTelemetryHost). */
    private fun vehiclePseudonym(): String? = app?.let {
        Pseudonym.of(
            TelemetryPrefs(it).salt,
            "vehicle:" + VoltGarage.telemetryProfile(it, VoltVehicle.profile.id),
        )
    }

    /** Listener of one OBD2 provider ([adapterKind]: BLE, SPP or SIM). Runs on the OBD thread. */
    @JvmStatic
    fun obdListener(adapterKind: String): ObdMeasurementListener = object : ObdMeasurementListener {
        override fun onReading(reading: ObdReading) {
            when (reading.signal) {
                Signal.SOC_DISPLAY -> lastSoc = reading
                Signal.AVAILABLE_ENERGY -> lastEnergy = reading
                Signal.BATTERY_TEMP_AVG -> lastBatteryTemp = reading
                else -> Unit
            }
            if (VoltTelemetry.active) {
                VoltTelemetry.emit(TelemetryTypes.OBD_SAMPLE, EnergyTelemetryFields.obdSample(reading))
            }
        }

        override fun onPowerSample(sample: PowerSample) {
            if (!VoltTelemetry.active) return
            val integrator = EnergyLabRecorder.integrator
            val fields = EnergyTelemetryFields.energySample(
                trips.tripId,
                lastSoc,
                sample,
                integrator.snapshot(),
                integrator.sign,
            ) + mapOf(
                // Single-source decodings, not validated on the car: named, with their trust in obd_sample.
                "available_kwh" to lastEnergy?.value,
                "battery_temp_c" to lastBatteryTemp?.value,
            )
            VoltTelemetry.emit(TelemetryTypes.ENERGY_SAMPLE, fields)
        }

        override fun onLinkLoss(event: LinkEvent) {
            if (!VoltTelemetry.active) return
            VoltTelemetry.emit(TelemetryTypes.OBD_LINK, EnergyTelemetryFields.obdLinkLost(event, adapterKind))
        }

        override fun onLinkUp(atMs: Long, reconnectMs: Long?) {
            if (!VoltTelemetry.active) return
            VoltTelemetry.emit(TelemetryTypes.OBD_LINK, EnergyTelemetryFields.obdLinkUp(reconnectMs, adapterKind))
        }
    }
}

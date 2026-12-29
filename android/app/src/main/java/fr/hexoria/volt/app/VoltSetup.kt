package fr.hexoria.volt.app

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.preference.PreferenceManager
import app.organicmaps.BuildConfig
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.obd.ArrivalCheckRecorder
import fr.hexoria.volt.app.obd.EnergyLabRecorder
import fr.hexoria.volt.app.obd.ObdDiagnosticJournal
import fr.hexoria.volt.app.obd.ObdReadingsStore
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.DrivingDetector
import fr.hexoria.volt.ev.GivenHealth
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.PriorityVehicleDataProvider
import fr.hexoria.volt.ev.RouteAheadSource
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RouteProfileCache
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.SocEstimator
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.VehicleDataProvider
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.energy.EnergyEngine
import fr.hexoria.volt.ev.energy.EnergyLabViews
import fr.hexoria.volt.ev.energy.EnergyParamsCatalog
import fr.hexoria.volt.ev.energy.GaugeBehaviour
import fr.hexoria.volt.ev.energy.MeasuredEnergySource
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.ManualLevels
import fr.hexoria.volt.ev.garage.ObdOwnership
import fr.hexoria.volt.ev.lifecycle.AppPresence
import fr.hexoria.volt.ev.lifecycle.ObdKeepAlive
import fr.hexoria.volt.ev.obd.EnergyCheck
import fr.hexoria.volt.ev.obd.EnergyReportSource
import fr.hexoria.volt.ev.obd.ObdApproval
import fr.hexoria.volt.ev.obd.ObdCompatibility
import fr.hexoria.volt.ev.obd.ObdLog
import fr.hexoria.volt.ev.obd.ObdProfiles
import fr.hexoria.volt.ev.obd.ObdTransport
import fr.hexoria.volt.ev.obd.ObdVehicleDataProvider
import fr.hexoria.volt.ev.obd.ObdVehicleProfile
import fr.hexoria.volt.ev.obd.SimulatedElm327
import fr.hexoria.volt.ev.obd.StandardObd
import fr.hexoria.volt.ev.range.ConsumptionLearner
import fr.hexoria.volt.ev.range.LearnedConsumption
import fr.hexoria.volt.ev.range.PackMeter

/**
 * Chooses the vehicle data source from saved settings. Called at app start and after a settings change.
 *
 * OBD2 is optional: with no adapter and no simulation, VoltNav runs on its estimates alone. The source is paused
 * when the app goes to the background without navigation, so the adapter link does not drain the phone or the
 * car's 12 V battery for nothing.
 */
object VoltSetup {
    private const val KEY_OBD_ADDRESS = "volt_obd_address"
    private const val KEY_OBD_NAME = "volt_obd_name"
    private const val KEY_OBD_TRANSPORT = "volt_obd_transport"
    private const val KEY_OBD_ENABLED = "volt_obd_enabled"
    private const val KEY_OBD_DIAGNOSTIC = "volt_obd_diagnostic"
    private const val KEY_OBD_AUTO = "volt_obd_auto"
    private const val KEY_PROFILE = "volt_obd_profile"
    private const val KEY_SIMULATION = "volt_simulation"
    private const val KEY_SIM_SCENARIO = "volt_sim_scenario"
    private const val KEY_MANUAL_SOC = "volt_manual_soc"
    private const val KEY_MANUAL_TIME = "volt_manual_time"
    private const val KEY_MANUAL_UNTIL = "volt_manual_valid_until"

    // Level typed for each garage vehicle (garage.ManualLevels), so a vehicle switched back to gets its own (A7).
    private const val KEY_MANUAL_LEVELS = "volt_manual_levels"

    // "a1" format of ObdApproval. Approvals saved by the earlier per-profile key are ignored on purpose.
    private const val KEY_APPROVED_PREFIX = "volt_obd_approval_"

    // Transport and name of each adapter ever set up ("BLE|IOS-Vlink"), so a vehicle's own adapter can be reused.
    private const val KEY_ADAPTER_PREFIX = "volt_obd_adapter_"

    // EnergyCheck of a profile and adapter ("e1" format); another adapter or decoder starts a new check.
    private const val KEY_ENERGY_CHECK_PREFIX = "volt_obd_energy_check_"

    enum class Transport { BLE, SPP }

    /** App-wide journal, kept across provider changes so the lab can export a whole session. */
    @JvmField
    val obdLog = ObdLog()

    /** The simulated adapter when simulation is on, so the lab can change its scenario. */
    @Volatile
    var simulator: SimulatedElm327? = null
        private set

    /** The adapter (or simulator) source, null when OBD2 is off. */
    @Volatile
    var obdProvider: ObdVehicleDataProvider? = null
        private set

    /** Battery level typed by the driver: the fallback when OBD2 is off, not approved or silent. */
    @JvmField
    val manual = ManualVehicleDataProvider()

    /** Battery level carried forward between reliable readings, from GPS distance and the consumption model. */
    val estimate = SocEstimator(
        { VoltVehicle.followedKwh(it) },
        { VoltVehicle.profile.usableCapacityKwh },
        rawKwhFor = { VoltVehicle.followedKwh(it, raw = true) },
        standingKwh = { ms, at, raw -> VoltVehicle.standingKwh(ms, at, raw) },
        limits = { SocEstimator.Limits.of(VoltVehicle.profile) },
    )

    private var readings: ObdReadingsStore? = null
    private var diagnostic: ObdDiagnosticJournal? = null
    private var lifecycleInstalled = false
    private var appVisible = true
    private var carConnected = false
    private var paused = false

    @JvmStatic
    fun start(context: Context) {
        fr.hexoria.volt.app.ui.VoltHeading.install()
        val app = context.applicationContext
        followVehicleAdapter(app)
        val profile = profile(app)
        val battery = VoltGarage.selected(app)?.battery
        manual.healthPercent = battery?.applicableHealthPercent
        restoreManual(app)
        val store = readings ?: ObdReadingsStore(app).also { readings = it }
        obdLog.sink = if (isDiagnosticJournal(app)) diagnosticJournal(app)::append else null
        // The garage's active vehicle drives every estimate; a vehicle without a battery gets no battery figures.
        // Empty garage: the car of the profile picked in the lab, else a placeholder of no make.
        val legacy = selectedProfile(app)?.energyProfile ?: VehicleProfile.GENERIC_EV
        val energy = GarageEntries.energyProfile(VoltGarage.get(app), legacy)
        // A plug-in hybrid's level is followed too, though nothing is planned or read on the car with it.
        val followed = GarageEntries.batteryProfile(VoltGarage.get(app), legacy)
        simulator = null
        // Without a battery to read, the adapter only answers for the fuel ([VoltFuelObd]).
        val obd = if (energy != null || profile == StandardObd.PROFILE) createObdProvider(app, profile) else null
        obd?.let {
            it.automatic = isObdAutomatic(app)
            it.navigationApproved = isApproved(app, it.profile)
            it.active = navigating || motion.driving
            it.givenHealth = GivenHealth(battery?.applicableHealthPercent, battery?.capacityIsCurrent == true)
            energy?.let { e -> installEnergyCheck(app, it, e.usableCapacityKwh) }
            // One meter per trip whatever the provider: the energy lab resets it when navigation starts.
            it.energyIntegrator = EnergyLabRecorder.integrator
            it.measurementListener = VoltFuelObd.around(app, VoltEnergyTelemetry.obdListener(adapterKind(app)), it)
        }
        // The in-trip correction counts the derived U × I energy once its current sign is known, the SoC drop before.
        VoltVehicle.tripEnergy.meter = obd?.let { MeasuredEnergySource(EnergyLabRecorder.integrator) }
        obd?.recorder = store::append
        obdProvider = obd
        paused = false
        val provider = if (followed == null) obd else providerOf(obd)
        provider?.addListener { _, battery -> battery?.let(estimate::anchor) } // re-anchored by every reliable reading
        VoltVehicle.use(provider, followed ?: VoltVehicle.profile)
        startLearning(app)
        installLifecycle(app)
    }

    /** OBD2 first, then the typed level, then the estimate carried forward from whichever was last reliable. */
    private fun providerOf(obd: ObdVehicleDataProvider?): VehicleDataProvider? = when {
        obd != null -> PriorityVehicleDataProvider(listOf(obd, manual, estimate))

        manual.lastBattery != null || estimate.lastBattery != null -> PriorityVehicleDataProvider(
            listOf(manual, estimate),
        )

        else -> null
    }

    /**
     * Each vehicle keeps its own adapter ([GarageVehicle.obdAdapter]): selecting another vehicle switches to its
     * adapter when VoltNav knows how to reach it, so the driver never sets it up twice.
     */
    private fun followVehicleAdapter(app: Context) {
        val address = VoltGarage.selected(app)?.obdAdapter ?: return
        if (address.equals(obdAddress(app), ignoreCase = true)) return
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val known = prefs.getString(KEY_ADAPTER_PREFIX + address.uppercase(), null)?.split("|") ?: return
        val transport = runCatching { Transport.valueOf(known[0]) }.getOrNull() ?: return
        prefs.edit {
            putString(KEY_OBD_ADDRESS, address)
            putString(KEY_OBD_NAME, known.getOrNull(1)?.takeIf { it.isNotEmpty() })
            putString(KEY_OBD_TRANSPORT, transport.name)
        }
        obdLog.event("vehicle changed: its own adapter selected (${transport.name})")
    }

    /** Consumption learned on the active vehicle's trips (Smart Range): applied now, refined by every stretch. */
    private fun startLearning(app: Context) {
        appContext = app
        val vehicle = VoltGarage.selected(app)
        // A factor learned against another engine is not applied as it is (LearnedConsumption.forEngine), nor the
        // Alpha 2 factor of the empty garage.
        val knowledge = (vehicle?.learned ?: LearnedConsumption()).forEngine(EnergyEngine.VERSION)
        val params = EnergyParamsCatalog.forProfile(VoltVehicle.profile, vehicle?.catalogId, vehicle?.heater)
        VoltVehicle.useEnergyModel(params, knowledge, vehicle?.battery?.dashboardWhKm)
        VoltVehicle.tripEnergy.gauge = vehicle?.gauge ?: GaugeBehaviour()
        VoltVehicle.onGaugeTrip = vehicle?.id?.let { id -> { trip -> recordGauge(app, id) { it.plus(trip) } } }
        // Saved once in the new format, the old factor kept in legacyFactor (start runs on the main thread).
        if (vehicle != null && knowledge != vehicle.learned) VoltGarage.recordLearning(app, vehicle.id, knowledge)
        VoltWeather.init(app)
        installRouteAhead()
        learner.reset(knowledge)
        val id = vehicle?.id
        // Between two levels of a plug-in hybrid the engine may have driven: nothing to learn on the battery.
        estimate.onSegment = if (id == null || VoltVehicle.profile.plugInHybrid) null else learner::onSegment
        learningFor = id
    }

    private var learningFor: String? = null

    /** The driver's reset of what was learned on [vehicleId]: saved, applied, and the open window dropped. */
    @JvmStatic
    fun clearLearning(app: Context, vehicleId: String) {
        val vehicle = VoltGarage.get(app).vehicle(vehicleId) ?: return
        val cleared = vehicle.learned.cleared()
        VoltGarage.recordLearning(app, vehicleId, cleared)
        if (learningFor == vehicleId) learner.reset(cleared)
        recordGauge(app, vehicleId) { GaugeBehaviour() }
    }

    /** Main thread, as navigation events are. */
    private fun recordGauge(app: Context, vehicleId: String, change: (GaugeBehaviour) -> GaugeBehaviour) {
        val vehicle = VoltGarage.get(app).vehicle(vehicleId) ?: return
        val gauge = change(vehicle.gauge)
        if (gauge == vehicle.gauge) return
        VoltGarage.record(app, vehicle.copy(gauge = gauge))
        if (learningFor == vehicleId) VoltVehicle.tripEnergy.gauge = gauge
    }

    private var appContext: Context? = null
    private val learnedOnMain = Handler(Looper.getMainLooper())

    /** Fed by [estimate] with each stretch between two reliable levels. */
    private val learner = ConsumptionLearner(
        { VoltVehicle.profile.usableCapacityKwh },
        VoltWeather::windowWeather,
        { EnergyLabRecorder.integrator.let { PackMeter(it.snapshot(), it.sign) } },
    ) { learned ->
        val id = learningFor ?: return@ConsumptionLearner
        learnedOnMain.post {
            appContext?.let { VoltGarage.recordLearning(it, id, learned) }
            VoltEnergyTelemetry.onLearning(learned)
        }
    }

    private val routeCache = RouteProfileCache()
    private var routeGeneration = 0
    private var routeAheadInstalled = false

    /**
     * The arrival estimate follows the route still ahead (climbs, speeds, weather) instead of a flat average. The
     * route copy is a JNI call: made on the main thread only, other threads get the cached copy.
     */
    private fun installRouteAhead() {
        if (routeAheadInstalled) return
        routeAheadInstalled = true
        appContext?.let(VoltTripMemory::install)
        RoutingController.get().addRouteBuiltListener {
            routeGeneration++
            VoltVehicle.routeChanged() // the in-trip correction never compares two routes
        }
        VoltVehicle.routeAhead = RouteAheadSource { remainingKm ->
            val controller = RoutingController.get()
            if (!controller.isNavigating || !controller.isVehicleRouterType) return@RouteAheadSource null
            val onMain = Looper.myLooper() == Looper.getMainLooper()
            routeCache.corridor(routeGeneration, if (onMain) remainingKm else 0.0) {
                if (onMain) Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) } else null
            }?.segmentsAhead(remainingKm)
        }
        // The router's display distance is rounded to the km: the estimates take the precise one from this length.
        VoltVehicle.routeLengthKm = { routeCache.lengthKm(routeGeneration) }
        VoltVehicle.routeDrivenKm = VoltRoadAhead::drivenKm
        // The energy lab shows the engine's report of the same route as the arrival estimate.
        EnergyLabRecorder.reportSource = EnergyReportSource {
            val (segments, elevationKnown) = reportSegments() ?: return@EnergyReportSource null
            VoltVehicle.energyReport(segments, elevationKnown)?.let(EnergyLabViews::of)
        }
    }

    /**
     * The route for energy reports: what is still ahead while navigating, else the last route followed or planned,
     * whole; with whether the map gave altitudes. The route copy is a JNI call: main thread only.
     */
    internal fun reportSegments(): Pair<List<RouteSegment>, Boolean>? {
        if (Looper.myLooper() != Looper.getMainLooper()) return null
        val controller = RoutingController.get()
        if (controller.isNavigating && controller.isVehicleRouterType) {
            val remaining = Framework.nativeGetRouteFollowingInfo()?.let(VoltNavBattery::remainingKm)
            val corridor = remaining?.let {
                routeCache.corridor(routeGeneration, it) {
                    Framework.nativeGetRouteEnergyProfile()?.let { flat -> RouteCorridor.fromFlat(flat) }
                }
            }
            if (remaining != null && corridor != null) return corridor.segmentsAhead(remaining) to corridor.hasAltitudes
        }
        val last = routeCache.last() ?: VoltTripPrep.planCorridor ?: return null
        return last.segments to last.hasAltitudes
    }

    private fun adapterKind(context: Context): String =
        if (isSimulation(context)) "SIM" else transportType(context).name

    private fun restoreManual(app: Context) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        if (manual.lastBattery == null && prefs.contains(KEY_MANUAL_SOC)) {
            manual.restore(
                prefs.getFloat(KEY_MANUAL_SOC, 0f).toDouble(),
                prefs.getLong(KEY_MANUAL_TIME, 0L),
                prefs.getLong(KEY_MANUAL_UNTIL, -1L).takeIf { it >= 0 },
            )
        }
        restoreEstimate(app)
    }

    /**
     * After a restart (system kill, crash), the estimate the active vehicle had carries on as an estimate when the
     * typed level is no longer usable: fresh OBD2 > typed > estimate > ask (S8, campaign 3).
     */
    private fun restoreEstimate(app: Context) {
        if (estimate.lastBattery != null) return
        val id = VoltGarage.selected(app)?.id ?: return
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val now = System.currentTimeMillis()
        val levels = ManualLevels.decode(prefs.getString(KEY_MANUAL_LEVELS, null))
        val back = levels.estimateAfterRestart(id, manual.lastBattery, now) ?: return
        estimate.resume(back, levels.seenAt(id))
        obdLog.event("restart: estimate restored, ${back.socPercent.toInt()} %")
    }

    /**
     * Keeps the active vehicle's estimate on disk for a restart, each time it changes (0.1 point, some 10 s on a
     * motorway): the last step before a stop was lost when they were spaced out, and the level rose after a restart.
     */
    private fun keepEstimate(app: Context, battery: BatteryState?) {
        if (battery?.origin != DataOrigin.ESTIMATED) return
        val now = System.currentTimeMillis()
        val id = VoltGarage.selected(app)?.id ?: return
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val levels = ManualLevels.decode(prefs.getString(KEY_MANUAL_LEVELS, null))
            .leave(id, battery, estimate.lastSeen)
        prefs.edit { putString(KEY_MANUAL_LEVELS, levels.encode(now)) }
    }

    private fun createObdProvider(app: Context, profile: ObdVehicleProfile): ObdVehicleDataProvider? {
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val chosen = profile.takeIf { it == StandardObd.PROFILE } ?: selectedProfile(app)
        val address = prefs.getString(KEY_OBD_ADDRESS, null)
        simulator = null
        return when {
            // Master switch: no OBD2 at all, navigation runs on the typed level and the estimate.
            !isObdEnabled(app) -> null

            prefs.getBoolean(KEY_SIMULATION, false) -> {
                val sim = SimulatedElm327(profile, simulationScenario(app), driveKw = SIM_DRIVE_KW)
                simulator = sim
                ObdVehicleDataProvider(sim, profile, DataOrigin.SIMULATED, obdLog)
            }

            // A real car is only queried with a profile the driver picked: never a default one.
            address != null && chosen != null && hasConnectPermission(app) &&
                ObdOwnership.mayRead(VoltGarage.selected(app), address, chosen.id) ->
                ObdVehicleDataProvider(transport(app, address), chosen, DataOrigin.MEASURED, obdLog)

            else -> null
        }
    }

    /** Records a battery level read on the dashboard. Shown as "manual" with its age, stale after 30 min. */
    fun enterManual(context: Context, socPercent: Double) {
        if (VoltChargeStore.active(context) != null || VoltLevelQuestions.chargeInDoubt) {
            estimate.charged()
            VoltVehicle.tripEnergy.afterCharge()
        }
        manual.enter(socPercent)
        saveManual(context)
        obdLog.event("manual battery level entered: ${socPercent.toInt()} %")
        if (VoltVehicle.provider == null) start(context)
        manual.lastBattery?.let(estimate::anchor)
        VoltTripResume.onTripChanged()
    }

    /** « Toujours à 58 % ? Oui »: the driver saw the same level on the dashboard; nothing is learned from it. */
    internal fun confirmLevel(context: Context, socPercent: Double) =
        estimate.agree { enterManual(context, socPercent) }

    /** The level after a charge nobody confirmed: an estimate, which replaces the level typed before the charge. */
    internal fun resumeEstimate(context: Context, level: BatteryState) {
        manual.clear()
        saveManual(context)
        VoltVehicle.tripEnergy.afterCharge()
        estimate.resume(level)
        if (VoltVehicle.provider == null) start(context)
        VoltTripResume.onTripChanged()
    }

    /** Whether the driver ever typed a battery level (the garage migration keeps their vehicle then). */
    fun hasTypedLevel(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).contains(KEY_MANUAL_SOC)

    /**
     * The garage's active vehicle changed from [previousVehicleId] ([clearBattery]) or its figures did: restart the
     * sources with it. A level typed or estimated for another vehicle never carries over; the level typed for the new
     * active vehicle comes back while still valid, with its own time (A7, [ManualLevels]).
     */
    fun onVehicleChanged(context: Context, clearBattery: Boolean, previousVehicleId: String? = null) {
        if (clearBattery) {
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            val now = System.currentTimeMillis()
            // VoltGarage.update has already saved the new selection: selected() is the vehicle start() will use.
            // A typed level that expired while driving leaves as the estimate carried from it (A7 after a trip).
            val leaving = ManualLevels.leaving(manual.lastBattery, estimate.lastBattery, now)
            val (levels, back) = ManualLevels.decode(prefs.getString(KEY_MANUAL_LEVELS, null))
                .switchVehicle(previousVehicleId, leaving, VoltGarage.selected(context)?.id, now)
            prefs.edit { putString(KEY_MANUAL_LEVELS, levels.encode(now)) }
            manual.clear()
            estimate.clear()
            VoltLevelQuestions.reset(context)
            when {
                back == null -> Unit
                back.estimated -> estimate.resume(back.asEstimate())
                else -> manual.restore(back.socPercent, back.timestampMs, back.validUntilMs)
            }
            saveManual(context)
            obdLog.event(
                "garage: active vehicle changed, " + when {
                    back == null -> "battery level cleared"
                    back.estimated -> "its own estimate restored: ${back.socPercent.toInt()} %"
                    else -> "its own typed level restored: ${back.socPercent.toInt()} %"
                },
            )
        }
        start(context)
    }

    /** Saves the typed level with its time and validity, so a restart never lengthens it. */
    private fun saveManual(context: Context) {
        val b = manual.lastBattery
        VoltSavedState.put(
            context,
            KEY_MANUAL_SOC to b?.socPercent?.toFloat(),
            KEY_MANUAL_TIME to b?.timestampMs,
            KEY_MANUAL_UNTIL to b?.validUntilMs,
        )
    }

    /** The saved approval for [profile], whatever it covers, or null. */
    fun approval(context: Context, profile: ObdVehicleProfile): ObdApproval? = ObdApproval.decode(
        PreferenceManager.getDefaultSharedPreferences(context).getString(approvalKey(context, profile), null),
    )

    /** A battery profile is one family of cars; the standard one is any car, so each vehicle has its own approval. */
    private fun approvalKey(context: Context, profile: ObdVehicleProfile): String {
        val vehicle = VoltGarage.selected(context)?.id.takeIf { profile == StandardObd.PROFILE }
        return KEY_APPROVED_PREFIX + profile.id + vehicle?.let { "@$it" }.orEmpty()
    }

    /**
     * Whether the driver's approval covers [profile] as it is now (same commands, formulas and decoder version) and
     * the adapter in use. A changed profile or another adapter needs a new comparison with the dashboard.
     */
    fun isApproved(context: Context, profile: ObdVehicleProfile): Boolean =
        approval(context, profile)?.covers(profile, obdAddress(context)) == true

    /**
     * Records a comparison at [socPercent] (approve, or add a level to an approval that still applies) or, with null,
     * revokes. Revoking withdraws at once the battery level navigation was using.
     */
    fun setApproved(context: Context, profile: ObdVehicleProfile, socPercent: Int?, detail: String) {
        val address = obdAddress(context)
        val current = approval(context, profile)?.takeIf { it.covers(profile, address) }
        val next = when {
            socPercent == null || address == null -> null
            current != null -> current.withComparison(socPercent)
            else -> ObdApproval.first(profile, address, System.currentTimeMillis(), socPercent)
        }
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            if (next !=
                null
            ) {
                putString(approvalKey(context, profile), next.encode())
            } else {
                remove(approvalKey(context, profile))
            }
        }
        val verb = if (next != null) "GRANTED" else "REVOKED"
        obdLog.event("navigation approval $verb for ${profile.id} (${profile.fingerprint}): $detail")
        obdProvider?.takeIf { it.profile == profile }?.navigationApproved = next != null
    }

    /**
     * Automatic check of the remaining energy on this car (decision of 17/12/2026): restored for the same profile and
     * adapter, started afresh otherwise; every new pair is stored so the 3 levels can come from different days.
     */
    private fun installEnergyCheck(app: Context, obd: ObdVehicleDataProvider, capacityKwh: Double) {
        val address = obdAddress(app) ?: return
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val key = KEY_ENERGY_CHECK_PREFIX + obd.profile.id
        obd.usableCapacityKwh = capacityKwh
        obd.energyCheck = EnergyCheck.decode(prefs.getString(key, null))?.takeIf { it.covers(obd.profile, address) }
            ?: EnergyCheck.start(obd.profile, address)
        obd.onEnergyCheck = { check -> prefs.edit().putString(key, check.encode()).apply() }
    }

    /** State of the energy check of the provider in use, or null without OBD2 or without a car profile. */
    @JvmStatic
    fun energyCheckResult(): EnergyCheck.Result? {
        val obd = obdProvider ?: return null
        val capacity = obd.usableCapacityKwh ?: return null
        return obd.energyCheck?.evaluate(capacity, obd.throughputFullKwh)
    }

    fun readingsStore(context: Context): ObdReadingsStore =
        readings ?: ObdReadingsStore(context.applicationContext).also { readings = it }

    private fun transport(context: Context, address: String): ObdTransport {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val name = prefs.getString(KEY_OBD_NAME, null)
        // Before BLE support every saved adapter was a paired Bluetooth Classic one.
        return when (transportType(context)) {
            Transport.BLE -> BleObdTransport(context, address, name, obdLog) { obdProvider?.pollNow() }
            Transport.SPP -> BluetoothSppTransport(address, name, obdLog)
        }
    }

    private fun installLifecycle(app: Context) {
        if (lifecycleInstalled) return
        lifecycleInstalled = true
        estimate.addListener { _, battery -> keepEstimate(app, battery) }
        EnergyLabRecorder.install(app)
        VoltEnergyTelemetry.install(app)
        ArrivalCheckRecorder.install(app)
        // Private updates: a periodic check only, nothing is installed without the tester (test builds only).
        fr.hexoria.volt.app.update.VoltUpdates.schedule(app)
        installBluetoothEvents(app)
        // Bluetooth switched back on: retry now instead of waiting for the backoff (up to 30 s).
        ContextCompat.registerReceiver(
            app,
            object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    obdLog.event("bluetooth state $state")
                    // Only a poller stopped for lack of an adapter restarts: a sleeping car stays unqueried.
                    val obd = obdProvider
                    if (state == BluetoothAdapter.STATE_ON && obd != null) {
                        if (obd.dormancy == ObdVehicleDataProvider.Dormancy.LINK_UNAVAILABLE) {
                            obd.wake("bluetooth on")
                        } else {
                            obd.pollNow()
                        }
                    }
                }
            },
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    appVisible = true
                    applyPresence()
                }

                override fun onStop(owner: LifecycleOwner) {
                    appVisible = false
                    applyPresence()
                }
            },
        )
        // A typed level holds less while the car moves: with navigation, or when GPS speed says so without it.
        MwmApplication.from(app).locationHelper.addListener { location ->
            // Monotonic time: a clock change cannot create or erase distance.
            val t = location.elapsedRealtimeNanos / NANOS_PER_MS
            // Opened again on the road, the phone first gives the position it had before.
            val ageMs = SystemClock.elapsedRealtime() - t
            VoltFirstPositions.note(location, ageMs, estimate)
            // The charge watch timestamps fixes on receipt. Never pass a cached position off as a new departure.
            if (ageMs !in 0L..SocEstimator.MAX_FIX_GAP_MS) return@addListener
            if (location.hasSpeed()) {
                val at = SocEstimator.Position(location.latitude, location.longitude)
                estimate.onFix(location.speed.toDouble(), t, at, VoltLevelQuestions.stood(app))
                VoltFuel.onFix(app, location.speed.toDouble(), t)
                if (motion.onFix(location.speed.toDouble(), t)) updateDriving(app)
            }
            // Some positions come without a speed: a charger left with those only is still noticed.
            VoltLevelQuestions.onFix(app, location)
        }
        RoutingController.get().addNavigationStateListener { active ->
            navigating = active
            VoltFuel.onTripChanged()
            VoltVehicle.setNavigating(active)
            updateDriving(app)
            applyPresence()
        }
    }

    /**
     * Android Auto opened or closed (VoltLifecycle): the adapter keeps being read while the car screen shows the
     * battery, even without guidance and with the phone locked.
     */
    @JvmStatic
    fun onCarSession(connected: Boolean) {
        carConnected = connected
        applyPresence()
    }

    /** Read while guiding (locked phone or another app in front included), on screen or in Android Auto. */
    private fun applyPresence() {
        val presence = AppPresence(appVisible, carConnected, navigating)
        if (ObdKeepAlive.shouldRun(presence)) resume() else pause()
    }

    private val motion = DrivingDetector()
    private var navigating = false

    private var wasMoving = false

    private fun updateDriving(context: Context) {
        val driving = navigating || motion.driving
        obdProvider?.active = driving // driving or navigation starting wakes a stopped OBD2 poller
        // The car moves again while a navigation kept [active] on (charging stop, car switched off and on): a poller
        // stopped for a silent car must restart, which the unchanged [active] alone would not do.
        if (motion.driving && !wasMoving) obdProvider?.wake("driving detected")
        wasMoving = motion.driving
        manual.setDriving(if (driving) drivingBudgetMs() else null)
        saveManual(context)
    }

    /** How long a typed level holds while driving: 1 % of the battery at the estimator's 90 km/h consumption. */
    private fun drivingBudgetMs(): Long? {
        val kwhPerKm = VoltVehicle.estimator.segmentKwh(RouteSegment(1.0, BUDGET_SPEED_KMH))
        return ManualVehicleDataProvider.drivingBudgetMs(
            VoltVehicle.capacity().effectiveKwh,
            kwhPerKm * BUDGET_SPEED_KMH,
        )
    }

    /**
     * The driver's "Reconnect the adapter": closes the link and opens it again now, without unpairing anything.
     * Without a source (OBD2 off, no adapter), restarts the setup so a newly chosen adapter is used.
     */
    @JvmStatic
    fun reconnect(context: Context) {
        val obd = obdProvider
        if (obd == null) {
            obdLog.event("reconnect requested without an OBD2 source: restarting the setup")
            start(context)
            return
        }
        if (paused) resume()
        obd.reconnect("driver")
    }

    /**
     * System Bluetooth events about the saved adapter, for the journal and a faster reaction: its link dropped (stop
     * reading a dead socket), it connected (the car was switched on), its pairing changed (logged only: VoltNav never
     * pairs or unpairs by itself).
     */
    private fun installBluetoothEvents(app: Context) {
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(
            app,
            object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    val device = IntentCompat.getParcelableExtra(
                        intent,
                        BluetoothDevice.EXTRA_DEVICE,
                        BluetoothDevice::class.java,
                    )
                    val address = device?.address ?: return
                    if (!address.equals(obdAddress(c), ignoreCase = true)) return
                    val obd = obdProvider
                    when (intent.action) {
                        BluetoothDevice.ACTION_ACL_CONNECTED -> {
                            obdLog.event("system: adapter Bluetooth link up")
                            if (obd?.dormancy == ObdVehicleDataProvider.Dormancy.LINK_UNAVAILABLE) {
                                obd.wake("adapter link up")
                            }
                        }

                        BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                            obdLog.event("system: adapter Bluetooth link down")
                            obd?.adapterDisconnected("ACL disconnected")
                        }

                        BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                            val before = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, -1)
                            val now = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)
                            obdLog.event("system: adapter pairing $before -> $now")
                            if (now == BluetoothDevice.BOND_BONDED) obd?.wake("adapter paired")
                        }
                    }
                }
            },
            filter,
            ContextCompat.RECEIVER_EXPORTED, // system broadcasts
        )
    }

    private fun pause() {
        val provider = VoltVehicle.provider ?: return
        if (paused) return
        paused = true
        obdLog.event("paused: app in background, no navigation, no Android Auto")
        provider.stop()
    }

    private fun resume() {
        val provider = VoltVehicle.provider ?: return
        if (!paused) return
        paused = false
        provider.start()
    }

    /**
     * Profile for the simulator and the lab: the active vehicle's, else the one picked in the lab, else the first of
     * the list as a demonstration (simulated data only). A real car is only queried with [selectedProfile].
     */
    fun profile(context: Context): ObdVehicleProfile {
        val vehicle = VoltGarage.selected(context)
        return vehicle?.obdProfileId?.let(ObdProfiles::byId)
            ?: StandardObd.PROFILE.takeIf { vehicle?.powertrain?.hasBattery == false }
            ?: selectedProfile(context)
            ?: ObdProfiles.ALL.first()
    }

    /** Profile explicitly picked by the driver in the lab, or null. */
    fun selectedProfile(context: Context): ObdVehicleProfile? =
        ObdProfiles.byId(PreferenceManager.getDefaultSharedPreferences(context).getString(KEY_PROFILE, null))

    fun obdAddress(context: Context): String? =
        PreferenceManager.getDefaultSharedPreferences(context).getString(KEY_OBD_ADDRESS, null)

    fun obdName(context: Context): String? =
        PreferenceManager.getDefaultSharedPreferences(context).getString(KEY_OBD_NAME, null)

    fun transportType(context: Context): Transport = runCatching {
        Transport.valueOf(PreferenceManager.getDefaultSharedPreferences(context).getString(KEY_OBD_TRANSPORT, null)!!)
    }.getOrDefault(Transport.SPP)

    /** OBD2 master switch, on by default. Off: no adapter and no simulator is ever opened. */
    fun isObdEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_OBD_ENABLED, true)

    /** Automatic connection to the saved adapter (default on); off, only "Reconnect" connects. */
    fun isObdAutomatic(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_OBD_AUTO, true)

    fun setObdAutomatic(context: Context, on: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit { putBoolean(KEY_OBD_AUTO, on) }
        obdLog.event("automatic connection ${if (on) "on" else "off"} by the driver")
        obdProvider?.automatic = on
        if (on) obdProvider?.wake("automatic connection on", byDriver = true)
    }

    /**
     * VoltNav stops using the saved adapter: its address leaves the settings and the active vehicle. The Android
     * pairing is left alone (the driver removes it in the Bluetooth settings if they wish).
     */
    fun forgetAdapter(context: Context) {
        val address = obdAddress(context)
        obdLog.event("adapter forgotten by the driver")
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            remove(KEY_OBD_ADDRESS)
            remove(KEY_OBD_NAME)
            remove(KEY_OBD_TRANSPORT)
        }
        if (address != null) {
            VoltGarage.update(context) { garage ->
                garage.vehicles.filter { it.obdAdapter.equals(address, ignoreCase = true) }
                    .fold(garage) { g, v -> g.put(v.copy(obdAdapter = null)) }
            }
        }
        start(context)
    }

    fun setObdEnabled(context: Context, enabled: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit { putBoolean(KEY_OBD_ENABLED, enabled) }
        obdLog.event("OBD2 ${if (enabled) "enabled" else "disabled"} by the driver")
        start(context)
    }

    /**
     * Whether every OBD2 exchange is also written to disk: a diagnostic the driver chooses in the OBD2 lab, on by
     * default only in debug builds (road tests), off in the Play and release builds.
     */
    fun isDiagnosticJournal(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_OBD_DIAGNOSTIC, BuildConfig.DEBUG)

    fun setDiagnosticJournal(context: Context, on: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit { putBoolean(KEY_OBD_DIAGNOSTIC, on) }
        obdLog.sink = if (on) diagnosticJournal(context)::append else null
    }

    fun diagnosticJournal(context: Context): ObdDiagnosticJournal =
        diagnostic ?: ObdDiagnosticJournal(context.applicationContext).also { diagnostic = it }

    fun isSimulation(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_SIMULATION, false)

    fun simulationScenario(context: Context): SimulatedElm327.Scenario = runCatching {
        SimulatedElm327.Scenario.valueOf(
            PreferenceManager.getDefaultSharedPreferences(context).getString(KEY_SIM_SCENARIO, null)!!,
        )
    }.getOrDefault(SimulatedElm327.Scenario.NORMAL)

    /** Paired Classic adapter chosen in the vehicle screen (kept for SPP adapters such as OBDLink MX+). */
    fun save(context: Context, obdAddress: String?, simulation: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            if (obdAddress != obdAddress(context)) {
                putString(KEY_OBD_TRANSPORT, Transport.SPP.name)
                remove(KEY_OBD_NAME)
            }
            putString(KEY_OBD_ADDRESS, obdAddress)
            putBoolean(KEY_SIMULATION, simulation)
        }
        start(context)
    }

    fun saveAdapter(context: Context, address: String?, name: String?, transport: Transport) {
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            putString(KEY_OBD_ADDRESS, address)
            putString(KEY_OBD_NAME, name)
            putString(KEY_OBD_TRANSPORT, transport.name)
            // How to reach this adapter again when its vehicle is selected later ([followVehicleAdapter]).
            if (address != null) putString(KEY_ADAPTER_PREFIX + address.uppercase(), "${transport.name}|${name ?: ""}")
        }
        // The adapter belongs to the car it was set up in: remembered on the active garage vehicle.
        VoltGarage.selected(context)?.takeIf { address != null && it.obdAdapter != address }?.let { vehicle ->
            VoltGarage.update(context) { it.put(vehicle.copy(obdAdapter = address)) }
        }
        start(context)
    }

    fun saveProfile(context: Context, profile: ObdVehicleProfile) {
        if (profile == StandardObd.PROFILE) {
            // Kept with the vehicle only: the profile picked for an electric car of the garage stays.
            VoltGarage.update(context) { ObdCompatibility.associate(it, profile, navigating) { VoltGarage.newId() } }
            start(context)
            return
        }
        val previous = selectedProfile(context)
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            putString(KEY_PROFILE, profile.id)
            // Another car: a level typed for the previous one must not carry over.
            if (previous != null && previous.energyProfile != profile.energyProfile) {
                remove(KEY_MANUAL_SOC)
                remove(KEY_MANUAL_TIME)
            }
        }
        // The profile picked in the lab is the active car's OBD2 profile (ObdCompatibility.associate).
        VoltGarage.update(context) { garage ->
            ObdCompatibility.associate(garage, profile, navigating) { VoltGarage.newId() }
        }
        if (previous != null && previous.energyProfile != profile.energyProfile) {
            manual.clear()
            estimate.clear()
            saveManual(context)
            obdLog.event("vehicle changed: manual battery level cleared")
        }
        start(context)
    }

    fun saveSimulation(context: Context, simulation: Boolean, scenario: SimulatedElm327.Scenario) {
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            putBoolean(KEY_SIMULATION, simulation)
            putString(KEY_SIM_SCENARIO, scenario.name)
        }
        if (simulation && simulator != null) {
            simulator?.scenario = scenario // keep the running fake car and its readings
        } else {
            start(context)
        }
    }

    /** Needed to connect to an adapter. */
    fun bluetoothPermissions(): Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        emptyArray() // BLUETOOTH is a normal permission granted at install.
    }

    /** Needed to scan for BLE adapters. Before Android 12 a BLE scan requires the location permission. */
    fun scanPermissions(): Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    fun hasBluetoothPermission(context: Context): Boolean = granted(context, bluetoothPermissions())

    fun hasScanPermission(context: Context): Boolean = granted(context, scanPermissions())

    private fun hasConnectPermission(context: Context) = hasBluetoothPermission(context)

    private fun granted(context: Context, permissions: Array<String>) = permissions.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    /** Simulated car drains as if driving at about 90 km/h. */
    private const val SIM_DRIVE_KW = 14.0
    private const val BUDGET_SPEED_KMH = 90.0
    private const val NANOS_PER_MS = 1_000_000L
}

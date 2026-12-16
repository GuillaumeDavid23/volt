package fr.hexoria.volt.app

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.preference.PreferenceManager
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.obd.ObdReadingsStore
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.PriorityVehicleDataProvider
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VehicleDataProvider
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.obd.ObdLog
import fr.hexoria.volt.ev.obd.ObdProfiles
import fr.hexoria.volt.ev.obd.ObdTransport
import fr.hexoria.volt.ev.obd.ObdVehicleDataProvider
import fr.hexoria.volt.ev.obd.ObdVehicleProfile
import fr.hexoria.volt.ev.obd.SimulatedElm327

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
    private const val KEY_PROFILE = "volt_obd_profile"
    private const val KEY_SIMULATION = "volt_simulation"
    private const val KEY_SIM_SCENARIO = "volt_sim_scenario"
    private const val KEY_MANUAL_SOC = "volt_manual_soc"
    private const val KEY_MANUAL_TIME = "volt_manual_time"
    private const val KEY_APPROVED_PREFIX = "volt_obd_nav_approved_"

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

    private var readings: ObdReadingsStore? = null
    private var lifecycleInstalled = false
    private var appVisible = true
    private var paused = false

    @JvmStatic
    fun start(context: Context) {
        fr.hexoria.volt.app.ui.VoltHeading.install()
        val app = context.applicationContext
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val profile = profile(app)
        if (manual.lastBattery == null && prefs.contains(KEY_MANUAL_SOC)) {
            manual.restore(prefs.getFloat(KEY_MANUAL_SOC, 0f).toDouble(), prefs.getLong(KEY_MANUAL_TIME, 0L))
        }
        val store = readings ?: ObdReadingsStore(app).also { readings = it }
        val obd = createObdProvider(app, profile)
        obd?.let { it.navigationApproved = isApproved(app, it.profile) }
        obd?.recorder = store::append
        obdProvider = obd
        paused = false
        val provider: VehicleDataProvider? = when {
            obd != null -> PriorityVehicleDataProvider(listOf(obd, manual))
            manual.lastBattery != null -> manual
            else -> null
        }
        VoltVehicle.use(provider, profile.energyProfile ?: VoltVehicle.profile)
        installLifecycle(app)
    }

    private fun createObdProvider(app: Context, profile: ObdVehicleProfile): ObdVehicleDataProvider? {
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val chosen = selectedProfile(app)
        val address = prefs.getString(KEY_OBD_ADDRESS, null)
        simulator = null
        return when {
            prefs.getBoolean(KEY_SIMULATION, false) -> {
                val sim = SimulatedElm327(profile, simulationScenario(app), driveKw = SIM_DRIVE_KW)
                simulator = sim
                ObdVehicleDataProvider(sim, profile, DataOrigin.SIMULATED, obdLog)
            }

            // A real car is only queried with a profile the driver picked: never a default one.
            address != null && chosen != null && hasConnectPermission(app) ->
                ObdVehicleDataProvider(transport(app, address), chosen, DataOrigin.MEASURED, obdLog)

            else -> null
        }
    }

    /** Records a battery level read on the dashboard. Shown as "manual" with its age, stale after 30 min. */
    fun enterManual(context: Context, socPercent: Double) {
        manual.enter(socPercent)
        val b = manual.lastBattery ?: return
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            putFloat(KEY_MANUAL_SOC, b.socPercent.toFloat())
            putLong(KEY_MANUAL_TIME, b.timestampMs)
        }
        obdLog.event("manual battery level entered: ${socPercent.toInt()} %")
        if (VoltVehicle.provider == null) VoltVehicle.use(manual, VoltVehicle.profile)
    }

    /** Whether the driver approved this profile's battery level for navigation (OBD lab, after a dashboard check). */
    fun isApproved(context: Context, profile: ObdVehicleProfile): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).contains(KEY_APPROVED_PREFIX + profile.id)

    fun approvalTime(context: Context, profile: ObdVehicleProfile): Long? =
        PreferenceManager.getDefaultSharedPreferences(context).getLong(KEY_APPROVED_PREFIX + profile.id, -1)
            .takeIf { it > 0 }

    fun setApproved(context: Context, profile: ObdVehicleProfile, approved: Boolean, detail: String) {
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            if (approved) {
                putLong(KEY_APPROVED_PREFIX + profile.id, System.currentTimeMillis())
            } else {
                remove(KEY_APPROVED_PREFIX + profile.id)
            }
        }
        obdLog.event("navigation approval ${if (approved) "GRANTED" else "REVOKED"} for ${profile.id}: $detail")
        obdProvider?.takeIf { it.profile == profile }?.navigationApproved = approved
    }

    fun readingsStore(context: Context): ObdReadingsStore =
        readings ?: ObdReadingsStore(context.applicationContext).also { readings = it }

    private fun transport(context: Context, address: String): ObdTransport {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val name = prefs.getString(KEY_OBD_NAME, null)
        // Before BLE support every saved adapter was a paired Bluetooth Classic one.
        return when (transportType(context)) {
            Transport.BLE -> BleObdTransport(context, address, name, obdLog) { obdProvider?.pollNow() }
            Transport.SPP -> BluetoothSppTransport(address, name)
        }
    }

    private fun installLifecycle(app: Context) {
        if (lifecycleInstalled) return
        lifecycleInstalled = true
        // Bluetooth switched back on: retry now instead of waiting for the backoff (up to 60 s).
        ContextCompat.registerReceiver(
            app,
            object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    obdLog.event("bluetooth state $state")
                    if (state == BluetoothAdapter.STATE_ON) obdProvider?.pollNow()
                }
            },
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    appVisible = true
                    resume()
                }

                override fun onStop(owner: LifecycleOwner) {
                    appVisible = false
                    if (!RoutingController.get().isNavigating) pause()
                }
            },
        )
        RoutingController.get().addNavigationStateListener { active ->
            manual.setDriving(if (active) drivingBudgetMs() else null)
            if (active) {
                resume()
            } else if (!appVisible) {
                pause()
            }
        }
    }

    /** How long a typed level holds while driving: 5 % of the battery at the estimator's 90 km/h consumption. */
    private fun drivingBudgetMs(): Long? {
        val kwhPerKm = VoltVehicle.estimator.segmentKwh(RouteSegment(1.0, BUDGET_SPEED_KMH))
        return ManualVehicleDataProvider.drivingBudgetMs(
            VoltVehicle.profile.usableCapacityKwh,
            kwhPerKm * BUDGET_SPEED_KMH,
        )
    }

    private fun pause() {
        val provider = VoltVehicle.provider ?: return
        if (paused) return
        paused = true
        obdLog.event("paused: app in background, no navigation")
        provider.stop()
    }

    private fun resume() {
        val provider = VoltVehicle.provider ?: return
        if (!paused) return
        paused = false
        provider.start()
    }

    /** Profile shown by default (simulator, lab). A real car is only queried with [selectedProfile]. */
    fun profile(context: Context): ObdVehicleProfile = selectedProfile(context) ?: ObdProfiles.PEUGEOT_E208_2020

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
        }
        start(context)
    }

    fun saveProfile(context: Context, profile: ObdVehicleProfile) {
        val previous = selectedProfile(context)
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            putString(KEY_PROFILE, profile.id)
            // Another car: a level typed for the previous one must not carry over.
            if (previous != null && previous.energyProfile != profile.energyProfile) {
                remove(KEY_MANUAL_SOC)
                remove(KEY_MANUAL_TIME)
            }
        }
        if (previous != null && previous.energyProfile != profile.energyProfile) {
            manual.clear()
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
}

package fr.hexoria.volt.app.obd

import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltNavBattery
import fr.hexoria.volt.ev.ArrivalEstimate
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.obd.EnergyLabExport
import fr.hexoria.volt.ev.obd.EnergyLabSample
import fr.hexoria.volt.ev.obd.EnergyLabTrip
import fr.hexoria.volt.ev.obd.EnergyReportSource
import fr.hexoria.volt.ev.obd.MeasuredEnergyIntegrator
import java.util.UUID

/**
 * Collects the energy lab's trip: at each navigation start a new [EnergyLabTrip] and a new measured-energy meter, then
 * one sample every [SAMPLE_MS] while navigating (battery level as the hub publishes it, VoltNav's predicted arrival
 * level, distance from GPS speed, derived energy). Memory only: nothing is written or sent until the driver exports.
 * Main thread, apart from [integrator] which the OBD thread feeds.
 */
object EnergyLabRecorder {
    /** Shared by every OBD2 provider so a settings change during a trip keeps the meter ([VoltSetup]). */
    @JvmField
    val integrator = MeasuredEnergyIntegrator()

    /** The energy model's report, wired by the model's owner; null shows "not available". */
    @Volatile
    @JvmStatic
    var reportSource: EnergyReportSource? = null

    /** The trip being navigated, or the last one. */
    @Volatile
    var trip: EnergyLabTrip? = null
        private set

    private var installed = false
    private var lastSampleMs = 0L
    private var lastFixMs = 0L
    private var km = 0.0

    @JvmStatic
    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        RoutingController.get().addNavigationStateListener { active -> if (active) start() else finish() }
        MwmApplication.from(app).locationHelper.addListener { location ->
            if (!RoutingController.get().isNavigating) return@addListener
            val t = location.elapsedRealtimeNanos / NANOS_PER_MS
            if (lastFixMs > 0 && location.hasSpeed() && t > lastFixMs) {
                km += location.speed * (t - lastFixMs) / MS_PER_S / M_PER_KM
            }
            lastFixMs = t
            if (t - lastSampleMs >= SAMPLE_MS) {
                lastSampleMs = t
                sample(
                    if (location.hasSpeed()) location.speed * MS_TO_KMH else null,
                    location.latitude,
                    location.longitude,
                )
            }
        }
        if (RoutingController.get().isNavigating) start()
    }

    private fun start() {
        integrator.reset()
        km = 0.0
        lastFixMs = 0L
        lastSampleMs = 0L
        val remaining = routeInfo()?.let(VoltNavBattery::remainingKm)
        trip = EnergyLabTrip(System.currentTimeMillis(), remaining)
        sample(null, null, null)
        lastSampleMs = SystemClock.elapsedRealtime()
    }

    private fun finish() {
        val t = trip ?: return
        if (t.finishedAtMs != null) return
        sample(null, null, null)
        t.finish(System.currentTimeMillis())
    }

    private fun sample(speedKmh: Double?, lat: Double?, lon: Double?) {
        val t = trip ?: return
        val now = System.currentTimeMillis()
        val info = routeInfo()
        val snapshot = VoltVehicle.snapshot(nowMs = now)
        val battery = snapshot.battery?.takeIf { snapshot.usable }
        val predicted = info?.let(VoltNavBattery::estimate)?.let {
            when (it) {
                is ArrivalEstimate.Ok -> it.socPercent
                is ArrivalEstimate.Low -> it.socPercent
                is ArrivalEstimate.Insufficient -> it.socPercent
                is ArrivalEstimate.ChargingPlanned -> null
            }
        }
        t.add(
            EnergyLabSample(
                atMs = now,
                kmDriven = km,
                remainingKm = info?.let(VoltNavBattery::remainingKm),
                socPercent = battery?.socPercent,
                socOrigin = battery?.origin,
                predictedArrivalSoc = predicted,
                meter = integrator.meter(),
                speedKmh = speedKmh,
                lat = lat,
                lon = lon,
            ),
        )
    }

    private fun routeInfo() = runCatching {
        if (RoutingController.get().isNavigating) Framework.nativeGetRouteFollowingInfo() else null
    }.getOrNull()

    /** Pseudonymous id of the active vehicle, salted per installation: no name, no plate, no adapter address. */
    @JvmStatic
    fun vehiclePseudonym(context: Context): String {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val salt = prefs.getString(KEY_SALT, null) ?: UUID.randomUUID().toString().also {
            prefs.edit { putString(KEY_SALT, it) }
        }
        val id = VoltGarage.selected(context)?.id ?: VoltVehicle.profile.id
        return EnergyLabExport.pseudonym(id, salt)
    }

    /** One sample every 30 s: 1000 samples hold 8 h, nothing is computed between them. */
    private const val SAMPLE_MS = 30_000L
    private const val NANOS_PER_MS = 1_000_000L
    private const val MS_PER_S = 1000.0
    private const val M_PER_KM = 1000.0
    private const val MS_TO_KMH = 3.6
    private const val KEY_SALT = "volt_energy_lab_salt"
}

package fr.hexoria.volt.app

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.preference.PreferenceManager
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.trip.ResumeDecision
import fr.hexoria.volt.ev.trip.ResumePolicy
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.TripSnapshot
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Smart resume of an interrupted trip (Waze-like). While guiding, the trip is saved every minute and at each event
 * (start, charge, end) in a neutral JSON ([TripSnapshot]), next to the route points Organic Maps already saves.
 * At the next start, [ResumePolicy] decides: a trip still running is simply shown; a finished, cancelled, expired
 * or obviously different one is forgotten; otherwise a card offers « Reprendre votre trajet vers … ? ».
 *
 * Resuming reuses Organic Maps' own restore (route points, passed stops left out by the router) and then the normal
 * preparation cycle: current position, the level checked again (a fresh OBD2 reading, else the driver is asked),
 * VoltNav's remaining charging stops checked on the rebuilt route ([VoltTripPrep.resumeFrom]) and planned again only
 * if they no longer fit, with the chargers the driver chose or took off kept so.
 */
object VoltTripResume {
    private const val KEY = "volt_trip_snapshot"
    private const val SAVE_EVERY_MS = 60_000L

    /** Stopping the guidance this close to one of VoltNav's charging stops is a pause, not a cancelled trip. */
    private const val PAUSE_NEAR_CHARGER_KM = 1.0

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var appContext: Context? = null
    private val periodic = object : Runnable {
        override fun run() {
            touch()
            save(TripSnapshot.Status.DRIVING)
            main.postDelayed(this, SAVE_EVERY_MS)
        }
    }

    private const val KEY_ALIVE = "volt_alive_ms"
    private const val ALIVE_EVERY_MS = 60_000L

    /** Last sign of life of the previous run of the app, read once at start. */
    private var previousAliveMs: Long? = null
    private var processStartMs = 0L
    private var lastTouchMs = 0L

    @JvmStatic
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        processStartMs = now()
        previousAliveMs = prefs()?.getLong(KEY_ALIVE, 0L)?.takeIf { it > 0 }
        touch()
        RoutingController.get().addNavigationStateListener { active -> onNavigation(active) }
    }

    private fun onNavigation(active: Boolean) {
        main.removeCallbacks(periodic)
        if (active) {
            arrivedFlag = false
            save(TripSnapshot.Status.DRIVING)
            main.postDelayed(periodic, SAVE_EVERY_MS)
            return
        }
        val last = load() ?: return
        val ctx = appContext ?: return
        val status = when {
            VoltChargeStore.active(ctx) != null -> TripSnapshot.Status.CHARGING
            arrivedFlag || arrived(last) -> TripSnapshot.Status.FINISHED
            nearCharger(last) -> TripSnapshot.Status.DRIVING
            else -> TripSnapshot.Status.CANCELLED
        }
        arrivedFlag = false
        write(last.copy(status = status, charging = status == TripSnapshot.Status.CHARGING, lastActivityMs = now()))
    }

    private var arrivedFlag = false

    /** Called just before the guidance ends on arrival (VoltArrival): the trip is over, never offered again. */
    @JvmStatic
    fun onArrived() {
        arrivedFlag = true
    }

    /** Called by the charging screen when a session starts or ends. */
    @JvmStatic
    fun onCharging(started: Boolean) {
        val last = load() ?: return
        if (last.status == TripSnapshot.Status.FINISHED || last.status == TripSnapshot.Status.CANCELLED) return
        val status = if (started) TripSnapshot.Status.CHARGING else TripSnapshot.Status.DRIVING
        write(last.copy(status = status, charging = started, lastActivityMs = now()))
    }

    /** Sign of life, at most once a minute: tells the next run how long VoltNav was closed. */
    @JvmStatic
    fun touch() {
        val t = now()
        if (t - lastTouchMs < ALIVE_EVERY_MS) return
        lastTouchMs = t
        prefs()?.edit()?.putLong(KEY_ALIVE, t)?.apply()
    }

    /**
     * When VoltNav was last alive before this run, if it was closed (killed, crashed, phone restarted) for more
     * than [minGapMs] before this run started; null otherwise.
     */
    @JvmStatic
    fun closedSince(minGapMs: Long): Long? = previousAliveMs?.takeIf { processStartMs - it > minGapMs }

    private fun save(status: TripSnapshot.Status) {
        val ctx = appContext ?: return
        val points = Framework.nativeGetRoutePoints()
        val finish = points.lastOrNull { it.mPointType == RouteMarkType.Finish } ?: return
        // Organic Maps' own copy of the route points, so a crash keeps them too (it saves them only when paused).
        RoutingController.get().saveRoute()
        val position = MwmApplication.from(ctx).locationHelper.savedLocation
        val battery = VoltVehicle.snapshot().battery
        val info = RoutingController.get().cachedRoutingInfo
        val (pinned, excluded) = VoltTripPrep.choices()
        val snapshot = TripSnapshot(
            status = status,
            destination = SavedStop(finish.mLat, finish.mLon, finish.mTitle.orEmpty()),
            stops = points.filter { it.mPointType == RouteMarkType.Intermediate }.map {
                SavedStop(it.mLat, it.mLon, it.mTitle.orEmpty(), VoltAutoStops.entry(it)?.stationId, it.mIsPassed)
            },
            vehicleId = VoltGarage.selected(ctx)?.id,
            routing = "car",
            lastLat = position?.latitude,
            lastLon = position?.longitude,
            socPercent = battery?.socPercent,
            socOrigin = battery?.origin,
            socTimeMs = battery?.timestampMs,
            remainingKm = info?.let { VoltNavBattery.remainingKm(it) },
            // Charging still ahead included, as the panel and the notification count it (A6: « 56min » for 1 h 04).
            remainingS = info?.let {
                VoltNavTrip.summary(ctx, it)?.times?.totalSeconds?.toDouble() ?: it.totalTimeInSeconds.toDouble()
            },
            lastActivityMs = now(),
            charging = status == TripSnapshot.Status.CHARGING,
            pinnedIds = pinned,
            excludedIds = excluded,
        )
        write(snapshot)
    }

    /**
     * Replaces Organic Maps' silent route restore at start. Returns without doing anything when there is nothing
     * saved; restores directly a route VoltNav did not save (walking, cycling).
     */
    @JvmStatic
    fun onStartup(activity: Activity) {
        val controller = RoutingController.get()
        if (!controller.hasSavedRoute()) {
            // Organic Maps' own fallback, unchanged when there is nothing saved.
            controller.restoreRoute()
            return
        }
        val snapshot = load()
        if (snapshot == null) {
            controller.restoreRoute()
            return
        }
        val here = MwmApplication.from(activity).locationHelper.savedLocation
        when (
            val d = ResumePolicy.decide(snapshot, now(), controller.isNavigating, here?.latitude, here?.longitude)
        ) {
            is ResumeDecision.ShowRunning -> Unit
            is ResumeDecision.Offer -> offer(activity, d.snapshot)
            is ResumeDecision.Drop -> forget()
        }
    }

    private fun offer(activity: Activity, s: TripSnapshot) {
        val lines = listOfNotNull(
            VoltGarage.get(activity).vehicles.firstOrNull { it.id == s.vehicleId }?.name,
            remaining(activity, s),
            s.chargeStopsLeft.takeIf { it > 0 }?.let {
                activity.resources.getQuantityString(R.plurals.volt_resume_charges_left, it, it)
            },
            s.socPercent?.let {
                activity.getString(R.string.volt_resume_last_level, it.roundToInt(), ago(activity, s.socTimeMs))
            },
            activity.getString(R.string.volt_resume_charging).takeIf { s.charging },
        )
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.volt_resume_title, s.destination.title.ifBlank { "…" }))
            .setMessage(lines.joinToString("\n"))
            .setCancelable(false)
            .setPositiveButton(R.string.volt_resume_yes) { _, _ -> resume(activity, s) }
            .setNegativeButton(R.string.volt_resume_new) { _, _ -> forget() }
            .show()
    }

    private fun resume(activity: Activity, s: TripSnapshot) {
        // VoltNav's stops come back as VoltNav's: a new plan may replace them, never the driver's own stops.
        VoltAutoStops.restore(s.stopsLeft.filter { it.chargeId != null }.map { Triple(it.lat, it.lon, it.chargeId!!) })
        // The chargers chosen with « Remplacer » or taken off stay so, and the stops are checked, not planned again.
        VoltTripPrep.resumeFrom(s)
        write(s.copy(lastActivityMs = now()))
        VoltTripPrep.startWhenReady()
        RoutingController.get().restoreRoute()
        if (s.charging && VoltChargeStore.active(activity) != null) {
            activity.startActivity(VoltChargeActivity.intent(activity))
        }
    }

    private fun forget() {
        RoutingController.get().deleteSavedRoute()
        prefs()?.edit()?.remove(KEY)?.apply()
    }

    internal fun remaining(ctx: Context, s: TripSnapshot): String? {
        val km = s.remainingKm ?: return null
        val time = s.remainingS?.let { VoltNavTrip.duration(ctx, it.roundToLong()) }
        return if (time != null) {
            ctx.getString(R.string.volt_resume_remaining, km.roundToInt(), time)
        } else {
            ctx.getString(R.string.volt_resume_remaining_km, km.roundToInt())
        }
    }

    private fun ago(ctx: Context, timeMs: Long?): String = timeMs?.let { VoltBatteryUi.age(ctx, now() - it) } ?: ""

    private fun arrived(s: TripSnapshot): Boolean {
        val km = s.remainingKm
        return km != null && km <= ResumePolicy.ARRIVED_KM
    }

    private fun nearCharger(s: TripSnapshot): Boolean = ResumePolicy.stoppedAtCharger(s, PAUSE_NEAR_CHARGER_KM)

    private fun prefs() = appContext?.let { PreferenceManager.getDefaultSharedPreferences(it) }

    private fun load(): TripSnapshot? = prefs()?.getString(KEY, null)?.let { TripSnapshot.parse(it) }

    // commit(): the next line of code may be a crash, the save must be on disk.
    private fun write(s: TripSnapshot) {
        prefs()?.edit()?.putString(KEY, s.toJson())?.commit()
    }

    private fun now() = System.currentTimeMillis()
}

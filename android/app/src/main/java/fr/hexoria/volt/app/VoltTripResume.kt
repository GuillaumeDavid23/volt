package fr.hexoria.volt.app

import android.app.Activity
import android.content.Context
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.preference.PreferenceManager
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.Map
import app.organicmaps.sdk.location.LocationListener
import app.organicmaps.sdk.location.LocationState
import app.organicmaps.sdk.location.LocationState.NOT_FOLLOW_NO_POSITION
import app.organicmaps.sdk.location.LocationState.PENDING_POSITION
import app.organicmaps.sdk.routing.ResultCodes
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.maps.VoltNoMap
import fr.hexoria.volt.app.ui.VoltResumeSheet
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.ChargeSessions
import fr.hexoria.volt.ev.trip.OpenSession
import fr.hexoria.volt.ev.trip.ResumeCard
import fr.hexoria.volt.ev.trip.ResumeLevel
import fr.hexoria.volt.ev.trip.ResumeLevelHold
import fr.hexoria.volt.ev.trip.ResumeOrigin
import fr.hexoria.volt.ev.trip.ResumePlan
import fr.hexoria.volt.ev.trip.ResumePolicy
import fr.hexoria.volt.ev.trip.ResumeStart
import fr.hexoria.volt.ev.trip.RouteState
import fr.hexoria.volt.ev.trip.SavedRoutePoints
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.SnapshotStore
import fr.hexoria.volt.ev.trip.StartupAction
import fr.hexoria.volt.ev.trip.TripIds
import fr.hexoria.volt.ev.trip.TripKeeper
import fr.hexoria.volt.ev.trip.TripKey
import fr.hexoria.volt.ev.trip.TripSnapshot
import fr.hexoria.volt.ev.trip.supersededBy
import java.lang.ref.WeakReference

/**
 * Smart resume of an interrupted trip (Waze-like). While guiding, the trip is saved every minute and at each event
 * (start, charge, end) in a neutral JSON ([TripSnapshot]), next to the route points Organic Maps already saves.
 * At the next start, [TripKeeper.startup] decides: a trip still running (the process survived) is simply shown; a
 * finished, expired or obviously different one is forgotten; a kept one comes back in planning; otherwise a card
 * offers « Reprendre votre trajet vers … ? ». Nothing ever starts the guidance at launch: after a
 * system kill or a crash, only « Reprendre » does, and only if the guidance was running at the kill ([ResumePlan]).
 *
 * Every transition goes through [TripKeeper] (pure, `libs/ev`): the snapshot is written again after each one and
 * deleted only by an explicit end; Organic Maps' route points are written again after each restore (loading consumes
 * them) and kept while a live trip's route is rebuilt in planning (campaign 4, N2).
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
            appContext?.let { save(guidedStatus(it)) }
            main.postDelayed(this, SAVE_EVERY_MS)
        }
    }

    private val store = object : SnapshotStore {
        override fun read(): String? = prefs()?.getString(KEY, null)

        // commit(): the next line of code may be a crash, the save must be on disk.
        override fun write(json: String) {
            prefs()?.edit()?.putString(KEY, json)?.commit()
        }

        override fun clear() {
            prefs()?.edit()?.remove(KEY)?.commit()
        }
    }

    private val points = object : SavedRoutePoints {
        override fun hasSaved(): Boolean = RoutingController.get().hasSavedRoute()

        override fun saveNow() = saveRoutePointsNow()

        override fun saveAsOrganicMaps() = RoutingController.get().saveRoute()

        override fun restore() = if (RoutingController.get().restoreRoute()) routeFinish() else null

        override fun delete() = RoutingController.get().deleteSavedRoute()
    }

    private var keeper = TripKeeper(store, points)

    /** `Framework.nativeSaveRoutePoints`, replaced by JVM tests (a native method cannot be mocked). */
    internal var saveRoutePointsNow: () -> Unit = { Framework.nativeSaveRoutePoints() }

    /** `Framework.nativeGetRoutePoints`, replaced by JVM tests. */
    internal var routePoints: () -> Array<RouteMarkData> = { Framework.nativeGetRoutePoints() }

    private const val KEY_ALIVE = "volt_alive_ms"
    private const val ALIVE_EVERY_MS = 60_000L

    /** Last sign of life of the previous run of the app, read once at start. */
    private var previousAliveMs: Long? = null
    private var processStartMs = 0L
    private var lastTouchMs = 0L

    /** Robolectric: a new process, with the stores but without the routing listeners. */
    internal fun useContextForTests(context: Context?) {
        keeper = TripKeeper(store, points)
        levelHold = null
        waiting = null
        fromPosition = null
        resumed = false
        failure = false
        onDriverChange()
        appContext = context?.applicationContext
    }

    @JvmStatic
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        processStartMs = now()
        previousAliveMs = prefs()?.getLong(KEY_ALIVE, 0L)?.takeIf { it > 0 }
        touch()
        RoutingController.get().addNavigationStateListener { active -> onNavigation(active) }
        RoutingController.get().addRouteBuiltListener(
            object : RoutingController.RouteBuiltListener {
                override fun onRouteBuilt() = this@VoltTripResume.onRouteBuilt()

                override fun onRouteFailed(resultCode: Int) = this@VoltTripResume.onRouteFailed(resultCode)
            },
        )
        RoutingController.setStartGuard { mayStart() }
    }

    /**
     * « Arrêter et conserver l'itinéraire », called while still guiding: saves the route points as they are now,
     * so a process death during the rebuild in planning brings the route back in planning
     * ([StartupAction.RestorePlanning]).
     */
    @JvmStatic
    fun onKeepRoute() {
        resumed = false
        keeper.keepRoute()
    }

    /** Replaces Organic Maps' save of the route points in MwmActivity.onSaveInstanceState. */
    @JvmStatic
    fun saveRoute() = keeper.saveOnPause(routeState())

    /**
     * The driver closed the planning (MwmActivity.onPlanningCancelled): a kept or resumed trip ends there, with its
     * chargers. A plan screen dropped after a process death ends nothing ([TripKeeper.planningClosed]).
     */
    @JvmStatic
    fun onPlanningClosed() {
        if (!keeper.planningClosed()) return
        onDriverChange()
        failure = false
        stopWaiting()
        levelHold = null
        appContext?.let { VoltDriverChoices.clear(it) }
    }

    /** The resume card's level decision and the destination of its trip ([TripKey.place]), for the preparation. */
    private var levelHold: Pair<String, ResumeLevelHold>? = null

    /**
     * The level the preparation of the resumed trip to [finish] uses: the one its card announced ([ResumeLevelHold]),
     * null when there was no card for it, the hold is over or a newer reading came (campaign 5, N2).
     */
    internal fun heldLevel(finish: String?, battery: BatteryState?, usable: Boolean): BatteryInput? {
        val (key, hold) = levelHold ?: return null
        if (finish == null || finish != key) return null
        return hold.input(battery, usable, now()) ?: run {
            levelHold = null
            null
        }
    }

    private fun routeState(): RouteState {
        val c = RoutingController.get()
        return RouteState(c.isNavigating, c.isPlanning, c.isBuilt)
    }

    /** A built planning is written at once; a route planned to another destination replaces the interrupted trip. */
    private fun onRouteBuilt() {
        failure = false
        keeper.routeBuilt(routeState(), routeFinish())
    }

    /**
     * No route for the resumed trip: it is not started later by itself, and the driver may ask again. Looked at once
     * the preparation had its turn: it may build again without the charging stops. Missing maps have their own sheet.
     */
    internal fun onRouteFailed(resultCode: Int) {
        failedWith = resultCode
        if (resultCode != ResultCodes.NEED_MORE_MAPS) main.postDelayed(::settleFailure, FAILED_MS)
    }

    private fun settleFailure() {
        val c = RoutingController.get()
        val built = c.isBuilt || c.isBuilding || routeBuilding()
        if (resumedTripId() == null || !c.isPlanning || built) {
            failure = false
            return
        }
        VoltResumeStart.revoke()
        stopWaiting()
        if (!failure) return
        val screen = planScreen?.get()?.takeUnless { it.isFinishing || it.isDestroyed } ?: return
        VoltResumeSheet.askRetry(screen, VoltNoMap.message(screen, failedWith)) { again ->
            failure = false
            if (again) retry(screen)
        }
    }

    /** A failure left to VoltNav ([tellsFailure]) and not answered yet: told again by the next screen (rotation). */
    private var failure = false
    private var failedWith = ResultCodes.NO_ERROR
    private var planScreen: WeakReference<Activity>? = null

    /** The preparation is shown on [activity], maybe instead of a screen closed before the failure was told. */
    internal fun onPlanScreen(activity: Activity) {
        planScreen = WeakReference(activity)
        if (failure) main.post(::settleFailure)
    }

    /**
     * The failure of a resumed trip's route is told on [activity] by VoltNav, with « Try again », once nothing builds
     * it any more, instead of Organic Maps' dialog.
     */
    @JvmStatic
    fun tellsFailure(activity: Activity): Boolean {
        if (resumedTripId() == null || RoutingController.get().isBuilt) return false
        planScreen = WeakReference(activity)
        failure = true
        main.postDelayed(::settleFailure, FAILED_MS)
        return true
    }

    /** « Réessayer »: from the present position when it is known, else from the same start. */
    private fun retry(activity: Activity) {
        if (resumedTripId() == null) return
        allowStart()
        startFromHere(activity)
        val c = RoutingController.get()
        if (c.isPlanning && !c.isBuilding && !routeBuilding()) c.checkAndBuildRoute()
    }

    /** The trip whose route is planned after « Reprendre » (or restored at start); null once it is guided or over. */
    internal fun resumedTripId(): String? = if (resumed && keeper.tripRoute) keeper.snapshot()?.tripId else null

    private var resumed = false

    /** The guidance was running at the kill: it comes back by itself. After a pause the driver starts. */
    private var startsByItself = false

    /** The trip as it came back ([VoltResumeStart.planKey]): changed since, it never starts by itself, even retried. */
    private var resumedPlan: String? = null

    private fun allowStart() {
        val id = keeper.snapshot()?.tripId ?: return
        val plan = resumedPlan ?: return
        if (startsByItself) VoltResumeStart.allow(id, plan)
    }

    /**
     * The driver changed the resumed trip (another route, a charger replaced, a stop taken off), closed it or charges:
     * from now on they start the guidance themselves.
     */
    @JvmStatic
    fun onDriverChange() {
        startsByItself = false
        resumedPlan = null
        VoltResumeStart.revoke()
    }

    internal fun isCharging(): Boolean = appContext?.let { VoltChargeStore.active(it) } != null

    /** A resumed trip whose route does not start from the car, or not surely: its position is old or unknown. */
    @JvmStatic
    fun waitsForPosition(): Boolean = resumedTripId() != null && !routeStartsHere()

    /**
     * « Start » on the phone or in the car. A resumed trip only starts from the car: until its position is known, the
     * tap is kept and the guidance starts when it comes.
     */
    internal fun mayStart(): Boolean {
        val ctx = appContext ?: return true
        val id = resumedTripId() ?: return true
        if (routeStartsHere()) return true
        val plan = VoltResumeStart.planKey() ?: return true
        VoltResumeStart.allow(id, plan, byHand = true)
        Toast.makeText(ctx, R.string.volt_resume_waiting, Toast.LENGTH_LONG).show()
        startFromHere(ctx)
        return false
    }

    /**
     * The guidance starts with a session open. Another trip's (or none's) is over: the car is driving (N3). This
     * trip's too when the car left the charger while the route was being prepared; else it still charges.
     */
    private fun settleCharge(ctx: Context) {
        val finish = routePoints().lastOrNull { it.mPointType == RouteMarkType.Finish } ?: return
        val tripId = TripIds.idFor(keeper.snapshot(), finish.mLat, finish.mLon, now())
        if (ChargeSessions.closeAtGuidanceStart(VoltChargeStore.openSession(ctx), tripId)) {
            VoltChargeStore.end(ctx, null)
        } else {
            VoltLevelQuestions.closeIfLeft(ctx)
        }
    }

    /** While guiding: a charge of this trip stays one as long as it is open, so a resume never starts by itself. */
    private fun guidedStatus(ctx: Context): TripSnapshot.Status =
        if (ChargeSessions.belongsTo(VoltChargeStore.openSession(ctx), keeper.snapshot())) {
            TripSnapshot.Status.CHARGING
        } else {
            TripSnapshot.Status.DRIVING
        }

    private fun onNavigation(active: Boolean) {
        main.removeCallbacks(periodic)
        val ctx = appContext ?: return
        if (active) {
            // Settled before the trip is written: a death in between never leaves it driving with a charge open.
            settleCharge(ctx)
            save(guidedStatus(ctx), started = true)
            main.postDelayed(periodic, SAVE_EVERY_MS)
            return
        }
        val last = keeper.snapshot() ?: return
        // Guidance stopped, even as a pause near a charger: a resume never restarts it by itself.
        keeper.guidanceStopped(VoltChargeStore.openSession(ctx), nearCharger(last), arrived(last), now())
    }

    /** Called just before the guidance ends on arrival (VoltArrival): the trip is over, never offered again. */
    @JvmStatic
    fun onArrived() {
        keeper.arrivedNow()
        levelHold = null
        appContext?.let { VoltDriverChoices.clear(it) }
    }

    /** The trip a charging session started now belongs to, null outside a trip. */
    @JvmStatic
    fun liveTripId(): String? = keeper.liveTripId()

    /** A trip is under way, or waits to be offered again. */
    internal fun hasTrip(): Boolean = keeper.snapshot() != null

    /** Called by the charging screen when a session of [tripId] starts or ends. */
    @JvmStatic
    fun onCharging(started: Boolean, tripId: String?) {
        if (started) onDriverChange()
        keeper.charging(started, OpenSession(tripId), now())
    }

    /**
     * Something the trip depends on changed (stops replaced or taken off, vehicle, charging choices, level): the
     * snapshot is written again at once, with its status, so a death right after keeps it.
     */
    @JvmStatic
    fun onTripChanged() {
        val last = keeper.snapshot() ?: return
        if (last.status != TripSnapshot.Status.DRIVING && last.status != TripSnapshot.Status.CHARGING) return
        val finish = routePoints().lastOrNull { it.mPointType == RouteMarkType.Finish } ?: return
        if (last.supersededBy(finish.mLat, finish.mLon)) return
        save(last.status, keepFlags = last)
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

    private fun save(
        status: TripSnapshot.Status,
        started: Boolean = false,
        keepFlags: TripSnapshot? = null,
    ): TripSnapshot? {
        val ctx = appContext ?: return null
        val points = routePoints()
        val finish = points.lastOrNull { it.mPointType == RouteMarkType.Finish } ?: return null
        // Organic Maps' own copy of the route points, so a crash keeps them too (it saves them only when paused).
        if (RoutingController.get().isNavigating) RoutingController.get().saveRoute()
        val position = MwmApplication.from(ctx).locationHelper.savedLocation
        val battery = VoltVehicle.snapshot().battery
        val info = RoutingController.get().cachedRoutingInfo
        val (pinned, excluded) = VoltDriverChoices.forSnapshot(TripKey.place(finish.mLat, finish.mLon))
        val snapshot = TripSnapshot(
            status = status,
            destination = SavedStop(
                finish.mLat,
                finish.mLon,
                finish.mTitle.orEmpty(),
                detail = finish.mSubtitle?.takeIf { it.isNotBlank() },
            ),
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
            charging = keepFlags?.charging ?: (status == TripSnapshot.Status.CHARGING),
            pinnedIds = pinned,
            excludedIds = excluded,
            guiding = status == TripSnapshot.Status.DRIVING && RoutingController.get().isNavigating,
        )
        return if (started) keeper.guidanceStarted(snapshot, now()) else keeper.record(snapshot, now())
    }

    /**
     * Replaces Organic Maps' silent route restore at start. Returns without doing anything when there is nothing
     * saved; restores directly a route VoltNav did not save (walking, cycling).
     */
    @JvmStatic
    fun onStartup(activity: Activity) {
        // The screen turned while a trip already taken up waits for its first position.
        if (fromPosition != null) return
        val controller = RoutingController.get()
        if (!controller.hasSavedRoute() && keeper.snapshot() == null) {
            // Organic Maps' own fallback, unchanged when there is nothing saved.
            controller.restoreRoute()
            return
        }
        // An old or vague position never decides that the trip is over: it would be erased.
        val here = MwmApplication.from(activity).locationHelper.savedLocation
        val at = here?.takeIf { fixOf(it).isFresh && it.hasAccuracy() && it.accuracy <= ResumeOrigin.PRECISE_M }
            ?.let { it.latitude to it.longitude }
        when (val action = keeper.startup(now(), controller.isNavigating, at) { rebuildFrom(activity, it) }) {
            // Organic Maps' own fallback, unchanged when there is nothing saved.
            StartupAction.Nothing -> controller.restoreRoute()

            StartupAction.ShowRunning -> Unit

            // Restored (or rebuilt from the snapshot) and written again by the keeper; the kept route's charging stops
            // stay VoltNav's, so a new plan may replace them, and its chargers stay the driver's, when the restored
            // route is that trip's.
            is StartupAction.RestorePlanning -> action.kept?.let { restoreKept(activity, it) }

            is StartupAction.Offer -> offer(activity, action.snapshot)

            // The keeper deleted the trip and Organic Maps' points.
            is StartupAction.Forget -> Unit
        }
    }

    /** A kept route is back in planning, or will be at the first position; another trip's route is left alone. */
    private fun restoreKept(activity: Activity, kept: TripSnapshot) {
        val sameTrip = routeFinish()?.let { !kept.supersededBy(it.first, it.second) } ?: false
        if (sameTrip || fromPosition != null) {
            resumed = true
            startsByItself = false
            VoltAutoStops.restore(ResumePlan.of(kept, emptyList(), null).chargeStops)
            VoltDriverChoices.keep(activity, kept)
        }
        if (fromPosition != null) startFromHere(activity)
    }

    private fun offer(activity: Activity, s: TripSnapshot) {
        val ctx = activity.applicationContext
        val charging = s.charging && ChargeSessions.belongsTo(VoltChargeStore.openSession(ctx), s)
        VoltResumeSheet.show(
            activity,
            object : VoltResumeSheet.Trip {
                private var hold = levelDecision(activity, s)

                override fun card(): ResumeCard {
                    // The level shown last is the one the preparation gets: a reading may arrive while the sheet waits.
                    hold = levelDecision(activity, s)
                    return ResumeCard.of(s, hold.level, charging)
                }

                override fun resume() = resume(activity, s, hold)

                override fun abandon() {
                    keeper.end()
                    VoltDriverChoices.clear(ctx)
                }
            },
        )
    }

    /**
     * The level decision of the card, made now with the preparation's rule (B5) and held for it (N2): the trip's
     * vehicle's when it is the active one, else the level is checked by the preparation and the card says nothing.
     */
    private fun levelDecision(ctx: Context, s: TripSnapshot): ResumeLevelHold {
        val sameVehicle = s.vehicleId == null || s.vehicleId == VoltGarage.selected(ctx)?.id
        val t = VoltVehicle.snapshot()
        return if (sameVehicle) {
            ResumeLevelHold.decide(t.battery, t.usable, now())
        } else {
            ResumeLevelHold(ResumeLevel.Asked(null, null), now())
        }
    }

    private fun resume(activity: Activity, s: TripSnapshot, hold: ResumeLevelHold) {
        // The preparation uses the level the card just announced (one decision, N2).
        levelHold = TripKey.place(s.destination.lat, s.destination.lon) to hold
        val garage = VoltGarage.get(activity)
        val plan = ResumePlan.of(s, garage.vehicles.map { it.id }, garage.selectedId)
        // The trip's vehicle first: the plan, the level and the OBD2 profile are its own.
        plan.selectVehicleId?.let { id -> VoltGarage.update(activity) { it.select(id) } }
        // VoltNav's stops come back as VoltNav's: a new plan may replace them, never the driver's own stops.
        VoltAutoStops.restore(plan.chargeStops)
        // The chargers chosen with « Remplacer » or taken off stay so, and the stops are checked, not planned again.
        VoltTripPrep.resumeFrom(s)
        startsByItself = plan.startGuidance
        // Organic Maps' points (or the snapshot when they are gone), written again at once; the snapshot stays (N2).
        val trip = keeper.resume(s, now()) { rebuildFrom(activity, it) }
        resumed = true
        askedAtMs = SystemClock.elapsedRealtime()
        resumedPlan = if (fromPosition == null) VoltResumeStart.planKey() else null
        allowStart()
        startFromHere(activity)
        if (trip.charging && ChargeSessions.belongsTo(VoltChargeStore.openSession(activity), trip)) {
            activity.startActivity(VoltChargeActivity.intent(activity))
        }
    }

    /**
     * Right after a restart the first position is often still to come, or is the last known one: Organic Maps then
     * restores the route from the trip's origin. The resumed route starts from the car as soon as its position is
     * known ([ResumeOrigin]), however late; the guidance waits for it ([VoltResumeStart]).
     */
    private fun startFromHere(context: Context) {
        val unplanned = fromPosition
        stopWaiting()
        fromPosition = unplanned
        val helper = MwmApplication.from(context).locationHelper
        val title = context.getString(app.organicmaps.sdk.R.string.core_my_position)
        val wait = object : LocationListener, Runnable {
            override fun onLocationUpdated(location: Location) = run()

            override fun run() {
                main.removeCallbacks(this)
                val c = RoutingController.get()
                val planned = c.isPlanning || fromPosition != null
                if (!keeper.tripRoute || c.isNavigating || !planned) {
                    VoltResumeStart.revoke()
                    return stopWaiting()
                }
                val here = helper.savedLocation ?: return
                fromPosition?.let { trip ->
                    // The driver may plan something else meanwhile.
                    if (!c.isPlanning && !fixOf(here).isFresh) return
                    fromPosition = null
                    if (!c.isPlanning) planFrom(here, title, trip)
                    return
                }
                when (origin(here)) {
                    // The map gets the position a moment after this listener: no need to wait for the next one.
                    ResumeOrigin.Step.WAIT -> if (!mapHasPosition()) main.postDelayed(this, MAP_POSITION_MS)

                    ResumeOrigin.Step.REBUILD -> {
                        replaceStart(title, here.latitude, here.longitude)
                        c.checkAndBuildRoute()
                    }

                    ResumeOrigin.Step.READY -> if (!VoltResumeStart.tryStart()) stopWaiting()
                }
            }
        }
        waiting = wait
        helper.addListener(wait)
    }

    /** A resumed trip without any place to start from is planned at the first position. */
    private fun planFrom(here: Location, title: String, trip: TripSnapshot) {
        plan(title, trip, here.latitude to here.longitude, true)
        // Long after the driver asked, they start themselves.
        if (SystemClock.elapsedRealtime() - askedAtMs > ResumeStart.WINDOW_MS) startsByItself = false
        resumedPlan = VoltResumeStart.planKey()
        allowStart()
    }

    private var askedAtMs = 0L

    private var waiting: LocationListener? = null

    private fun stopWaiting() {
        fromPosition = null
        val listener = waiting ?: return
        waiting = null
        (listener as? Runnable)?.let(main::removeCallbacks)
        appContext?.let { MwmApplication.from(it).locationHelper.removeListener(listener) }
    }

    /** The planned route starts from the car's present position: a resumed guidance may start on it. */
    internal fun routeStartsHere(): Boolean {
        val here = appContext?.let { MwmApplication.from(it).locationHelper.savedLocation } ?: return false
        return origin(here) == ResumeOrigin.Step.READY
    }

    private fun origin(here: Location): ResumeOrigin.Step {
        val c = RoutingController.get()
        return ResumeOrigin.step(
            fixOf(here),
            c.startPoint?.let { ResumeOrigin.Start(it.lat, it.lon, it.isMyPosition) },
            mapHasPosition(),
            c.isBuilding || routeBuilding(),
        )
    }

    private fun fixOf(l: Location): ResumeOrigin.Fix {
        val ageMs = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / NANOS_PER_MS
        return ResumeOrigin.Fix(l.latitude, l.longitude, ageMs)
    }

    /** The preparation reacts to a failure at once: later than that, nobody builds the route again. */
    private const val FAILED_MS = 500L
    private const val MAP_POSITION_MS = 300L
    private const val NANOS_PER_MS = 1_000_000L

    /** Engine calls, replaced by JVM tests. */
    internal var mapHasPosition: () -> Boolean = {
        Map.isEngineCreated() &&
            LocationState.getMode().let { it != PENDING_POSITION && it != NOT_FOLLOW_NO_POSITION }
    }
    internal var routeBuilding: () -> Boolean = { Framework.nativeIsRouteBuilding() }
    internal var routeFinish: () -> Pair<Double, Double>? = {
        val finish = Framework.nativeGetRoutePoints().lastOrNull { it.mPointType == RouteMarkType.Finish }
        finish?.let { it.mLat to it.mLon }
    }

    /** `Framework.nativeReplaceRoutePoint` for the start, replaced by JVM tests. */
    internal var replaceStart: (String, Double, Double) -> Unit = { title, lat, lon ->
        Framework.nativeReplaceRoutePoint(title, "", RouteMarkType.Start, 0, true, lat, lon)
    }

    /** The trip to plan at the first position: nothing tells where it starts. */
    private var fromPosition: TripSnapshot? = null

    /** Organic Maps' points are gone: the route comes back from the snapshot, from here, in planning. */
    private fun rebuildFrom(activity: Activity, s: TripSnapshot) {
        val here = MwmApplication.from(activity).locationHelper.savedLocation?.let { it.latitude to it.longitude }
        val from = here ?: s.lastLat?.let { lat -> s.lastLon?.let { lat to it } }
        if (from == null) {
            fromPosition = s
            Toast.makeText(activity, R.string.volt_resume_waiting, Toast.LENGTH_LONG).show()
            return
        }
        plan(activity.getString(app.organicmaps.sdk.R.string.core_my_position), s, from, here != null)
    }

    /** Puts the trip's points on the map and builds its route, replaced by JVM tests. */
    internal var plan: (String, TripSnapshot, Pair<Double, Double>, Boolean) -> Unit = { title, s, from, isPosition ->
        Framework.nativeRemoveRoutePoints()
        Framework.nativeAddRoutePoint(title, "", RouteMarkType.Start, isPosition, from.first, from.second, false)
        s.stopsLeft.forEach {
            Framework.nativeAddRoutePoint(it.title, "", RouteMarkType.Intermediate, false, it.lat, it.lon, false)
        }
        val d = s.destination
        Framework.nativeAddRoutePoint(d.title, d.detail.orEmpty(), RouteMarkType.Finish, false, d.lat, d.lon, false)
        RoutingController.get().rebuildLastRoute()
    }

    private fun arrived(s: TripSnapshot): Boolean {
        val km = s.remainingKm
        return km != null && km <= ResumePolicy.ARRIVED_KM
    }

    private fun nearCharger(s: TripSnapshot): Boolean = ResumePolicy.stoppedAtCharger(s, PAUSE_NEAR_CHARGER_KM)

    private fun prefs() = appContext?.let { PreferenceManager.getDefaultSharedPreferences(it) }

    private fun now() = System.currentTimeMillis()
}

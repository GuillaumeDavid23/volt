package fr.hexoria.volt.app

import android.app.Activity
import android.content.Context
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.preference.PreferenceManager
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.Map
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.location.LocationListener
import app.organicmaps.sdk.location.LocationState
import app.organicmaps.sdk.location.LocationState.NOT_FOLLOW_NO_POSITION
import app.organicmaps.sdk.location.LocationState.PENDING_POSITION
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import fr.hexoria.volt.app.maps.VoltMapsDownload
import fr.hexoria.volt.app.maps.VoltNoMap
import fr.hexoria.volt.app.ui.VoltResumeSheet
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverNotice
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.ChargeSessions
import fr.hexoria.volt.ev.trip.OpenSession
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.RestoredRoute
import fr.hexoria.volt.ev.trip.ResumeCard
import fr.hexoria.volt.ev.trip.ResumeLevel
import fr.hexoria.volt.ev.trip.ResumeLevelHold
import fr.hexoria.volt.ev.trip.ResumeOrigin
import fr.hexoria.volt.ev.trip.ResumePlan
import fr.hexoria.volt.ev.trip.ResumePolicy
import fr.hexoria.volt.ev.trip.RoutePick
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

/**
 * Smart resume of an interrupted trip (Waze-like). While guiding, the trip is saved every minute and at each event
 * (start, charge, end) in a neutral JSON ([TripSnapshot]), next to the route points Organic Maps already saves.
 * At the next start, [TripKeeper.startup] decides: a trip still running (the process survived) is simply shown; a
 * finished, expired or obviously different one is forgotten; a kept one comes back in planning; otherwise a card
 * offers « Reprendre votre trajet vers … ? ». « Reprendre » only brings the trip back in planning: the guidance
 * starts when the driver taps « Démarrer » on the plan then shown, never by itself nor later for an earlier tap.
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
    private const val TAG = "VoltTrip"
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
        override fun read(): String? = appContext?.let { VoltSavedState.string(it, KEY) }

        override fun write(json: String) {
            appContext?.let { VoltSavedState.put(it, KEY to json) }
        }

        override fun clear() {
            appContext?.let { VoltSavedState.put(it, KEY to null) }
        }
    }

    private val points = object : SavedRoutePoints {
        override fun hasSaved(): Boolean = RoutingController.get().hasSavedRoute()

        override fun saveNow() = saveRoutePointsNow()

        override fun saveAsOrganicMaps() = RoutingController.get().saveRoute()

        override fun restore(): RestoredRoute? {
            val end = if (RoutingController.get().restoreRoute()) routeFinish() else null
            return end?.let { RestoredRoute(it, savedStops().filterNot { s -> s.passed }.map { s -> s.lat to s.lon }) }
        }

        override fun delete() = RoutingController.get().deleteSavedRoute()
    }

    private var keeper = TripKeeper(store, points)

    /** `Framework.nativeSaveRoutePoints`, replaced by JVM tests (a native method cannot be mocked). */
    internal var saveRoutePointsNow: () -> Unit = { Framework.nativeSaveRoutePoints() }

    /** `Framework.nativeGetRoutePoints`, replaced by JVM tests. */
    internal var routePoints: () -> Array<RouteMarkData> = { Framework.nativeGetRoutePoints() }

    /** `Framework.nativeGetRoutePick`, replaced by JVM tests. */
    internal var routePick: () -> DoubleArray? = { Framework.nativeGetRoutePick() }

    /** `Framework.nativeSetResumedRoutePick`, replaced by JVM tests. */
    internal var setRoutePick: (Double, Double, DoubleArray?) -> Unit = { lat, lon, pick ->
        Framework.nativeSetResumedRoutePick(lat, lon, pick)
    }

    /** `Framework.nativeGetRouteFollowingInfo`, replaced by JVM tests. */
    internal var guidance: () -> RoutingInfo? = { runCatching { Framework.nativeGetRouteFollowingInfo() }.getOrNull() }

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
        keeper.keepRoute(savedStops())
    }

    /** Replaces Organic Maps' save of the route points in MwmActivity.onSaveInstanceState. */
    @JvmStatic
    fun saveRoute() {
        // No route until its maps are there, which can take until the next Wi-Fi: the trip outlives the app meanwhile.
        if (!RoutingController.get().isNavigating && VoltMapsDownload.bringsMapsOfTrip()) {
            saveRoutePointsNow()
        } else {
            keeper.saveOnPause(routeState())
        }
    }

    /**
     * The driver closed the planning (MwmActivity.onPlanningCancelled): a kept or resumed trip ends there, with its
     * chargers. A plan screen dropped after a process death ends nothing ([TripKeeper.planningClosed]).
     */
    @JvmStatic
    fun onPlanningClosed() {
        VoltNavRoutes.forgetPause()
        VoltTripPrep.forgetTrip()
        val live = keeper.tripRoute
        // « Votre trajet reste enregistré » was told: closing the plan without a route does not erase it.
        val ended = keeper.planningClosed(keep = VoltRouteFailure.toldSaved)
        if (!live) return
        VoltRouteFailure.forget()
        stopWaiting()
        levelHold = null
        if (!ended) return
        appContext?.let { VoltDriverChoices.clear(it) }
    }

    /** The resume card's level decision and the destination of its trip ([TripKey.place]), for the preparation. */
    private var levelHold: Pair<String, ResumeLevelHold>? = null

    /**
     * The level the preparation of the resumed trip to [finish] uses: the one its card announced ([ResumeLevelHold]),
     * null when there was no card for it, the hold is over or a newer reading came (campaign 5, N2). During a charge,
     * the level it leaves the charger with.
     */
    internal fun heldLevel(finish: String?, battery: BatteryState?, usable: Boolean): BatteryInput? {
        appContext?.let { VoltLevelQuestions.levelLeavingWith(it) }?.let { return it }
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
    internal fun onRouteBuilt() {
        VoltRouteFailure.onRouteBuilt()
        val pick = RoutePick.of(routePick())
        keeper.routeBuilt(routeState(), routeFinish(), savedStops(), pick)
        tellIfNotPicked(pick)
    }

    /** The second toll-free route asked for in [stayOnRoute], until a route is built. */
    private var secondAsked = false

    /** Resumed on another route than the one picked, or not surely on it: never without a word. */
    private fun tellIfNotPicked(pick: RoutePick?) {
        if (!secondAsked || !resumed || pick == null) return
        secondAsked = false
        if (pick.secondFrom != null) return
        appContext?.let { Toast.makeText(it, R.string.volt_resume_route_to_check, Toast.LENGTH_LONG).show() }
        DriverQuestions.board.tell(DriverNotice.ROUTE_TO_CHECK)
    }

    /** « Réessayer »: from the present position when it is known, else from the same start. */
    internal fun retry(context: Context) {
        if (resumedTripId() == null) return
        startFromHere(context)
        val c = RoutingController.get()
        if (!c.isPlanning || c.isBuilding || routeBuilding()) return
        val here = VoltCarPosition.last(context)
        if (here != null && origin(here) == ResumeOrigin.Step.REBUILD) {
            val title = context.getString(app.organicmaps.sdk.R.string.core_my_position)
            replaceStart(title, here.latitude, here.longitude)
        }
        c.checkAndBuildRoute()
    }

    /** The trip whose route is planned after « Reprendre » (or restored at start); null once it is guided or over. */
    internal fun resumedTripId(): String? = if (resumed && keeper.tripRoute) keeper.snapshot()?.tripId else null

    private var resumed = false

    /** A resumed trip whose route does not start from the car, or not surely: its position is old or unknown. */
    @JvmStatic
    fun waitsForPosition(): Boolean = resumedTripId() != null && !routeStartsHere()

    /**
     * « Start » on the phone or in the car. Refused while the plan is still being worked out, and for a resumed trip
     * until its route starts from the car: the driver taps again on the plan then shown. A tap is never kept for later.
     */
    internal fun mayStart(): Boolean {
        val ctx = appContext ?: return true
        if (VoltResumeStart.passes()) return true
        val refused = when {
            VoltResumeStart.isRestoring() || VoltTripPrep.isWorking() -> R.string.volt_start_preparing

            VoltTripPrep.state() is PrepState.WaitingForStations -> R.string.volt_start_preparing

            waitsForPosition() -> {
                startFromHere(ctx)
                R.string.volt_resume_waiting
            }

            // The charges of a trip taken up cannot be checked without a level: the panel asks for it.
            resumedTripId() != null && VoltTripPrep.state() is PrepState.NeedsBattery -> R.string.volt_car_prep_level

            else -> return !VoltDeparture.startsTooEarly(ctx)
        }
        VoltResumeStart.refuse(ctx, refused)
        return false
    }

    /**
     * « Start » tapped while it is disabled: the route is [building], or its charges are being worked out. Said, as in
     * [mayStart]; any other reason is already on the panel.
     */
    @JvmStatic
    fun onEarlyStart(context: Context, building: Boolean) {
        val working = VoltTripPrep.isWorking() || VoltResumeStart.isRestoring()
        Log.i(TAG, "Start tapped early: building=$building, working=$working")
        if (VoltResumeStart.mayLeaveAnyway()) return VoltResumeStart.refuse(context, R.string.volt_start_preparing)
        if (!building && !working) return
        Toast.makeText(context, R.string.volt_start_preparing, Toast.LENGTH_SHORT).show()
    }

    /**
     * The guidance of [tripId] starts with a session open. The car left the charger while the route was prepared: the
     * charge is over. It is still there: it charges, for this trip from now on. Another trip's (or none's) with
     * nothing known of the car is over, the car is driving (N3).
     */
    private fun settleCharge(ctx: Context, tripId: String) {
        val session = VoltChargeStore.openSession(ctx) ?: return
        val otherTrip = ChargeSessions.closeAtGuidanceStart(session, tripId)
        when {
            VoltLevelQuestions.closeIfLeft(ctx, sameTrip = !otherTrip) -> Unit
            !otherTrip -> Unit
            VoltLevelQuestions.stillAtCharger(ctx) -> VoltChargeStore.adopt(ctx, tripId)
            else -> VoltChargeStore.end(ctx, null)
        }
    }

    /** At start: a trip saved as driving while its charge is open (written apart by older versions) charges. */
    internal fun reconcileCharge(ctx: Context) {
        val trip = keeper.snapshot() ?: return
        val session = VoltChargeStore.openSession(ctx) ?: return
        if (session.tripId == trip.tripId && !trip.charging) keeper.charging(true, session, now())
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
            VoltNavRoutes.forgetPause()
            // Written together: a death in between never leaves the trip driving with a charge open.
            VoltSavedState.together(ctx) {
                save(guidedStatus(ctx), started = true)?.tripId?.let { settleCharge(ctx, it) }
                guidedStatus(ctx).takeIf { it != keeper.snapshot()?.status }?.let { save(it) }
            }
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

    private fun savedStops(points: Array<RouteMarkData> = routePoints()): List<SavedStop> =
        points.filter { it.mPointType == RouteMarkType.Intermediate }.map {
            SavedStop(it.mLat, it.mLon, it.mTitle.orEmpty(), VoltAutoStops.entry(it)?.stationId, it.mIsPassed)
        }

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
        val position = VoltCarPosition.last(ctx)
        val battery = VoltVehicle.snapshot().battery
        // The cached one is from when the route was built: the whole route, not what is left.
        val info = if (RoutingController.get().isNavigating) guidance() else RoutingController.get().cachedRoutingInfo
        val (pinned, excluded) = VoltDriverChoices.forSnapshot(TripKey.place(finish.mLat, finish.mLon))
        val snapshot = TripSnapshot(
            status = status,
            destination = SavedStop(
                finish.mLat,
                finish.mLon,
                finish.mTitle.orEmpty(),
                detail = finish.mSubtitle?.takeIf { it.isNotBlank() },
            ),
            stops = savedStops(points),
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
            routePick = RoutePick.of(routePick()),
        )
        return if (started) keeper.guidanceStarted(snapshot, now()) else keeper.record(snapshot, now())
    }

    /**
     * Replaces Organic Maps' silent route restore at start. Returns without doing anything when there is nothing
     * saved; restores directly a route VoltNav did not save (walking, cycling).
     */
    @JvmStatic
    fun onStartup(activity: Activity) = startup(activity) { offer(activity, it) }

    /** What [restoreInCar] found. */
    enum class CarRestore { NOTHING, PLANNING, GUIDING }

    /**
     * The same start without any screen of the phone (Android Auto alone after a kill): an interrupted trip comes back
     * in planning, as « Reprendre » would bring it, without the card. The guidance is never started.
     */
    @JvmStatic
    fun restoreInCar(context: Context): CarRestore {
        val controller = RoutingController.get()
        if (!controller.isNavigating && !controller.isPlanning) {
            startup(context) { resume(context, it, levelDecision(context, it)) }
        }
        return when {
            controller.isNavigating -> CarRestore.GUIDING
            controller.isPlanning || fromPosition != null -> CarRestore.PLANNING
            else -> CarRestore.NOTHING
        }
    }

    private fun startup(context: Context, offer: (TripSnapshot) -> Unit) {
        // The screen turned while a trip already taken up waits for its first position.
        if (fromPosition != null) return
        reconcileCharge(context)
        val controller = RoutingController.get()
        if (!controller.hasSavedRoute() && keeper.snapshot() == null) {
            // Organic Maps' own fallback, unchanged when there is nothing saved.
            controller.restoreRoute()
            return
        }
        // An old or vague position never decides that the trip is over: it would be erased.
        val here = VoltCarPosition.last(context)
        val at = here?.takeIf { fixOf(it).isFresh && it.hasAccuracy() && it.accuracy <= ResumeOrigin.PRECISE_M }
            ?.let { it.latitude to it.longitude }
        // Before its route is built again, if it is; the card's « Reprendre » does it later.
        val shown = controller.isNavigating || controller.isPlanning
        val action = keepingRoute(keeper.snapshot().takeUnless { shown }) {
            keeper.startup(now(), controller.isNavigating, at) { rebuildFrom(context, it) }
        }
        when (action) {
            // Organic Maps' own fallback, unchanged when there is nothing saved.
            StartupAction.Nothing -> controller.restoreRoute()

            StartupAction.ShowRunning -> Unit

            // Restored (or rebuilt from the snapshot) and written again by the keeper; the kept route's charging stops
            // stay VoltNav's, so a new plan may replace them, and its chargers stay the driver's, when the restored
            // route is that trip's.
            is StartupAction.RestorePlanning -> action.kept?.let { restoreKept(context, it) }

            is StartupAction.Offer -> offer(action.snapshot)

            // The keeper deleted the trip and Organic Maps' points.
            is StartupAction.Forget -> Unit
        }
    }

    /** The next route of this trip is of the kind it was on, and no automatic choice takes its place. */
    private fun stayOnRoute(s: TripSnapshot) {
        val pick = s.routePick ?: return
        setRoutePick(s.destination.lat, s.destination.lon, pick.values)
        secondAsked = pick.secondFrom != null
        VoltPreferredRoute.driverChose(TripKey.place(s.destination.lat, s.destination.lon))
    }

    private fun keepingRoute(last: TripSnapshot?, startup: () -> StartupAction): StartupAction {
        last?.let(::stayOnRoute)
        val action = startup()
        if (action !is StartupAction.RestorePlanning && last?.routePick != null) {
            setRoutePick(last.destination.lat, last.destination.lon, null)
            secondAsked = false
            VoltPreferredRoute.forget()
        }
        return action
    }

    /** A kept route is back in planning, or will be at the first position; another trip's route is left alone. */
    private fun restoreKept(context: Context, kept: TripSnapshot) {
        val sameTrip = routeFinish()?.let { !kept.supersededBy(it.first, it.second) } ?: false
        if (sameTrip || fromPosition != null) {
            resumed = true
            VoltResumeStart.begin()
            VoltAutoStops.restore(ResumePlan.of(kept, emptyList(), null).chargeStops)
            VoltDriverChoices.keep(context, kept)
        }
        if (fromPosition != null) startFromHere(context)
    }

    private fun offer(activity: Activity, s: TripSnapshot) {
        val ctx = activity.applicationContext
        val ofThisTrip = s.charging && ChargeSessions.belongsTo(VoltChargeStore.openSession(ctx), s)
        val charge = VoltChargeStore.active(ctx)?.takeIf { ofThisTrip }
        VoltResumeSheet.show(
            activity,
            object : VoltResumeSheet.Trip {
                private var hold = levelDecision(activity, s)

                override fun card(): ResumeCard {
                    // The level shown last is the one the preparation gets: a reading may arrive while the sheet waits.
                    hold = levelDecision(activity, s)
                    return ResumeCard.of(s, hold.level, charge)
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
    internal fun levelDecision(ctx: Context, s: TripSnapshot): ResumeLevelHold {
        val sameVehicle = s.vehicleId == null || s.vehicleId == VoltGarage.selected(ctx)?.id
        val t = VoltVehicle.snapshot()
        return if (sameVehicle) {
            // A level that would leave the guidance soon after is asked again instead of announced.
            val lasts = t.battery?.let(VoltSetup.estimate::carriesOn) ?: false
            val level = ResumeLevel.sinceTyped(t.battery, VoltSetup.estimate.lastBattery, now())
            ResumeLevelHold.decide(level, t.usable && lasts, now())
        } else {
            ResumeLevelHold(ResumeLevel.Asked(null, null), now())
        }
    }

    private fun resume(context: Context, s: TripSnapshot, hold: ResumeLevelHold) {
        // The preparation uses the level the card just announced (one decision, N2).
        // Not during a charge: the card announces none, and the level is the one the car leaves with.
        levelHold = (TripKey.place(s.destination.lat, s.destination.lon) to hold)
            .takeIf { VoltChargeStore.active(context) == null }
        val garage = VoltGarage.get(context)
        val plan = ResumePlan.of(s, garage.vehicles.map { it.id }, garage.selectedId)
        // The trip's vehicle first: the plan, the level and the OBD2 profile are its own.
        plan.selectVehicleId?.let { id -> VoltGarage.update(context) { it.select(id) } }
        // VoltNav's stops come back as VoltNav's: a new plan may replace them, never the driver's own stops.
        VoltAutoStops.restore(plan.chargeStops)
        // The chargers chosen with « Remplacer » or taken off stay so, and the stops are checked, not planned again.
        VoltTripPrep.resumeFrom(s)
        if (plan.vehicleGone) Toast.makeText(context, R.string.volt_resume_vehicle_gone, Toast.LENGTH_LONG).show()
        // Organic Maps' points (or the snapshot when they are gone), written again at once; the snapshot stays (N2).
        stayOnRoute(s)
        val trip = keeper.resume(s, now()) { rebuildFrom(context, it) }
        resumed = true
        VoltResumeStart.begin()
        startFromHere(context)
        val charging = trip.charging && ChargeSessions.belongsTo(VoltChargeStore.openSession(context), trip)
        if (charging && context is Activity) {
            context.startActivity(VoltChargeActivity.intent(context))
        }
        // Killed on the road a moment ago: « Reprendre » is enough, the driver has nothing to look at again.
        if (context is Activity && fromPosition == null && ResumePolicy.wasJustGuided(s, now())) {
            VoltGuidanceReturn.afterInterruption(context)
        }
    }

    /**
     * Right after a restart the first position is often still to come, or is the last known one: Organic Maps then
     * restores the route from the trip's origin. The resumed route starts from the car as soon as its position is
     * known ([ResumeOrigin]), however late; « Démarrer » waits for it ([mayStart]).
     */
    private fun startFromHere(context: Context) {
        val unplanned = fromPosition
        stopWaiting()
        fromPosition = unplanned
        val helper = MwmApplication.from(context).locationHelper
        val title = context.getString(app.organicmaps.sdk.R.string.core_my_position)
        val wait = object : LocationListener, Runnable {
            /** No route was found from the car: a start that is a place is then the driver's own choice. */
            private var failedFromCar = false

            override fun onLocationUpdated(location: Location) = run()

            override fun run() {
                main.removeCallbacks(this)
                val c = RoutingController.get()
                val planned = c.isPlanning || fromPosition != null
                if (!keeper.tripRoute || c.isNavigating || !planned) return stopWaiting()
                val here = VoltCarPosition.last(context) ?: return
                fromPosition?.let { trip ->
                    // The driver may plan something else meanwhile.
                    if (!c.isPlanning && !fixOf(here).isFresh) return
                    fromPosition = null
                    if (!c.isPlanning) planFrom(here, title, trip)
                    return
                }
                val start = c.startPoint
                if (failedFromCar && start != null && !start.isMyPosition) return stopWaiting()
                failedFromCar = failedFromCar || (c.isErrorEncountered && start?.isMyPosition == true)
                when (nextStep(here, start)) {
                    // The map gets the position a moment after this listener: no need to wait for the next one.
                    ResumeOrigin.Step.WAIT -> if (!mapHasPosition()) main.postDelayed(this, MAP_POSITION_MS)

                    ResumeOrigin.Step.REBUILD -> {
                        replaceStart(title, here.latitude, here.longitude)
                        c.checkAndBuildRoute()
                    }

                    // Without a route yet, the wait goes on: it may still fail.
                    ResumeOrigin.Step.READY -> if (c.isBuilt) {
                        stopWaiting()
                        VoltGuidanceReturn.later()
                    }
                }
            }
        }
        waiting = wait
        helper.addListener(wait)
    }

    /** A resumed trip without any place to start from is planned at the first position. */
    private fun planFrom(here: Location, title: String, trip: TripSnapshot) =
        plan(title, trip, here.latitude to here.longitude, true)

    private var waiting: LocationListener? = null

    private fun stopWaiting() {
        fromPosition = null
        val listener = waiting ?: return
        waiting = null
        (listener as? Runnable)?.let(main::removeCallbacks)
        appContext?.let { MwmApplication.from(it).locationHelper.removeListener(listener) }
    }

    /** The planned route starts from the car's present position: its guidance may start. */
    internal fun routeStartsHere(): Boolean {
        val here = appContext?.let(VoltCarPosition::last) ?: return false
        return origin(here) == ResumeOrigin.Step.READY
    }

    private fun nextStep(here: Location, start: MapObject?): ResumeOrigin.Step {
        val step = origin(here)
        if (step == ResumeOrigin.Step.WAIT || !RoutingController.get().isErrorEncountered) return step
        val startHasMap = start == null || VoltNoMap.covers(start.lat, start.lon)
        return ResumeOrigin.afterFailure(step, startHasMap, VoltNoMap.covers(here.latitude, here.longitude))
    }

    private fun origin(here: Location): ResumeOrigin.Step {
        val c = RoutingController.get()
        val parked = appContext?.let { VoltCarPosition.isParked(it, here) } ?: false
        return ResumeOrigin.step(
            fixOf(here),
            c.startPoint?.let { ResumeOrigin.Start(it.lat, it.lon, it.isMyPosition) },
            mapHasPosition(),
            c.isBuilding || routeBuilding(),
            if (parked) ResumeOrigin.NEAR_CHARGER_KM else ResumeOrigin.NEAR_KM,
        )
    }

    private fun fixOf(l: Location): ResumeOrigin.Fix {
        val ageMs = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / NANOS_PER_MS
        return ResumeOrigin.Fix(l.latitude, l.longitude, ageMs)
    }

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
    private fun rebuildFrom(context: Context, s: TripSnapshot) {
        val here = VoltCarPosition.last(context)?.let { it.latitude to it.longitude }
        val from = here ?: s.lastLat?.let { lat -> s.lastLon?.let { lat to it } }
        if (from == null) {
            fromPosition = s
            Toast.makeText(context, R.string.volt_resume_waiting, Toast.LENGTH_LONG).show()
            return
        }
        plan(context.getString(app.organicmaps.sdk.R.string.core_my_position), s, from, here != null)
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

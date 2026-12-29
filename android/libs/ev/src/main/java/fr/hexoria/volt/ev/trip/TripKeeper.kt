package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin

/** Where the trip snapshot is kept (the app: its preferences, written with commit). */
interface SnapshotStore {
    fun read(): String?

    fun write(json: String)

    fun clear()
}

/**
 * Organic Maps' saved route points, as its `RoutingController` and core handle them. Loading them CONSUMES the file
 * (`RoutingManager::ReadAndDeleteSavedRoutePoints`), and Organic Maps' own save on pause DELETES it in planning until
 * the route is built: the two ways a live trip lost its route (campaign 3 A3, campaign 4 N2).
 */
interface SavedRoutePoints {
    fun hasSaved(): Boolean

    /** The current route marks to disk, whatever the routing state (`Framework.nativeSaveRoutePoints`). */
    fun saveNow()

    /** Organic Maps' save on pause (`RoutingController.saveRoute`): may delete the file in planning. */
    fun saveAsOrganicMaps()

    /**
     * Loads the saved points (the file is consumed) and builds the route in planning. Returns the restored route, null
     * when nothing was restored (empty or unreadable file, or route points already there).
     */
    fun restore(): RestoredRoute?

    fun delete()
}

/** Where Organic Maps' restored route goes (lat to lon): its stops still ahead, in order, and its end. */
data class RestoredRoute(val finish: Pair<Double, Double>, val stops: List<Pair<Double, Double>> = emptyList())

/** The routing state when the activity saves its state or a route is built. */
data class RouteState(val navigating: Boolean, val planning: Boolean, val built: Boolean)

/** An open charging session, by the trip it was started on (null: outside a trip, or saved before trip ids). */
data class OpenSession(val tripId: String?)

/**
 * A charging session belongs to the trip it was started on, never to a later one (campaign 4, N3: a session opened
 * on an Amiens trip and never ended turned a « Stop and keep the route » on a Royan trip into a charging resume).
 */
object ChargeSessions {
    /** [session] is this trip's. A session saved before trip ids counts only for a trip that was charging. */
    @JvmStatic
    fun belongsTo(session: OpenSession?, trip: TripSnapshot?): Boolean {
        if (session == null || trip == null) return false
        val id = session.tripId ?: return trip.charging
        return id == trip.tripId
    }

    /**
     * Guidance starts on [tripId] while [session] is open: a session of another trip (or of none) is over, the car is
     * driving. It is closed without recording, as « Stop without recording » would.
     */
    @JvmStatic
    fun closeAtGuidanceStart(session: OpenSession?, tripId: String): Boolean =
        session != null && session.tripId != tripId
}

/** The identity of a trip across process deaths, resumes and pauses. */
object TripIds {
    /**
     * The id of the trip guided (or saved) to ([destLat], [destLon]) at [nowMs]: the [previous] trip's while it is the
     * same journey (same destination, not finished), else a new one.
     */
    @JvmStatic
    fun idFor(previous: TripSnapshot?, destLat: Double, destLon: Double, nowMs: Long): String {
        val same = previous?.takeIf { it.status != TripSnapshot.Status.FINISHED && !it.supersededBy(destLat, destLon) }
        return same?.tripId ?: "trip-$nowMs"
    }
}

/** What the end of a guidance makes of the trip. */
object GuidanceEnd {
    /**
     * « Stop and keep the route » wins over everything: the route comes back in planning, never as a charging resume.
     * Then a session of THIS trip (charging), the arrival, a stop near one of VoltNav's chargers (a pause), else a
     * cancel.
     */
    @JvmStatic
    fun status(kept: Boolean, chargingThisTrip: Boolean, arrived: Boolean, nearCharger: Boolean): TripSnapshot.Status =
        when {
            kept -> TripSnapshot.Status.CANCELLED
            chargingThisTrip -> TripSnapshot.Status.CHARGING
            arrived -> TripSnapshot.Status.FINISHED
            nearCharger -> TripSnapshot.Status.DRIVING
            else -> TripSnapshot.Status.CANCELLED
        }
}

/**
 * The battery line of the resume card, from the same reading and the same rule as the preparation that follows
 * ([BatteryInput.choose]): the card never announces a level that is then asked again (campaign 4, B5: « Last known
 * battery level: 80 % (48 s) », then the question, the typed level being past its 30 min).
 *
 * An estimate is dated by its last update, not by the level it carries on from: its [uncertaintyPoints] is what the
 * card says of it, never that age (campaign 5, N2: « 80 % (estimate, 2 s) », « too old (3 s) »).
 */
sealed interface ResumeLevel {
    /** The preparation will use this level; [ageMs] is the reading's age, [uncertaintyPoints] an estimate's. */
    data class Used(
        val socPercent: Double,
        val origin: DataOrigin,
        val ageMs: Long,
        val uncertaintyPoints: Double? = null,
    ) : ResumeLevel

    /** The preparation will ask; [lastSocPercent] is the last known level, too old or too uncertain, if any. */
    data class Asked(val lastSocPercent: Double?, val ageMs: Long?, val uncertaintyPoints: Double? = null) :
        ResumeLevel

    companion object {
        /** Closer than this, the typed level is still the car's. */
        private const val USED_POINTS = 1.0

        /**
         * The [battery] level a trip is taken up with. A typed one holds for a few minutes of driving, but the car has
         * used some since: the [estimate] that follows it from there is then nearer than the figure typed.
         */
        @JvmStatic
        fun sinceTyped(battery: BatteryState?, estimate: BatteryState?, nowMs: Long): BatteryState? {
            if (battery?.origin != DataOrigin.MANUAL || estimate == null) return battery
            val follows = estimate.origin == DataOrigin.ESTIMATED && estimate.sourceTimeMs == battery.timestampMs
            val used = battery.socPercent - estimate.socPercent >= USED_POINTS
            return if (follows && used && estimate.usableAt(nowMs)) estimate else battery
        }

        @JvmStatic
        fun of(battery: BatteryState?, usable: Boolean, nowMs: Long): ResumeLevel {
            val estimate = battery?.takeIf { it.origin == DataOrigin.ESTIMATED }?.uncertaintyPoints
            // [usable] already says whether a level to confirm can be taken up.
            val level = battery?.copy(toConfirm = false)
            return when (val input = BatteryInput.choose(level, usable, assumeFull = false)) {
                is BatteryInput.Use -> Used(input.socPercent, input.origin, battery?.ageMs(nowMs) ?: 0L, estimate)
                is BatteryInput.Ask -> Asked(input.prefill, battery?.ageMs(nowMs), estimate)
            }
        }
    }
}

/**
 * The resume card's level decision, held for the preparation of the resumed trip: ONE decision, made once with one
 * reading and one clock, read by the card and by the preparation (campaign 5, N2: the card said « 80 % (estimate) »
 * or « will be asked », the preparation decided again a minute later, after the guidance had shortened the typed
 * level's validity or a GPS fix had changed the estimate's uncertainty, and did the opposite).
 *
 * It holds for [HOLD_MS] after the card (as long as a resumed guidance may start by itself), and until a reliable
 * reading arrives after it (the driver types a level, OBD2 answers): a new reading always wins over the decision.
 */
data class ResumeLevelHold(val level: ResumeLevel, val decidedAtMs: Long) {
    /** What the preparation uses at [nowMs] with the current [battery]; null when the hold is over. */
    fun input(battery: BatteryState?, usable: Boolean, nowMs: Long): BatteryInput? {
        if (nowMs < decidedAtMs || nowMs - decidedAtMs > HOLD_MS) return null
        val newer = battery != null && usable && battery.origin != DataOrigin.ESTIMATED &&
            battery.timestampMs > decidedAtMs
        if (newer) return null
        return when (level) {
            is ResumeLevel.Used -> since(level, battery?.takeIf { it.origin == DataOrigin.ESTIMATED }, usable)
            is ResumeLevel.Asked -> BatteryInput.Ask(level.lastSocPercent, battery?.origin)
        }
    }

    /**
     * Driven since the card, with VoltNav closed: the [estimate] is better than the level decided then. A doubt that
     * remains on that way is told on the road, it does not hold the driver here; a level lost is asked (null).
     */
    private fun since(level: ResumeLevel.Used, estimate: BatteryState?, usable: Boolean): BatteryInput? {
        val decided = BatteryInput.Use(level.socPercent, level.origin)
        if (estimate == null) return decided
        val lower = level.socPercent - estimate.socPercent > USED_SINCE_POINTS
        if (!usable && (lower || estimate.toConfirm)) return null
        return if (lower) decided.copy(socPercent = estimate.socPercent) else decided
    }

    companion object {
        const val HOLD_MS = 10 * 60_000L

        /** What rounding and a minute of driving explain. */
        private const val USED_SINCE_POINTS = 1.0

        /** The card's decision at [nowMs], from the reading the card shows. */
        @JvmStatic
        fun decide(battery: BatteryState?, usable: Boolean, nowMs: Long): ResumeLevelHold =
            ResumeLevelHold(ResumeLevel.of(battery, usable, nowMs), nowMs)
    }
}

/**
 * Keeps the trip across any number of process deaths: the snapshot ([SnapshotStore]) is written at every transition
 * (guidance start and stop, periodic, charging start and end, resume, restore, any change of stops, vehicle, choices
 * or level) and deleted only by an explicit end: arrival, cancel, a new trip, the resume card's « new trip », expiry.
 * Organic Maps' route points ([SavedRoutePoints]) are written again right after each restore and kept while a live
 * trip's route is rebuilt in planning. Pure, so a JVM test replays N consecutive deaths.
 *
 * The guidance is never started here, nor by a resume: only the driver starts it, on the plan they see.
 */
class TripKeeper(private val store: SnapshotStore, private val points: SavedRoutePoints) {
    /** The planned route is a live trip's (kept, resumed or restored): its saved points are never deleted. */
    var tripRoute: Boolean = false
        private set

    private var keeping = false
    private var arrived = false

    fun snapshot(): TripSnapshot? = store.read()?.let(TripSnapshot::parse)

    /**
     * At start, before anything else touches the route. Performs everything but the card. A kept trip whose Organic
     * Maps points are gone comes back from the snapshot ([rebuild], in planning): the snapshot is the source of truth.
     * Points to another destination are left as they are, unlike in [resume]: nothing was announced to the driver, and
     * they are what was being planned last (the kept trip ends once that other route is built, [routeBuilt]). Points to
     * the same destination through other stops are not the kept trip: the snapshot wins.
     */
    fun startup(
        nowMs: Long,
        navigationRunning: Boolean,
        here: Pair<Double, Double>?,
        rebuild: (TripSnapshot) -> Unit = {},
    ): StartupAction {
        val action = ResumeStartup.decide(snapshot(), points.hasSaved(), nowMs, navigationRunning, here)
        when (action) {
            StartupAction.Nothing -> Unit

            StartupAction.ShowRunning -> Unit

            is StartupAction.RestorePlanning -> {
                val kept = action.kept
                val route = if (points.hasSaved()) points.restore() else null
                if (kept?.isLostIn(route) == true) rebuild(kept)
                // Loading consumed the file: written again at once, so a second death finds it.
                points.saveNow()
                // The restored route is protected through its rebuild, a bare planning as much as a kept trip.
                tripRoute = true
                kept?.let { store.write(it.copy(lastActivityMs = nowMs).toJson()) }
            }

            is StartupAction.Offer -> Unit

            is StartupAction.Forget -> end()
        }
        return action
    }

    private fun TripSnapshot.isLostIn(route: RestoredRoute?): Boolean =
        route == null || (!supersededBy(route.finish.first, route.finish.second) && !holds(route))

    /**
     * « Reprendre »: the route comes back from Organic Maps' points, or from the snapshot when they are gone
     * ([rebuild]), could not be loaded or are not this very trip's ([holds]); the points
     * are written again and the snapshot stays (never deleted by a resume).
     */
    fun resume(s: TripSnapshot, nowMs: Long, rebuild: (TripSnapshot) -> Unit): TripSnapshot {
        val route = if (points.hasSaved()) points.restore() else null
        if (route == null || !s.holds(route)) rebuild(s)
        points.saveNow()
        tripRoute = true
        val id = s.tripId ?: TripIds.idFor(null, 0.0, 0.0, nowMs)
        val kept = s.copy(lastActivityMs = nowMs, tripId = id, guiding = false)
        store.write(kept.toJson())
        return kept
    }

    /** « Start a new trip » on the card, a cancelled planning, a forgotten trip. */
    fun end() {
        tripRoute = false
        keeping = false
        points.delete()
        store.clear()
    }

    /**
     * The driver closed the planning (Organic Maps deleted its points): a kept, resumed or restored trip ends there.
     * Only the trip whose route this process shows ([tripRoute]): a plan screen restored by Android after a process
     * death and dropped before anything is planned (MwmActivity.onResumeFragments) is not the driver closing the
     * trip (campaign 5, N1: relaunched from the recent apps, that cleanup erased the snapshot, the trip came back as
     * a bare planning, and the next death during its rebuild lost it). True when a trip ended.
     *
     * [keep]: its route was never found and the driver was told that the trip is saved. It is offered at the next
     * start, on the card, where it can be given up: a kept route too, which would else come back by itself every time.
     */
    fun planningClosed(keep: Boolean = false): Boolean {
        if (!tripRoute) return false
        tripRoute = false
        val last = if (keep) snapshot() else null
        if (last == null) {
            store.clear()
            return true
        }
        if (last.status == TripSnapshot.Status.CANCELLED) {
            store.write(last.copy(status = TripSnapshot.Status.DRIVING, guiding = false).toJson())
        }
        return false
    }

    /** « Stop and keep the route », still guiding: the points as they are now ([stops]), kept through the rebuild. */
    fun keepRoute(stops: List<SavedStop>) {
        points.saveNow()
        snapshot()?.let { store.write(it.copy(stops = stops).toJson()) }
        tripRoute = true
        keeping = true
    }

    /**
     * The activity saves its state (Home, another app in front). While a live trip's route is rebuilt in planning,
     * its points as they are now are written, whatever the build state (Organic Maps would delete them): a death at
     * any moment of the rebuild finds them, and never an older route of that planning.
     */
    fun saveOnPause(state: RouteState) {
        if (KeptRoute.keepSavedPoints(tripRoute, state.navigating, state.planning, state.built)) {
            points.saveNow()
        } else {
            points.saveAsOrganicMaps()
        }
    }

    /**
     * A route was built. In planning its points are written at once (a death before the next pause keeps it); a route
     * to another destination ends the previous trip; one to the same destination is the trip as it is now: its
     * [stops] and its [pick] are written too, so that points and trip agree at the next start.
     */
    fun routeBuilt(state: RouteState, finish: Pair<Double, Double>?, stops: List<SavedStop>, pick: RoutePick? = null) {
        if (!state.planning || state.navigating) return
        points.saveNow()
        val f = finish ?: return
        val last = snapshot() ?: return
        if (last.supersededBy(f.first, f.second)) {
            tripRoute = false
            store.clear()
        } else if (last.status != TripSnapshot.Status.FINISHED) {
            val route = pick ?: last.routePick
            store.write(last.copy(stops = stops, guiding = false, routePick = route).toJson())
        }
    }

    /** The guidance starts: the trip keeps its id when it is the same journey. Returns what was saved. */
    fun guidanceStarted(fresh: TripSnapshot, nowMs: Long): TripSnapshot {
        tripRoute = false
        keeping = false
        arrived = false
        return record(fresh, nowMs)
    }

    /** Any save of the trip as it is now (periodic, or after a change): its id and status flags are kept. */
    fun record(fresh: TripSnapshot, nowMs: Long): TripSnapshot {
        val previous = snapshot()
        val id = TripIds.idFor(previous, fresh.destination.lat, fresh.destination.lon, nowMs)
        // Saved while the route is being built: still on the kind of route it was on.
        val route = fresh.routePick ?: previous?.takeIf { it.tripId == id }?.routePick
        val s = fresh.copy(tripId = id, routePick = route)
        store.write(s.toJson())
        return s
    }

    /** Called just before the guidance ends on arrival. */
    fun arrivedNow() {
        arrived = true
    }

    /**
     * The guidance stopped. A plain stop ends the trip (Organic Maps deleted its points too); a pause, a charge of
     * this trip or a kept route stay, never guided again by themselves.
     */
    fun guidanceStopped(session: OpenSession?, nearCharger: Boolean, arrivedByDistance: Boolean, nowMs: Long) {
        val last = snapshot() ?: return
        val status = GuidanceEnd.status(
            kept = keeping,
            chargingThisTrip = ChargeSessions.belongsTo(session, last),
            arrived = arrived || arrivedByDistance,
            nearCharger = nearCharger,
        )
        val kept = keeping
        keeping = false
        arrived = false
        if (status == TripSnapshot.Status.CANCELLED && !kept) {
            store.clear()
            return
        }
        val charging = status == TripSnapshot.Status.CHARGING
        store.write(last.copy(status = status, charging = charging, lastActivityMs = nowMs, guiding = false).toJson())
    }

    /** The id a charging session started now belongs to: the live trip's, null outside a trip. */
    fun liveTripId(): String? = snapshot()?.takeIf {
        it.status == TripSnapshot.Status.DRIVING || it.status == TripSnapshot.Status.CHARGING
    }?.tripId

    /** A charging session started or ended: only this trip's sessions change it. */
    fun charging(started: Boolean, session: OpenSession, nowMs: Long) {
        val last = snapshot() ?: return
        if (last.status == TripSnapshot.Status.FINISHED || last.status == TripSnapshot.Status.CANCELLED) return
        if (!ChargeSessions.belongsTo(session, last.copy(charging = !started || last.charging))) return
        val status = if (started) TripSnapshot.Status.CHARGING else TripSnapshot.Status.DRIVING
        store.write(last.copy(status = status, charging = started, lastActivityMs = nowMs, guiding = false).toJson())
    }
}

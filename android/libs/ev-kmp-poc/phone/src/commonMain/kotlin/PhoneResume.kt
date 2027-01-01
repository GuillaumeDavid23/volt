package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.trip.ChargeSessions
import fr.hexoria.volt.ev.trip.OpenSession
import fr.hexoria.volt.ev.trip.RestoredRoute
import fr.hexoria.volt.ev.trip.ResumeCard
import fr.hexoria.volt.ev.trip.ResumeLevel
import fr.hexoria.volt.ev.trip.ResumeLevelHold
import fr.hexoria.volt.ev.trip.ResumeOrigin
import fr.hexoria.volt.ev.trip.ResumePlan
import fr.hexoria.volt.ev.trip.ResumePolicy
import fr.hexoria.volt.ev.trip.RouteState
import fr.hexoria.volt.ev.trip.SavedRoutePoints
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.SnapshotStore
import fr.hexoria.volt.ev.trip.StartupAction
import fr.hexoria.volt.ev.trip.TripKeeper
import fr.hexoria.volt.ev.trip.TripSnapshot
import fr.hexoria.volt.ev.trip.supersededBy
import java.io.File
import kotlin.math.roundToInt

/** What the resume of a trip asks of the app: the route points the map keeps on disk, and the position. */
interface PhoneTripMap {
    fun hasSavedRoute(): Boolean

    fun saveRoute()

    /** Puts the saved points back and asks for their route. The file is consumed. False when nothing came back. */
    fun loadRoute(): Boolean

    fun deleteSavedRoute()

    /** Asks for a car route from [from], the position of the car or its last known place, through [stops] in order. */
    fun plan(from: PhoneTripPlace, isPosition: Boolean, stops: List<PhoneTripPlace>, finish: PhoneTripPlace)

    /** Asks for the same route from the position of the car. */
    fun startFromHere()

    /** Null as long as the map has no position: it refuses to build a route from it. */
    fun position(): PhoneFix?

    fun isStartPosition(): Boolean

    fun isBuilding(): Boolean
}

class PhoneTripPlace(val latitude: Double, val longitude: Double, val title: String)

/** « Trajet interrompu »: what the driver reads before taking it up again. */
class PhoneResumeCard internal constructor(card: ResumeCard) {
    val destination: String? = card.destination
    val remainingKm: Double? = card.remainingKm
    val remainingS: Long? = card.remainingS
    val charges: Int = card.chargesLeft

    /** Only when the preparation will use it without asking. */
    val batteryPercent: Int? = card.battery?.percent
    val isEstimated: Boolean = card.battery?.estimated == true
    val interruptedAtMs: Long = card.interruptedAtMs ?: 0

    /** The charge still open when the trip was interrupted: when it started, 0 without one, and its target. */
    val chargeStartedAtMs: Long = card.charge?.startedAtMs ?: 0
    val chargeTargetPercent: Int = card.charge?.targetPercent ?: 0
}

/**
 * The trip kept while the app is closed, killed or the phone restarted: VoltTripResume of Android over the same
 * [TripKeeper]. « Reprendre » only brings the route back in planning: the driver starts the guidance.
 */
class PhoneResume internal constructor(
    private val phone: VoltPhone,
    private val map: PhoneMap,
    private val charging: PhoneCharging,
    private val trips: PhoneTripMap,
    folder: String,
    private val clock: () -> Long,
) {
    private val file = File(folder, FILE_NAME)
    private val store = object : SnapshotStore {
        override fun read(): String? = file.takeIf { it.isFile }?.readText()

        override fun write(json: String) = file.writeText(json)

        override fun clear() {
            file.delete()
        }
    }
    private val keeper = TripKeeper(
        store,
        object : SavedRoutePoints {
            override fun hasSaved() = trips.hasSavedRoute()

            override fun saveNow() = trips.saveRoute()

            override fun saveAsOrganicMaps() = trips.saveRoute()

            override fun restore(): RestoredRoute? {
                val finish = if (trips.loadRoute()) finish() else null
                return finish?.let { end -> RestoredRoute(end, stops().map { it.lat to it.lon }) }
            }

            override fun delete() = trips.deleteSavedRoute()
        },
    )
    private var offered: TripSnapshot? = null
    private var hold: ResumeLevelHold? = null
    private var savedAtMs = 0L
    internal var remainingKm: Double? = null
        private set
    private var remainingS: Double? = null

    /** The planned route does not start from the car yet. */
    private var waitsForPosition = false

    /** The trip to plan at the first position: nothing tells where it starts. */
    private var unplanned: TripSnapshot? = null
    private var toldSaved = false

    /** The trip to offer, read again each time: a level may arrive while the driver looks at it. */
    val card: PhoneResumeCard?
        get() = offered?.let { trip ->
            // The level shown last is the one the preparation gets.
            PhoneResumeCard(ResumeCard.of(trip, levelOf(trip).also { hold = it }.level, phone.chargeOf(trip)))
        }

    /** Whether the route being planned is the one of a trip taken up again. */
    val isResumed: Boolean get() = keeper.tripRoute

    /** At the start of the app, once its map is there: the kept trip becomes [card]. */
    fun startup() {
        // An old or vague position never decides that the trip is over: it would be erased.
        val here = trips.position()?.takeIf { fix(it).isFresh && it.accuracyM in 0.0..ResumeOrigin.PRECISE_M.toDouble() }
        val at = here?.let { it.latitude to it.longitude }
        val action = keeper.startup(clock(), phone.isNavigating, at, ::rebuild)
        when (action) {
            is StartupAction.Offer -> offered = action.snapshot

            is StartupAction.RestorePlanning -> action.kept?.let { charging.keepChoices(it) }

            else -> Unit
        }
        waitsForPosition = keeper.tripRoute
    }

    /** « Reprendre ». False when the car of the trip has left the garage: planned with the active one, which is said. */
    fun resume(): Boolean {
        val trip = offered ?: return true
        offered = null
        val plan = ResumePlan.of(trip, phone.vehicles.map { it.id }, phone.selected?.id)
        plan.selectVehicleId?.let(phone::select)
        charging.resumeFrom(trip, hold ?: levelOf(trip))
        keeper.resume(trip, clock(), ::rebuild)
        waitsForPosition = true
        return !plan.vehicleGone
    }

    /** « Abandonner ce trajet ». */
    fun abandon() {
        offered = null
        hold = null
        keeper.end()
        charging.forgetChoices()
    }

    /** Points of the map gone or of another trip: the route comes back from the trip itself. */
    private fun rebuild(trip: TripSnapshot) {
        val here = trips.position()
        val lat = here?.latitude ?: trip.lastLat
        val lon = here?.longitude ?: trip.lastLon
        if (lat == null || lon == null) {
            unplanned = trip
            return
        }
        trips.plan(PhoneTripPlace(lat, lon, ""), here != null, trip.stopsLeft.map(::place), place(trip.destination))
    }

    private fun place(stop: SavedStop) = PhoneTripPlace(stop.lat, stop.lon, stop.title)

    /** The first position may come late, or be an old one: the resumed route starts from the car once it is known. */
    fun moved() {
        if (!waitsForPosition) return
        if (!keeper.tripRoute || phone.isNavigating) {
            waitsForPosition = false
            unplanned = null
            return
        }
        val here = trips.position() ?: return
        unplanned?.let {
            if (!fix(here).isFresh) return
            unplanned = null
            return rebuild(it)
        }
        val start = map.points().firstOrNull()?.takeIf { it.kind == PhonePointKind.START }
            ?.let { ResumeOrigin.Start(it.latitude, it.longitude, trips.isStartPosition()) }
        when (ResumeOrigin.step(fix(here), start, mapHasFix = true, trips.isBuilding())) {
            ResumeOrigin.Step.WAIT -> Unit
            ResumeOrigin.Step.REBUILD -> trips.startFromHere()
            // Without a route yet, the wait goes on: it may still fail.
            ResumeOrigin.Step.READY -> waitsForPosition = phone.route == null
        }
    }

    private fun fix(at: PhoneFix) = ResumeOrigin.Fix(at.latitude, at.longitude, at.ageMs)

    /** The router answered. A route planned to another destination ends the kept trip. */
    fun routeBuilt() {
        toldSaved = false
        keeper.routeBuilt(RouteState(phone.isNavigating, planning = true, built = true), finish(), stops())
        val trip = offered ?: return
        if (keeper.snapshot() == null || finish()?.let { trip.supersededBy(it.first, it.second) } == true) offered = null
    }

    /** No route for the trip taken up again: true when the driver is to be told that it is kept. */
    fun routeFailed(): Boolean {
        toldSaved = keeper.tripRoute
        return toldSaved
    }

    /** The driver closed the planning: the trip taken up ends there, unless its route was never found. */
    fun planningClosed() {
        if (!keeper.tripRoute) return
        val ended = keeper.planningClosed(keep = toldSaved)
        toldSaved = false
        waitsForPosition = false
        unplanned = null
        if (ended) charging.forgetChoices()
    }

    // The guidance

    /** What is left as the router displays it, without the charges. Kept once a minute. */
    fun follow(remainingKm: Double, remainingS: Double) {
        this.remainingKm = remainingKm
        this.remainingS = remainingS + charging.chargeAheadS()
        if (phone.isNavigating && clock() - savedAtMs >= SAVE_EVERY_MS) save()
    }

    /** Returns the trip that starts. [session] is the charge still open. */
    internal fun guidance(active: Boolean, session: OpenSession?): String? {
        if (active) {
            offered = null
            hold = null
            save(started = true)
        } else {
            val last = keeper.snapshot()
            val left = last?.remainingKm
            keeper.guidanceStopped(
                session,
                nearCharger = last != null && ResumePolicy.stoppedAtCharger(last, PAUSE_NEAR_CHARGER_KM),
                arrivedByDistance = left != null && left <= ResumePolicy.ARRIVED_KM,
                clock(),
            )
        }
        remainingKm = null
        remainingS = null
        return if (active) keeper.snapshot()?.tripId else null
    }

    /** A charge of the trip still open: it never starts again by itself. */
    internal fun settled(session: OpenSession?) {
        if (session != null && ChargeSessions.belongsTo(session, keeper.snapshot())) charging(true, session)
    }

    internal fun liveTripId(): String? = keeper.liveTripId()

    internal fun charging(started: Boolean, session: OpenSession) = keeper.charging(started, session, clock())

    /** Just before the guidance ends for its route to be prepared again: the trip goes on. */
    fun keepRoute() = keeper.keepRoute(stops())

    /** Just before the guidance ends on arrival: the trip is over, never offered again. */
    fun arrived() {
        keeper.arrivedNow()
        charging.forgetChoices()
    }

    /** The stops, the car or the level changed: a death right after keeps it. */
    internal fun changed() {
        val last = keeper.snapshot() ?: return
        val finish = finish() ?: return
        val isKept = phone.isNavigating || keeper.tripRoute
        if (isKept && offered == null && !last.supersededBy(finish.first, finish.second)) save()
    }

    private fun save(started: Boolean = false) {
        val finish = map.points().lastOrNull { it.kind == PhonePointKind.FINISH } ?: return
        savedAtMs = clock()
        if (phone.isNavigating) trips.saveRoute()
        val last = keeper.snapshot().takeUnless { started }
        val position = trips.position()
        val battery = VoltVehicle.snapshot(nowMs = savedAtMs).battery
        val (pinned, excluded) = charging.choicesFor(finish.latitude, finish.longitude)
        val trip = TripSnapshot(
            status = last?.status ?: TripSnapshot.Status.DRIVING,
            destination = SavedStop(finish.latitude, finish.longitude, finish.title),
            stops = stops(all = true),
            vehicleId = phone.selected?.id,
            routing = "car",
            lastLat = position?.latitude ?: last?.lastLat,
            lastLon = position?.longitude ?: last?.lastLon,
            socPercent = battery?.socPercent,
            socOrigin = battery?.origin,
            socTimeMs = battery?.timestampMs,
            remainingKm = remainingKm ?: last?.remainingKm,
            remainingS = remainingS ?: last?.remainingS,
            lastActivityMs = savedAtMs,
            charging = last?.charging == true,
            pinnedIds = pinned,
            excludedIds = excluded,
            guiding = phone.isNavigating && last?.status != TripSnapshot.Status.CHARGING,
        )
        if (started) keeper.guidanceStarted(trip, savedAtMs) else keeper.record(trip, savedAtMs)
    }

    private fun finish(): Pair<Double, Double>? =
        map.points().lastOrNull { it.kind == PhonePointKind.FINISH }?.let { it.latitude to it.longitude }

    private fun stops(all: Boolean = false): List<SavedStop> =
        map.points().filter { it.kind == PhonePointKind.STOP && (all || !it.passed) }
            .map { SavedStop(it.latitude, it.longitude, it.title, charging.stationAt(it), it.passed) }

    /** Another car's level is checked by the preparation, and the card says nothing of it. */
    private fun levelOf(trip: TripSnapshot): ResumeLevelHold {
        val now = clock()
        val vehicle = VoltVehicle.snapshot(nowMs = now)
        val isSameCar = trip.vehicleId == null || trip.vehicleId == phone.selected?.id
        return if (isSameCar) {
            // A level that would leave the guidance soon after is asked again instead of announced.
            val lasts = vehicle.battery?.let(phone::carriesOn) ?: false
            ResumeLevelHold.decide(vehicle.battery, vehicle.usable && lasts, now)
        } else {
            ResumeLevelHold(ResumeLevel.Asked(null, null), now)
        }
    }

    private companion object {
        const val FILE_NAME = "volt_trip_snapshot.json"
        const val SAVE_EVERY_MS = 60_000L

        /** Stopping this close to one of VoltNav's chargers is a pause, not a cancelled trip. */
        const val PAUSE_NEAR_CHARGER_KM = 1.0
    }
}

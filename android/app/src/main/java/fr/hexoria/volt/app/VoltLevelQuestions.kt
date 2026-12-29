package fr.hexoria.volt.app

import android.content.Context
import android.location.Location
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.notification.VoltChargeNotification
import fr.hexoria.volt.app.ui.home.VoltPlaceStore
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DrivingDetector
import fr.hexoria.volt.ev.SocEstimator
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.places.ShortcutKind
import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.ChargeDeparture
import fr.hexoria.volt.ev.trip.LevelWatch
import fr.hexoria.volt.ev.trip.MissingSpeed
import fr.hexoria.volt.ev.trip.ParkedCar
import kotlin.math.roundToInt

/**
 * Alpha 6, section 8: without OBD2, asks for the battery level when the driver is back after a real stop
 * ([LevelWatch]), through [DriverQuestions] (phone and car). With OBD2 reading the car, nothing is ever asked, and a
 * reading arriving meanwhile takes the question away. Main thread only.
 */
object VoltLevelQuestions {
    private const val KEY = "volt_level_stop"
    private const val KEY_LEFT = "volt_charge_left"
    private const val CONFIRM = "confirm-level"
    private const val AFTER_CHARGE = "level-after-charge"

    private var watch: LevelWatch? = null
    private var savedStop: Long? = null
    private var asked: LevelWatch.Ask? = null
    private var askedAtMs = 0L
    private var departure: ChargeDeparture? = null
    private var doubted = false
    private val missingSpeed = MissingSpeed()
    private var motion = DrivingDetector()

    /** The driver was asked for the level after a probable charge, not long ago, and has not answered yet. */
    internal val awaitingCharge: Boolean get() = asked is LevelWatch.Ask.AfterCharge && !doubted

    /** The same, however long ago it was asked: the level the driver gives now may be the one of a charge. */
    internal val chargeInDoubt: Boolean get() = asked is LevelWatch.Ask.AfterCharge

    /** Where the car stood last, before the position that comes now. */
    internal fun stood(context: Context): SocEstimator.Stood? = watch(context).stood

    private fun watch(context: Context): LevelWatch =
        watch ?: LevelWatch.decode(prefs(context).getString(KEY, null)).also { watch = it }

    internal fun onFix(context: Context, location: Location, now: Long = System.currentTimeMillis()) {
        val vehicle = VoltGarage.selected(context)
        if (vehicle?.toEnergyProfile() == null) return
        val level = VoltVehicle.provider?.lastBattery
        val measured = level?.origin == DataOrigin.MEASURED && level.usableAt(now)
        followAsked(context, measured, level, now)
        val speed = speedOf(location) ?: return onUnclear(context, location, now)
        motion.onFix(speed, now)
        // Before anything is asked: a level is typed at a real stop, never on the move nor at a red light.
        DriverQuestions.board.standing = !motion.driving && speed < CREEPING_MPS
        val watch = watch(context)
        val fix = LevelWatch.Fix(now, location.latitude, location.longitude, speed)
        val ask = watch.onFix(fix, level) { place(context, location) }
        if (ask == null) askAgain(context, level, now)
        // Written when a stop begins or ends, not at every fix.
        if (watch.stoppedSinceMs != savedStop || ask != null) {
            savedStop = watch.stoppedSinceMs
            prefs(context).edit { putString(KEY, watch.encode()) }
        }
        val session = VoltChargeStore.active(context)
        passStop(location, session != null, watch.stoppedSinceMs?.let { now - it })
        if (session == null) {
            if (ask != null && !measured) ask(context, ask, now)
            return
        }
        VoltChargeStore.sync(context, now)
        follow(context, session) { it.onFix(fix, VoltSetup.estimate.lastBattery?.socPercent) }
        if (RoutingController.get().isNavigating) closeIfLeft(context, now)
    }

    private fun passStop(location: Location, charging: Boolean, standingMs: Long?) {
        if (RoutingController.get().isNavigating) {
            VoltChargeOffer.passStopWhereParked(location, charging, standingMs ?: 0L)
        }
    }

    /** Neither a speed nor an accuracy to make one from: it may only raise a doubt ([mayHaveLeft]). */
    private fun onUnclear(context: Context, location: Location, now: Long) {
        if (location.hasAccuracy()) return
        val session = VoltChargeStore.active(context) ?: return
        follow(context, session) { it.onUnclear(now, location.latitude, location.longitude) }
    }

    private fun follow(context: Context, session: ChargeSession, step: (ChargeDeparture) -> Unit) {
        val departure = departure(context, session)
        val saved = departure.encode()
        step(departure)
        val now = departure.encode()
        if (now == saved) return
        VoltSavedState.put(context, KEY_LEFT to now)
        VoltChargeNotification.refresh(context) // the car drove off: nothing charges any more
    }

    /** Its own speed, else the one from the distance driven; null while it is not clear. */
    private fun speedOf(location: Location): Double? {
        if (location.hasSpeed()) {
            missingSpeed.reset()
            return location.speed.toDouble()
        }
        if (!location.hasAccuracy()) return null
        val atMs = location.elapsedRealtimeNanos / NANOS_PER_MS
        return missingSpeed.onFix(atMs, location.latitude, location.longitude, location.accuracy.toDouble())
    }

    /**
     * The guidance runs with a charge still open: the car may have left the charger before it started, while the route
     * was being prepared. True when the session was closed for that. Not [sameTrip]: its cost is another trip's.
     */
    internal fun closeIfLeft(
        context: Context,
        now: Long = System.currentTimeMillis(),
        sameTrip: Boolean = true,
    ): Boolean {
        val session = VoltChargeStore.active(context) ?: return false
        if (departure(context, session).leftAtMs == null) return false
        leaveCharger(context, session, now, sameTrip)
        return true
    }

    /** The car of the open session was seen at the charger in the last minutes. */
    internal fun stillAtCharger(context: Context, now: Long = System.currentTimeMillis()): Boolean =
        VoltChargeStore.active(context)?.let { departure(context, it).stillThere(now) } ?: false

    /**
     * The level the car leaves the charger with, as the driver set it: a trip prepared during the charge starts from
     * it, never from the level before plugging in, which would plan this same charge again. Null without a charge
     * open, or when the car is not at the charger any more, nor the phone within a walk of it.
     */
    internal fun levelLeavingWith(context: Context, now: Long = System.currentTimeMillis()): BatteryInput.Use? {
        val session = VoltChargeStore.active(context) ?: return null
        val departure = departure(context, session)
        if (departure.leftAtMs != null || departure.awaySinceMs != null) return null
        val here = MwmApplication.from(context).locationHelper.savedLocation
        val spot = departure.spot()
        if (here != null && spot != null) {
            val meters = FloatArray(1)
            Location.distanceBetween(here.latitude, here.longitude, spot.first, spot.second, meters)
            if (meters[0] > ParkedCar.WALK_KM * M_PER_KM) return null
        }
        return BatteryInput.Use(maxOf(session.targetSoc, session.progressAt(now).socPercent), DataOrigin.ESTIMATED)
    }

    /** The last positions are far from the charger, but too poor to tell that the car drove there. */
    internal fun mayHaveLeft(context: Context, session: ChargeSession): Boolean =
        departure(context, session).awaySinceMs != null

    /** When the car left the charger of the open [session], null while it charges. */
    internal fun leftAtMs(context: Context, session: ChargeSession): Long? = departure(context, session).leftAtMs

    private var parked: Pair<Long, ParkedCar>? = null

    /**
     * Where the car charges while the phone, at [location], is carried away on foot; null when the phone's position is
     * the car's: no charge open, the car left, or nothing sure ([ParkedCar]).
     */
    internal fun parkedAt(context: Context, location: Location): Pair<Double, Double>? {
        val session = VoltChargeStore.active(context) ?: return null
        val spot = departure(context, session).spot() ?: return null
        if (!location.hasSpeed()) return null
        val car = parked?.takeIf { it.first == session.startMs }?.second
            ?: ParkedCar().also { parked = session.startMs to it }
        // The fix's own time: read again, a position counts once.
        val atMs = location.elapsedRealtimeNanos / NANOS_PER_MS
        val fix = LevelWatch.Fix(atMs, location.latitude, location.longitude, location.speed.toDouble())
        return spot.takeIf { car.staysAt(it, fix) }
    }

    private fun departure(context: Context, session: ChargeSession): ChargeDeparture =
        departure?.takeIf { it.startMs == session.startMs }
            ?: ChargeDeparture.decode(VoltSavedState.string(context, KEY_LEFT), session.startMs).also { departure = it }

    /**
     * The car drives on with the charge still open: nobody pressed « Repartir ». The trip goes on with the session's
     * estimate, said to be one, instead of the level before the charge, and the driver is asked to confirm it.
     */
    internal fun leaveCharger(context: Context, session: ChargeSession, now: Long, record: Boolean = true) {
        val level = VoltSavedState.together(context) { close(context, session, now, record) } ?: return
        ask(context, LevelWatch.Ask.Confirm(level.socPercent), now)
    }

    /**
     * Another vehicle is about to be selected: the charge of this one ends here, with its estimate kept as its level.
     * Nothing is asked, the dashboard is not in front of the driver any more.
     */
    internal fun closeForAnotherVehicle(context: Context) {
        val session = VoltChargeStore.active(context) ?: return
        VoltSavedState.together(context) { close(context, session, System.currentTimeMillis(), record = true) }
    }

    /** Closes [session] and moves the level on. Returns the level to confirm, null when it is known. */
    private fun close(context: Context, session: ChargeSession, now: Long, record: Boolean): BatteryState? {
        // VoltNav closed during the charge: it may have stopped since, so only the part VoltNav saw is counted.
        val reading = VoltVehicle.freshBattery(now)
        val typedMs = reading?.takeIf { it.origin == DataOrigin.MANUAL }?.timestampMs ?: 0L
        val departure = departure(context, session)
        val leftMs = departure.leftAtMs
        val closedMs = VoltTripResume.closedSince(CLOSED_GAP_MS)?.takeIf { it > session.startMs }
        val seen = listOfNotNull(leftMs, closedMs).minOrNull()?.coerceAtLeast(typedMs) ?: now
        val result = session.left(seen, reading)
        VoltChargeStore.end(context, result.stop.takeIf { record })
        // The car (or its simulator) tells the level itself, or the driver gave it since the car left.
        val known = reading?.origin == DataOrigin.MEASURED || reading?.origin == DataOrigin.SIMULATED
        if (known || (leftMs != null && typedMs >= leftMs)) {
            VoltTripResume.onTripChanged()
            return null
        }
        val used = departure.usedSince(VoltSetup.estimate.lastBattery?.socPercent)
        val level = result.level.run {
            copy(
                socPercent = (socPercent - used).coerceAtLeast(0.0),
                uncertaintyPoints = uncertaintyPoints?.plus(used * SocEstimator.MODEL_ERROR),
                unseenPoints = uncertaintyPoints,
            )
        }
        VoltSetup.resumeEstimate(context, level)
        return level
    }

    /** Another vehicle is active: its own stop starts now. */
    internal fun reset(context: Context) {
        watch = LevelWatch()
        savedStop = null
        departure = null
        parked = null
        motion = DrivingDetector()
        DriverQuestions.board.standing = true
        prefs(context).edit {
            remove(KEY)
            remove(KEY_LEFT)
        }
        withdraw()
    }

    /** As after an app restart. */
    internal fun forgetCacheForTests() {
        watch = null
        departure = null
        parked = null
    }

    private fun ask(context: Context, ask: LevelWatch.Ask, now: Long) {
        asked = ask
        askedAtMs = now
        doubted = false
        when (ask) {
            is LevelWatch.Ask.Confirm -> askConfirm(context, ask.percent.roundToInt())

            is LevelWatch.Ask.AfterCharge -> {
                val question = DriverQuestion.LevelAfterCharge(ask.beforePercent.roundToInt())
                DriverQuestions.board.ask(question) { answer ->
                    asked = null
                    if (answer == DriverAnswer.No) VoltSetup.estimate.notCharged()
                    VoltTripPrep.onInputsChanged()
                }
            }
        }
    }

    /** VoltNav was closed, or the vehicle changed, before the driver said whether it charged. */
    private fun askAgain(context: Context, level: BatteryState?, now: Long) {
        if (asked != null || level?.toConfirm != true || VoltSetup.estimate.awaitsWay) return
        ask(context, LevelWatch.Ask.AfterCharge(level.socPercent), now)
        doubted = true
    }

    private fun askConfirm(context: Context, percent: Int) =
        DriverQuestions.board.ask(DriverQuestion.ConfirmLevel(percent)) { answer ->
            asked = null
            if (answer == DriverAnswer.Yes) VoltSetup.confirmLevel(context, percent.toDouble())
            VoltTripPrep.onInputsChanged()
        }

    private fun followAsked(context: Context, measured: Boolean, level: BatteryState?, now: Long) {
        val ask = asked ?: return
        val given = VoltSetup.manual.lastBattery?.let { it.timestampMs > askedAtMs } == true
        // Asked again, then the route told the way driven with VoltNav closed: no doubt left.
        val settled = doubted && ask is LevelWatch.Ask.AfterCharge && level?.toConfirm == false
        if (measured || given || settled) return withdraw()
        // It waits for a stop while the battery goes down: a « yes » must be about the level of that moment.
        if (ask is LevelWatch.Ask.Confirm) level?.let { askConfirm(context, it.socPercent.roundToInt()) }
        if (doubted || now - askedAtMs < ANSWER_MS) return
        // Nobody said whether it charged: the level goes on as if it had not, to be confirmed.
        doubted = true
        if (ask is LevelWatch.Ask.AfterCharge) VoltSetup.estimate.doubt()
    }

    private fun withdraw() {
        asked = null
        DriverQuestions.board.withdraw(CONFIRM)
        DriverQuestions.board.withdraw(AFTER_CHARGE)
    }

    private fun place(context: Context, here: Location): LevelWatch.Place {
        fun near(lat: Double, lon: Double): Boolean {
            val meters = FloatArray(1)
            Location.distanceBetween(here.latitude, here.longitude, lat, lon, meters)
            return meters[0] <= AROUND_PLACE_M
        }
        val usual = ShortcutKind.entries.any { kind ->
            val place = VoltPlaceStore.get(context, kind)
            place != null && VoltUsualCharge.kw(context, kind) != null && near(place.lat, place.lon)
        }
        val said = usual || VoltDestinationCharge.saidToCharge(context, ::near)
        val planned = RoutingController.get().isNavigating && VoltTripResume.routePoints()
            .any { VoltAutoStops.isChargingStop(it) && near(it.mLat, it.mLon) }
        return when {
            planned -> LevelWatch.Place.PLANNED_CHARGE

            said -> LevelWatch.Place.USUAL_CHARGE

            VoltRouteCharging.stationsNear(here.latitude, here.longitude, AT_STATION_KM).isNotEmpty() ->
                LevelWatch.Place.NEAR_STATION

            else -> LevelWatch.Place.ORDINARY
        }
    }

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    private const val AROUND_PLACE_M = 200
    private const val M_PER_KM = 1000
    private const val NANOS_PER_MS = 1_000_000L

    /** VoltNav silent this long during a charge: it was closed, the charge may have stopped meanwhile. */
    internal const val CLOSED_GAP_MS = 5 * 60_000L

    /** Published positions are often those of the car park, tens of metres from the plug. */
    private const val AT_STATION_KM = 0.08

    /** The driver left without answering: the question waits for the next stop, the level is said to be to confirm. */
    private const val ANSWER_MS = 10 * 60_000L

    /** Below [DrivingDetector.MOVING_MPS] the car may still creep in a car park. */
    private const val CREEPING_MPS = 2.0
}

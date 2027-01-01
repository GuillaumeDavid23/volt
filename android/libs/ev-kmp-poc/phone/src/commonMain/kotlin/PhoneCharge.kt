package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ChargingCurve
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.SocEstimator
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestionBoard
import fr.hexoria.volt.ev.charge.ChargeEta
import fr.hexoria.volt.ev.charge.ChargeReading
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.charge.ChargingCar
import fr.hexoria.volt.ev.charge.Replan
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.trip.ChargeDeparture
import fr.hexoria.volt.ev.trip.ChargeScreen
import fr.hexoria.volt.ev.trip.ChargeSessions
import fr.hexoria.volt.ev.trip.LevelWatch
import fr.hexoria.volt.ev.trip.MissingSpeed
import fr.hexoria.volt.ev.trip.OpenSession
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The power of a charging point: fast ones give direct current. */
class PhoneChargePower(val isFast: Boolean, val kw: Double) {
    internal val kind get() = if (isFast) ChargerKind.DC else ChargerKind.AC

    internal companion object {
        /** Above it, a charging point gives direct current. */
        const val MAX_AC_KW = 22.0

        fun of(kw: Double) = PhoneChargePower(kw > MAX_AC_KW, kw)
    }
}

enum class PhoneLevelBasis { MEASURED, TYPED, ESTIMATED }

/** What the charging screen shows, before and during a charge. */
class PhoneChargeView internal constructor(
    val isRunning: Boolean,
    /** Null while the level is unknown: it is asked before anything else. */
    val percent: Int?,
    val basis: PhoneLevelBasis,
    /** The ± points of an estimate, 0 when it has none. */
    val points: Int,
    /** When the level was read or typed. */
    val levelAtMs: Long,
    val targetPercent: Int,
    /** Null once the target is reached, or without a level. */
    val minutesLeft: Int?,
    /** 0 without [minutesLeft]. */
    val departureMs: Long,
    /** The next target to propose once this one is reached, null when the battery is full. */
    val raiseTo: Int?,
    /** During a charge only. */
    val powerKw: Double,
    val deliveredKwh: Double,
    val elapsedMin: Int,
    /** When the car left with the charge still open, 0 while it is there. */
    val leftAtMs: Long,
    /** The position is too poor to tell whether the car is still at the charger. */
    val mayHaveLeft: Boolean,
) {
    val isReached: Boolean get() = percent != null && minutesLeft == null
}

/** The level proposed when the driver leaves. [highest] when the charge may have stopped while the app was closed. */
class PhoneLeaveLevel internal constructor(val percent: Int, val points: Int, val highest: Int?)

/** The charger where the car stands, on its route. The figures are the ones of the plan. */
class PhoneChargeOffer internal constructor(val name: String, val power: PhoneChargePower?, val targetPercent: Int?)

/** A question on the level after a stop, that waits for the car to stand still. */
class PhoneLevelQuestion internal constructor(internal val asked: DriverQuestion) {
    /** « Avez-vous rechargé ? »; else « toujours à 58 % ? ». */
    val isAfterCharge: Boolean = asked is DriverQuestion.LevelAfterCharge
    val percent: Int = when (asked) {
        is DriverQuestion.LevelAfterCharge -> asked.beforePercent
        is DriverQuestion.ConfirmLevel -> asked.percent
        else -> 0
    }
}

private const val ROUNDING_POINTS = 1.0

enum class PhoneReplanKind { DIRECT, NEXT, FEWER_STOPS, NEW_STOPS, INFEASIBLE }

/** What the rest of the guidance becomes with the level confirmed at the charger. */
class PhoneReplan internal constructor(val percent: Int, result: Replan, wayBackPercent: Double?) {
    val kind: PhoneReplanKind = when (result) {
        is Replan.OnTrack -> if (result.stops.isEmpty()) PhoneReplanKind.DIRECT else PhoneReplanKind.NEXT
        is Replan.FewerStops -> PhoneReplanKind.FEWER_STOPS
        is Replan.NewStops -> PhoneReplanKind.NEW_STOPS
        is Replan.Infeasible -> PhoneReplanKind.INFEASIBLE
    }

    /** The next charger, the ones no longer needed, or the ones proposed. */
    val stations: List<PhoneStation> = when (result) {
        is Replan.OnTrack -> result.stops.take(1).map { it.stationOnRoute }
        is Replan.FewerStops -> result.skipped
        is Replan.NewStops -> result.plan.stops.map { it.stationOnRoute }
        is Replan.Infeasible -> emptyList()
    }.map { PhoneStation(it.station) }
    val arrivalPercent: Int = result.arrivalSocPercent?.roundToInt() ?: 0

    /** The usual reserve when [arrivalPercent] is under it, else 0. */
    val underReservePercent: Int = result.underReservePercent?.roundToInt() ?: 0

    private val next = (result as? Replan.OnTrack)?.stops?.firstOrNull()
    val nextArrivalPercent: Int = next?.arrivalSocPercent?.roundToInt() ?: 0
    val nextDeparturePercent: Int = next?.departureSocPercent?.roundToInt() ?: 0

    /** A stop is kept for the way back. */
    val isForWayBack: Boolean =
        (result as? Replan.OnTrack)?.forWayBack == true || (result as? Replan.FewerStops)?.forWayBack == true

    /** The way back will need a charge. */
    val isShortForWayBack: Boolean = result !is Replan.Infeasible && wayBackPercent != null &&
        (result.arrivalSocPercent ?: 0.0) < wayBackPercent - ROUNDING_POINTS

    /** The route has to be prepared again to follow this. */
    val changesStops: Boolean get() = kind == PhoneReplanKind.FEWER_STOPS || kind == PhoneReplanKind.NEW_STOPS
}

/**
 * A charge followed from the plug to the departure, and the questions on the level after a stop: VoltChargeStore,
 * VoltChargeActivity, VoltChargeOffer and VoltLevelQuestions of Android, over the same classes. Nothing is read on the
 * car here: a level is typed or estimated, and always said to be so. Main thread only.
 */
class PhoneCharge internal constructor(
    private val phone: VoltPhone,
    private val map: PhoneMap,
    private val charging: PhoneCharging,
    folder: String,
    private val clock: () -> Long,
) {
    private class Open(
        val session: ChargeSession,
        var tripId: String?,
        val powers: MutableList<Pair<Long, Double>>,
        val departure: ChargeDeparture,
    )

    private val file = File(folder, "volt_charge.txt")
    private val aliveFile = File(folder, "volt_charge_alive.txt")
    private val stopFile = File(folder, "volt_level_stop.txt")
    private val board = DriverQuestionBoard()
    private var watch = LevelWatch.decode(stopFile.takeIf { it.isFile }?.readText())
    private var savedStop = watch.stoppedSinceMs
    private val missingSpeed = MissingSpeed()

    private var open: Open? = file.takeIf { it.isFile }?.readText()?.let { text -> runCatching { decode(text) }.getOrNull() }
    private var savedText: String? = null
    private var aliveAtMs = 0L

    /** When the app was last seen working during this charge, if it was closed since. */
    private val closedSinceMs: Long? = aliveFile.takeIf { it.isFile }?.readText()?.toLongOrNull()
        ?.takeIf { clock() - it > CLOSED_GAP_MS }

    private var asked: LevelWatch.Ask? = null
    private var askedAtMs = 0L
    private var doubted = false
    private var here: Pair<Double, Double>? = null

    /** A charge at the stop where the car stands is over: nothing more to offer there. */
    private var recorded = false

    /** Called when the charge or the question changed. */
    var onChange: (() -> Unit)? = null

    init {
        board.addListener { onChange?.invoke() }
    }

    val isRunning: Boolean get() = open != null

    internal val session: ChargeSession? get() = open?.session
    internal val openSession: OpenSession? get() = open?.let { OpenSession(it.tripId) }

    /** Whether the active vehicle has a battery to charge. */
    val canCharge: Boolean get() = phone.selected?.batteryProfile() != null

    // The screen

    /** The usual powers, with the one of the charge under way, or [stationKw] when it is above 0. */
    fun powers(stationKw: Double): List<PhoneChargePower> {
        val session = open?.session
        val own = session?.let { PhoneChargePower(it.kind == ChargerKind.DC, it.stationKw) }
            ?: stationKw.takeIf { it > 0 }?.let(PhoneChargePower::of)
        val usual = AC_KW.map { PhoneChargePower(false, it) } + DC_KW.map { PhoneChargePower(true, it) }
        val all = if (own == null || usual.any { it.same(own) }) usual else usual + own
        return all.sortedWith(compareBy({ it.isFast }, { it.kw }))
    }

    private fun PhoneChargePower.same(other: PhoneChargePower) = isFast == other.isFast && kw == other.kw

    /** The position of the power to show first in [powers]. */
    fun powerIndex(powers: List<PhoneChargePower>, stationKw: Double): Int {
        val session = open?.session
        val kw = session?.stationKw ?: stationKw.takeIf { it > 0 } ?: DEFAULT_KW
        return powers.indices.filter { session == null || powers[it].kind == session.kind }
            .minByOrNull { abs(powers[it].kw - kw) } ?: 0
    }

    /** The target to show first: never less than what the plan needs to go on. 0 when nothing is [planned]. */
    fun target(planned: Int): Int {
        val asked = open?.session?.targetSoc ?: planned.takeIf { it > 0 }?.toDouble() ?: DEFAULT_TARGET
        return (ceil(asked / TARGET_STEP - STEP_TOLERANCE) * TARGET_STEP).roundToInt().coerceIn(MIN_TARGET, FULL)
    }

    /** [power] and [target] are the ones chosen on the screen, for a charge not started yet. */
    fun view(power: PhoneChargePower, target: Int): PhoneChargeView = open?.let(::running) ?: idle(power, target)

    private fun idle(power: PhoneChargePower, target: Int): PhoneChargeView {
        val now = clock()
        val battery = VoltVehicle.freshBattery(now)
        val eta = battery?.let {
            val session = ChargeSession(car(), power.kind, power.kw, ChargeStart(it.socPercent, 0.0, 0L), target.toDouble())
            ChargeEta.of(it.socPercent, target.toDouble(), session.minutesBetween(it.socPercent, target.toDouble()))
        }
        val percent = battery?.socPercent?.roundToInt()
        val minutes = (eta as? ChargeEta.Minutes)?.minutes
        return PhoneChargeView(
            isRunning = false,
            percent = percent,
            basis = when (battery?.origin) {
                DataOrigin.MEASURED -> PhoneLevelBasis.MEASURED
                DataOrigin.MANUAL -> PhoneLevelBasis.TYPED
                else -> PhoneLevelBasis.ESTIMATED
            },
            points = battery?.uncertaintyPoints?.roundToInt()?.coerceAtLeast(1) ?: 0,
            levelAtMs = battery?.timestampMs ?: 0L,
            targetPercent = target,
            minutesLeft = minutes,
            departureMs = minutes?.let { now + it * MS_PER_MIN } ?: 0L,
            raiseTo = raise(percent, target).takeIf { eta == ChargeEta.Reached },
            powerKw = 0.0,
            deliveredKwh = 0.0,
            elapsedMin = 0,
            leftAtMs = 0L,
            mayHaveLeft = false,
        )
    }

    /** A level typed since the last call becomes the start of the estimate, and outlives its validity. */
    private fun sync(open: Open) {
        val now = clock()
        val level = VoltVehicle.freshBattery(now)?.takeIf { it.origin == DataOrigin.MANUAL && it.timestampMs <= now }
        if (level == null || open.departure.leftAtMs != null) return
        open.session.observe(ChargeReading(level.socPercent, level.timestampMs, measured = false)) ?: return
        save()
    }

    private fun running(open: Open): PhoneChargeView {
        sync(open)
        val session = open.session
        val left = open.departure.leftAtMs
        val until = left ?: clock()
        val shown = ChargeScreen.of(session, VoltVehicle.freshBattery(clock()), until)
        val progress = session.progressAt(until)
        val isReached = shown.eta == ChargeEta.Reached
        return PhoneChargeView(
            isRunning = true,
            percent = shown.socPercent,
            basis = PhoneLevelBasis.valueOf(shown.basis.name),
            points = shown.uncertaintyPoints ?: 0,
            levelAtMs = shown.levelAtMs,
            targetPercent = shown.targetPercent,
            minutesLeft = (shown.eta as? ChargeEta.Minutes)?.minutes,
            departureMs = shown.departureMs ?: 0L,
            raiseTo = raise(shown.socPercent, shown.targetPercent).takeIf { isReached },
            powerKw = progress.powerKw,
            deliveredKwh = progress.deliveredKwh,
            elapsedMin = progress.elapsedMin.roundToInt().coerceAtLeast(1),
            leftAtMs = left ?: 0L,
            mayHaveLeft = left == null && open.departure.awaySinceMs != null,
        )
    }

    /** The next ten above both. */
    private fun raise(percent: Int?, target: Int): Int? =
        ((maxOf(percent ?: 0, target) / RAISE_STEP + 1) * RAISE_STEP).takeIf { it <= FULL }

    private fun car(): ChargingCar = VoltVehicle.profile.let { ChargingCar(it.usableCapacityKwh, it.dcCurve, it.maxAcKw) }

    /** False when the level at the plug is not known: it is asked, then this is called again. */
    fun start(power: PhoneChargePower, target: Int): Boolean {
        // Never replaced without being closed.
        if (open != null) return true
        val now = clock()
        val battery = VoltVehicle.freshBattery(now) ?: return false
        val from = ChargeStart(battery.socPercent, battery.uncertaintyPoints ?: START_UNCERTAINTY, now)
        val session = ChargeSession(car(), power.kind, power.kw, from, target.toDouble())
        val tripId = phone.liveTripId()
        open = Open(session, tripId, mutableListOf(now to power.kw), ChargeDeparture(now))
        withdraw()
        save()
        alive()
        phone.chargeChanged(started = true, OpenSession(tripId))
        onChange?.invoke()
        return true
    }

    /** From now on: what was charged before stays. A point of the other current is another charge. */
    fun changePower(power: PhoneChargePower) {
        val open = open ?: return
        if (power.kind != open.session.kind || power.kw == open.session.stationKw) return
        val now = clock()
        open.session.changeStationPower(power.kw, now)
        open.powers += now to power.kw
        save()
        onChange?.invoke()
    }

    fun changeTarget(percent: Int) {
        val open = open ?: return
        open.session.changeTarget(percent.toDouble())
        save()
        onChange?.invoke()
    }

    /** What the driver has to confirm when leaving, null without a charge. */
    fun leaveLevel(): PhoneLeaveLevel? {
        val open = open ?: return null
        val session = open.session
        val progress = session.progressAt(open.departure.leftAtMs ?: clock())
        val percent = progress.socPercent.roundToInt()
        val low = closedDuring(session)?.let { session.progressAt(it).socPercent.roundToInt() }?.takeIf { it < percent }
        return PhoneLeaveLevel(low ?: percent, progress.uncertaintyPoints.roundToInt().coerceAtLeast(1), percent.takeIf { low != null })
    }

    private fun closedDuring(session: ChargeSession): Long? = closedSinceMs?.takeIf { it >= session.startMs }

    /**
     * The driver leaves with the level read on the dashboard. [done] is given what the rest of the guidance becomes,
     * null when there is nothing to say of it. False when the charge had been closed meanwhile, the car having left.
     */
    fun leave(percent: Int, done: (PhoneReplan?) -> Unit): Boolean {
        val left = open
        end()
        left?.let { phone.charged(it.session, it.tripId) }
        recorded = true
        phone.enterLevel(percent)
        charging.afterCharge(percent.toDouble(), phone.remainingKm()) { result, wayBack ->
            done(result?.let { PhoneReplan(percent, it, wayBack) })
        }
        onChange?.invoke()
        return left != null
    }

    /** « Arrêter sans enregistrer »: the level stays the one before the charge. */
    fun cancel() {
        end()
        onChange?.invoke()
    }

    private fun end() {
        val ended = open ?: return
        open = null
        savedText = null
        file.delete()
        aliveFile.delete()
        phone.chargeChanged(started = false, OpenSession(ended.tripId))
    }

    // At a stop of the route

    /** The level known is the one before a charge: under way, about to begin, or whose end was not told yet. */
    internal val isAtCharge: Boolean get() = isRunning || asked is LevelWatch.Ask.AfterCharge || reached() != null && !recorded

    /** The charger of the route the car has reached and not left yet, unless it has charged there. */
    val offer: PhoneChargeOffer?
        get() {
            val stop = reached() ?: return null
            if (recorded && open == null) return null
            val planned = charging.chargeAt(stop)
            val station = planned?.stationOnRoute?.station
            val useful = planned?.takeIf { it.departureSocPercent > it.arrivalSocPercent }
            return PhoneChargeOffer(
                stop.title.removePrefix(PhoneCharging.MARK),
                station?.maxPowerKw?.takeIf { it.isFinite() && it > 0 }?.let(PhoneChargePower::of),
                useful?.departureSocPercent?.roundToInt(),
            )
        }

    private fun reached(): PhonePoint? {
        val (lat, lon) = here?.takeIf { phone.isNavigating } ?: return null
        return map.points().lastOrNull {
            it.passed && charging.isCharge(it) && kmBetween(lat, lon, it.latitude, it.longitude) <= AT_CHARGER_KM
        }
    }

    // The positions

    /** [speedMps] is below 0 when the position has none, [accuracyM] when it tells nothing of itself. */
    internal fun moved(latitude: Double, longitude: Double, speedMps: Double, accuracyM: Double, timeMs: Long, driving: Boolean) {
        here = latitude to longitude
        val now = clock()
        if (open != null && now - aliveAtMs >= ALIVE_EVERY_MS) alive()
        if (phone.selected?.toEnergyProfile() == null) return
        val level = VoltVehicle.provider?.lastBattery
        followAsked(level, now)
        val speed = speed(latitude, longitude, speedMps, accuracyM, timeMs) ?: return unclear(latitude, longitude, accuracyM, now)
        // A level is typed at a real stop, never on the move nor at a red light.
        board.standing = !driving && speed < CREEPING_MPS
        val fix = LevelWatch.Fix(now, latitude, longitude, speed)
        val ask = watch.onFix(fix, level) { place(latitude, longitude) }
        if (ask == null) askAgain(level, now)
        // Written when a stop begins or ends, not at every position.
        if (watch.stoppedSinceMs != savedStop || ask != null) {
            savedStop = watch.stoppedSinceMs
            stopFile.writeText(watch.encode())
        }
        if (recorded && speed >= LevelWatch.MOVING_MPS && reached() == null) recorded = false
        val open = open
        if (open == null) {
            ask?.let { ask(it, now) }
            return
        }
        open.departure.onFix(fix, phone.estimated?.socPercent)
        save()
        if (phone.isNavigating) closeIfLeft()
    }

    private fun speed(latitude: Double, longitude: Double, speedMps: Double, accuracyM: Double, timeMs: Long): Double? {
        if (speedMps >= 0) {
            missingSpeed.reset()
            return speedMps
        }
        return if (accuracyM < 0) null else missingSpeed.onFix(timeMs, latitude, longitude, accuracyM)
    }

    /** It never says that the car has left, only that it may have. */
    private fun unclear(latitude: Double, longitude: Double, accuracyM: Double, now: Long) {
        val open = open?.takeIf { accuracyM < 0 } ?: return
        open.departure.onUnclear(now, latitude, longitude)
        save()
    }

    private fun place(latitude: Double, longitude: Double): LevelWatch.Place {
        fun near(p: PhonePoint) = kmBetween(latitude, longitude, p.latitude, p.longitude) <= AROUND_PLACE_KM
        val stations = charging.known?.index?.stationsNear(latitude, longitude, AT_STATION_KM).orEmpty()
        return when {
            phone.isNavigating && map.points().any { charging.isCharge(it) && near(it) } -> LevelWatch.Place.PLANNED_CHARGE
            charging.stay?.chargesAt(latitude, longitude, AROUND_PLACE_KM) == true -> LevelWatch.Place.USUAL_CHARGE
            stations.isNotEmpty() -> LevelWatch.Place.NEAR_STATION
            else -> LevelWatch.Place.ORDINARY
        }
    }

    // The end of a charge nobody closed

    /** True when the car had left the charger: the trip goes on with the estimate, to be confirmed. */
    private fun closeIfLeft(): Boolean {
        val open = open?.takeIf { it.departure.leftAtMs != null } ?: return false
        val now = clock()
        val level = close(open, now)
        if (level != null) ask(LevelWatch.Ask.Confirm(level.socPercent), now)
        onChange?.invoke()
        return true
    }

    /** Returns the level to confirm, null when the driver gave it since the car left. */
    private fun close(open: Open, now: Long): BatteryState? {
        val session = open.session
        val reading = VoltVehicle.freshBattery(now)
        val typedMs = reading?.takeIf { it.origin == DataOrigin.MANUAL }?.timestampMs ?: 0L
        val left = open.departure.leftAtMs
        // Only what the app saw of the charge is counted.
        val seen = listOfNotNull(left, closedDuring(session)).minOrNull()?.coerceAtLeast(typedMs) ?: now
        val result = session.left(seen, reading)
        end()
        phone.charged(session, open.tripId)
        if (left != null && typedMs >= left) return null
        val used = open.departure.usedSince(phone.estimated?.socPercent)
        val level = result.level.run {
            copy(
                socPercent = (socPercent - used).coerceAtLeast(0.0),
                uncertaintyPoints = uncertaintyPoints?.plus(used * SocEstimator.MODEL_ERROR),
            )
        }
        phone.resumeEstimate(level)
        return level
    }

    /** The guidance of [tripId] starts with a charge open. */
    internal fun settle(tripId: String) {
        val now = open ?: return
        when {
            closeIfLeft() || !ChargeSessions.closeAtGuidanceStart(OpenSession(now.tripId), tripId) -> Unit

            // Prepared while the car was plugged in: it charges for this trip.
            now.departure.stillThere(clock()) -> {
                now.tripId = tripId
                save()
            }

            // The car is driving, and nothing is known of its charge.
            else -> cancel()
        }
    }

    /** Its charge ends here, and its estimate stays its level. Nothing is asked: its dashboard is gone. */
    internal fun leavingVehicle() {
        open?.let { close(it, clock()) }
    }

    /** Its own stops start now. */
    internal fun vehicleChanged() {
        watch = LevelWatch()
        savedStop = null
        stopFile.delete()
        board.standing = true
        withdraw()
        onChange?.invoke()
    }

    // The questions

    /** Shown on the phone and in the car, and answered on either. */
    val question: PhoneLevelQuestion? get() = board.current?.let(::PhoneLevelQuestion)

    /** « Oui », the level is still that one. Answers of a question that is over do nothing. */
    fun yes(question: PhoneLevelQuestion) = answer(question, DriverAnswer.Yes)

    /** « Non », it was not charged. */
    fun no(question: PhoneLevelQuestion) = answer(question, DriverAnswer.No)

    /** The car is, or was just, plugged in: a level given now is the one of the charge. */
    internal val pluggedIn: Boolean get() = open != null || asked is LevelWatch.Ask.AfterCharge

    /** Where the car stood last, before the position that comes now. */
    internal val stood: SocEstimator.Stood? get() = watch.stood

    /** The driver gave the level, here or on another screen: nothing left to ask. */
    internal fun levelGiven() = withdraw()

    private fun answer(question: PhoneLevelQuestion, answer: DriverAnswer) {
        board.answer(question.asked.id, answer)
    }

    private fun ask(ask: LevelWatch.Ask, now: Long) {
        asked = ask
        askedAtMs = now
        doubted = false
        when (ask) {
            is LevelWatch.Ask.Confirm -> askConfirm(ask.percent.roundToInt())

            is LevelWatch.Ask.AfterCharge ->
                board.ask(DriverQuestion.LevelAfterCharge(ask.beforePercent.roundToInt())) { answer ->
                    asked = null
                    if (answer == DriverAnswer.No) phone.notCharged()
                }
        }
    }

    /** VoltNav was closed, or the vehicle changed, before the driver said whether it charged. */
    private fun askAgain(level: BatteryState?, now: Long) {
        if (asked != null || level?.toConfirm != true || phone.awaitsWay) return
        ask(LevelWatch.Ask.AfterCharge(level.socPercent), now)
        doubted = true
    }

    private fun askConfirm(percent: Int) = board.ask(DriverQuestion.ConfirmLevel(percent)) { answer ->
        asked = null
        if (answer == DriverAnswer.Yes) phone.agree(percent)
    }

    private fun followAsked(level: BatteryState?, now: Long) {
        val ask = asked ?: return
        // Asked again, then the route told the way driven with VoltNav closed: no doubt left.
        if (doubted && ask is LevelWatch.Ask.AfterCharge && level?.toConfirm == false) return withdraw()
        // The battery goes down while it waits for a stop: a « yes » is about the level of that moment.
        if (ask is LevelWatch.Ask.Confirm) level?.let { askConfirm(it.socPercent.roundToInt()) }
        if (doubted || now - askedAtMs < ANSWER_MS) return
        // Nobody said whether it charged: the level goes on as if it had not, to be confirmed.
        doubted = true
        if (ask is LevelWatch.Ask.AfterCharge) phone.doubt()
    }

    private fun withdraw() {
        asked = null
        board.withdraw(DriverQuestion.ConfirmLevel(0).id)
        board.withdraw(DriverQuestion.LevelAfterCharge(0).id)
    }

    // On disk

    private fun alive() {
        aliveAtMs = clock()
        aliveFile.writeText("$aliveAtMs")
    }

    /** One line each: the charge, its powers, the car, its curve, the trip and the departure. */
    private fun save() {
        val open = open ?: return
        val s = open.session
        val text = listOf(
            listOf(s.kind.name, s.startSoc, s.start.uncertaintyPoints, s.startMs, s.targetSoc).joinToString(SEP),
            open.powers.joinToString(SEP) { (at, kw) -> "$at$PAIR$kw" },
            listOf(s.car.usableKwh, s.car.maxAcKw).joinToString(SEP),
            s.car.dcCurve.points.joinToString(SEP) { (soc, kw) -> "$soc$PAIR$kw" },
            open.tripId.orEmpty(),
            open.departure.encode(),
            s.encodeProgress(),
        ).joinToString("\n")
        if (text == savedText) return
        savedText = text
        file.writeText(text)
    }

    private fun decode(text: String): Open {
        val lines = text.split('\n')
        val f = lines[0].split(SEP)
        val powers = lines[1].split(SEP).map { it.split(PAIR).let { (at, kw) -> at.toLong() to kw.toDouble() } }
        val car = lines[2].split(SEP)
        val curve = lines[3].split(SEP).map { it.split(PAIR).let { (soc, kw) -> soc.toDouble() to kw.toDouble() } }
        val session = ChargeSession(
            ChargingCar(car[0].toDouble(), ChargingCurve(curve), car[1].toDouble()),
            ChargerKind.valueOf(f[0]),
            powers.first().second,
            ChargeStart(f[1].toDouble(), f[2].toDouble(), f[3].toLong()),
            f[4].toDouble(),
        )
        powers.drop(1).forEach { (at, kw) -> session.changeStationPower(kw, at) }
        session.restoreProgress(lines.getOrNull(PROGRESS_LINE))
        val departure = ChargeDeparture.decode(lines[5], session.startMs)
        return Open(session, lines[4].ifEmpty { null }, powers.toMutableList(), departure)
    }

    private companion object {
        val AC_KW = listOf(3.7, 7.4, 11.0, 22.0)
        val DC_KW = listOf(50.0, 100.0, 150.0, 300.0)
        const val DEFAULT_KW = 50.0
        const val DEFAULT_TARGET = 80.0
        const val TARGET_STEP = 5.0
        const val STEP_TOLERANCE = 0.01
        const val MIN_TARGET = 20
        const val RAISE_STEP = 10
        const val FULL = 100
        const val PROGRESS_LINE = 6
        const val MS_PER_MIN = 60_000L
        const val SEP = ";"
        const val PAIR = "@"

        /** A typed level at the plug, as the battery estimate counts it. */
        const val START_UNCERTAINTY = 2.0
        const val AT_CHARGER_KM = 0.3
        const val AROUND_PLACE_KM = 0.2

        /** Published positions are often those of the car park, tens of metres from the plug. */
        const val AT_STATION_KM = 0.08

        /** Silent this long during a charge, the app was closed: the charge may have stopped meanwhile. */
        const val CLOSED_GAP_MS = 5 * 60_000L
        const val ALIVE_EVERY_MS = 60_000L

        /** The driver left without answering: the question waits for the next stop, the old level counts no longer. */
        const val ANSWER_MS = 10 * 60_000L

        /** Below what counts as moving, the car may still creep in a car park. */
        const val CREEPING_MPS = 2.0
    }
}

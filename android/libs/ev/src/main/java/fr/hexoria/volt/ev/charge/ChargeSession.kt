package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ChargingCurve
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.SocEstimator
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.cost.ChargerKind
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * The car this session charges. [dcCurve] is the curve the planner uses (published, measured or cautious); AC power is
 * capped by [maxAcKw] and tapers above [AC_TAPER_SOC] like every on-board charger.
 */
data class ChargingCar(val usableKwh: Double, val dcCurve: ChargingCurve, val maxAcKw: Double) {
    init {
        require(usableKwh > 0 && maxAcKw > 0) { "Unusable car figures" }
    }

    /**
     * Power drawn from the station at [soc] on a [kind] charger of [stationKw]. The curve is what the battery takes, as
     * for the planner ([ChargingCurve.storedKw]): the losses come on top of it, and only the station's power caps both.
     */
    fun powerKw(kind: ChargerKind, stationKw: Double, soc: Double): Double = when (kind) {
        ChargerKind.DC -> min(stationKw, dcCurve.powerKw(soc) / ChargeStopEnergy.DC_EFFICIENCY)

        ChargerKind.AC -> {
            val cap = min(stationKw, maxAcKw)
            if (soc < AC_TAPER_SOC) cap else cap * max(MIN_SHARE, (100 - soc) / (100 - AC_TAPER_SOC))
        }
    }

    companion object {
        const val AC_TAPER_SOC = 95.0
        private const val MIN_SHARE = 0.1
    }
}

/** Level when the car was plugged in, with its uncertainty in points (carried into the estimate). */
data class ChargeStart(val socPercent: Double, val uncertaintyPoints: Double, val timeMs: Long)

/** What VoltNav believes about the session at a given time: an estimate, never a measure. */
data class ChargeProgress(
    val socPercent: Double,
    /** ± points: the start level's, plus a share of what was added (curve, station sharing, temperature). */
    val uncertaintyPoints: Double,
    val storedKwh: Double,
    val deliveredKwh: Double,
    val elapsedMin: Double,
    /** Minutes still needed to reach the target, 0 once reached. */
    val remainingMin: Double,
    val powerKw: Double,
)

/**
 * A charging stop the driver started (ALPHA3_PLAN.md A3-4): VoltNav never assumes one. The level is estimated from the
 * start level, the station power the driver confirmed and the car's curve; the driver confirms the real level before
 * leaving ([finish]), which then anchors the battery estimate and feeds the trip cost.
 *
 * @param start level when plugged in (from OBD2, typed or estimated: its uncertainty is carried over).
 * @param targetSoc level the plan asked for; the driver can change it.
 */
class ChargeSession(
    val car: ChargingCar,
    val kind: ChargerKind,
    stationKw: Double,
    val start: ChargeStart,
    targetSoc: Double,
) {
    val startSoc: Double get() = start.socPercent
    val startMs: Long get() = start.timeMs
    private val startUncertaintyPoints: Double get() = start.uncertaintyPoints

    init {
        require(stationKw > 0) { "Station power must be positive" }
        require(startSoc in 0.0..100.0 && targetSoc in 0.0..100.0) { "SoC out of range" }
    }

    var stationKw: Double = stationKw
        private set

    var targetSoc: Double = targetSoc
        private set

    /** Steps already integrated: changing the station power applies from now on, not to the past. */
    private var settledMs = startMs
    private var settledSoc = startSoc
    private var settledStoredKwh = 0.0

    /** ± points of [settledSoc]. */
    private var settledPoints = startUncertaintyPoints

    /** Since when the pace of the charge is compared with the levels given. */
    private var pace = start

    /** What the station seems to give at most, from the levels given; null while it is as announced. */
    var limitKw: Double? = null
        private set

    /** The last level given during the charge: the estimate starts from it. */
    var lastReading: ChargeReading? = null
        private set

    /** The last level given had not risen: whether the car charges at all is to be checked. */
    var stalled: Boolean = false
        private set

    /** Since when the driver said the car no longer charges, still plugged in or not; null while it charges. */
    var pausedMs: Long? = null
        private set

    private val powerNow: Double get() = min(stationKw, limitKw ?: stationKw)

    private val efficiency = if (kind ==
        ChargerKind.DC
    ) {
        ChargeStopEnergy.DC_EFFICIENCY
    } else {
        ChargeStopEnergy.AC_EFFICIENCY
    }

    /** « Mettre en pause »: the level stays where it is until [resume]. */
    fun pause(nowMs: Long) {
        if (pausedMs != null) return
        settle(nowMs)
        pausedMs = nowMs
    }

    /** The car charges again, from the level of the pause or the one given since. */
    fun resume(nowMs: Long) {
        if (pausedMs == null) return
        pausedMs = null
        stalled = false
        settledMs = nowMs
        pace = ChargeStart(settledSoc, settledPoints, nowMs)
    }

    private fun chargedMin(nowMs: Long): Double =
        if (pausedMs != null) 0.0 else (nowMs - settledMs).coerceAtLeast(0L) / MS_PER_MIN

    /** The station turned out slower or faster (shared cabinet, cold battery): new power from [nowMs]. */
    fun changeStationPower(kw: Double, nowMs: Long) {
        require(kw > 0) { "Station power must be positive" }
        settle(nowMs)
        stationKw = kw
        limitKw = null
        stalled = false
        pace = ChargeStart(settledSoc, settledPoints, nowMs)
    }

    /**
     * A level given during the charge is the new start of the estimate; the session and its start stay. When it shows
     * a slower charge than expected, beyond what the two levels may be wrong by, the station is counted at the power
     * that explains it: a cap, not a factor, so the end of the charge, slow anyway, is not slowed down twice. A faster
     * one only lifts that cap: the car's curve is never exceeded. Null when it says nothing new.
     */
    fun observe(reading: ChargeReading): ChargeCorrection? {
        val latest = max(settledMs, lastReading?.atMs ?: startMs)
        if (reading.atMs <= latest || reading.socPercent !in 0.0..FULL) return null
        val expected = progressAt(reading.atMs).socPercent
        val points = if (reading.measured) SocEstimator.MEASURED_POINTS else SocEstimator.TYPED_POINTS
        val minutes = (reading.atMs - pace.timeMs) / MS_PER_MIN
        val due = integrate(pace.socPercent, 0.0, minutes).first - pace.socPercent
        val gained = reading.socPercent - pace.socPercent
        val slack = pace.uncertaintyPoints + points
        val telling = tells(due, slack)
        var found = ChargeCorrection.Pace.KEPT
        if (gained >= STALLED_POINTS) stalled = false
        if (telling) {
            stalled = gained < STALLED_POINTS
            if (stalled) {
                found = ChargeCorrection.Pace.NONE
            } else if (due - gained > slack) {
                found = ChargeCorrection.Pace.SLOWER
                limitKw = powerGiving(gained, pace.socPercent, minutes)
            } else if (gained - due > slack) {
                limitKw = null
            }
        }
        // Too early to tell, but further off than both levels allow: the first one was wrong, not the pace. A gap that
        // is nearly telling keeps its start, so that the next level can tell.
        val off = abs(gained - due)
        val explained = telling && (stalled || off <= slack / 2)
        if (explained || off > slack) {
            pace = ChargeStart(reading.socPercent, points, reading.atMs)
        }
        settledMs = reading.atMs
        settledSoc = reading.socPercent
        settledPoints = points
        settledStoredKwh = max(0.0, reading.socPercent - startSoc) / 100 * car.usableKwh
        lastReading = reading
        return ChargeCorrection(expected, found)
    }

    /** A pause says nothing of the pace: only the level is then taken. */
    private fun tells(due: Double, slack: Double) = pausedMs == null && due >= max(TELLING_POINTS, slack)

    /** This charge as it goes on from [reading], this one left as it is. */
    internal fun copyFrom(reading: ChargeReading): ChargeSession =
        ChargeSession(car, kind, stationKw, start, targetSoc).also {
            it.restoreProgress(encodeProgress())
            it.observe(reading)
        }

    /** The station power that charges [gained] points in [minutes]. */
    private fun powerGiving(gained: Double, from: Double, minutes: Double): Double {
        var low = MIN_KW
        var high = powerNow
        repeat(LIMIT_STEPS) {
            val kw = (low + high) / 2
            if (integrate(from, 0.0, minutes, kw).first - from < gained) low = kw else high = kw
        }
        return high
    }

    fun changeTarget(soc: Double) {
        targetSoc = soc.coerceIn(0.0, 100.0)
    }

    /** « +5 min »: the target, or the level when it is already past it, moved by what [minutes] more give. */
    fun targetAfter(minutes: Int, nowMs: Long): Double {
        val from = max(targetSoc, progressAt(nowMs).socPercent)
        return ceil(levelAfter(from, minutes.toDouble())).coerceAtMost(FULL)
    }

    fun progressAt(nowMs: Long): ChargeProgress {
        val (soc, stored) = integrate(settledSoc, settledStoredKwh, chargedMin(nowMs))
        val remaining = minutesBetween(soc, targetSoc)
        return ChargeProgress(
            socPercent = soc,
            uncertaintyPoints = settledPoints + (soc - settledSoc) * MODEL_ERROR,
            storedKwh = stored,
            deliveredKwh = stored / efficiency,
            elapsedMin = (nowMs - startMs).coerceAtLeast(0L) / MS_PER_MIN,
            remainingMin = remaining,
            powerKw = if (pausedMs == null) car.powerKw(kind, powerNow, soc) else 0.0,
        )
    }

    /** Level reached from [from] after [minutes] more at the current station power. */
    fun levelAfter(from: Double, minutes: Double): Double = integrate(from, 0.0, minutes).first

    /** Minutes the car needs from [from] to [to] at the current station power, charging losses included. */
    fun minutesBetween(from: Double, to: Double): Double {
        if (to <= from) return 0.0
        var soc = from
        var minutes = 0.0
        while (soc < to) {
            val next = min(soc + STEP, to)
            val kw = max(car.powerKw(kind, powerNow, (soc + next) / 2) * efficiency, MIN_KW)
            minutes += (next - soc) / 100 * car.usableKwh / kw * MIN_PER_HOUR
            soc = next
        }
        return minutes
    }

    /**
     * The driver leaves. [confirmedSoc] is the level read on the dashboard (or null when they skip): it becomes a typed
     * level; otherwise the estimate stays an estimate. The stop's energy goes to the trip cost.
     */
    fun finish(nowMs: Long, confirmedSoc: Double?): ChargeResult {
        val p = progressAt(nowMs)
        val soc = confirmedSoc?.coerceIn(0.0, 100.0)
        val level = if (soc != null) {
            BatteryState(
                soc,
                nowMs,
                DataOrigin.MANUAL,
                source = TelemetrySource.MANUAL,
                trust = DataTrust.TYPED_BY_DRIVER,
            )
        } else {
            BatteryState(
                p.socPercent,
                nowMs,
                DataOrigin.ESTIMATED,
                source = TelemetrySource.ESTIMATE,
                trust = DataTrust.ESTIMATED,
                uncertaintyPoints = p.uncertaintyPoints,
            )
        }
        // With a confirmed level, the energy stored follows from it rather than from the model.
        val stored = soc?.let { max(0.0, it - startSoc) / 100 * car.usableKwh } ?: p.storedKwh
        return ChargeResult(level, ChargeStopEnergy(stored, p.elapsedMin, kind), p.socPercent)
    }

    /**
     * The car left without the driver ending the session: [finish] without a confirmed level, carried on from
     * [reading] when it was typed or measured during this charge.
     */
    fun left(nowMs: Long, reading: BatteryState?): ChargeResult {
        val taken = lastReading?.let { reading == null || reading.timestampMs <= it.atMs } ?: false
        val during = reading?.takeIf { !taken }?.takeIf {
            it.timestampMs in startMs + 1..nowMs && (it.origin == DataOrigin.MEASURED || it.origin == DataOrigin.MANUAL)
        } ?: return finish(nowMs, null)
        val measured = during.origin == DataOrigin.MEASURED
        return copyFrom(ChargeReading(during.socPercent, during.timestampMs, measured)).finish(nowMs, null)
    }

    private fun settle(nowMs: Long) {
        val (soc, stored) = integrate(settledSoc, settledStoredKwh, chargedMin(nowMs))
        settledPoints += (soc - settledSoc) * MODEL_ERROR
        settledMs = nowMs
        settledSoc = soc
        settledStoredKwh = stored
    }

    /** Where the estimate starts from and what was learned from the levels given, to go on after a restart. */
    fun encodeProgress(): String {
        val read = lastReading
        return listOf(
            startMs, settledMs, settledSoc, settledStoredKwh, settledPoints, limitKw,
            pace.timeMs, pace.socPercent, pace.uncertaintyPoints,
            read?.atMs, read?.socPercent, read?.measured, stalled, pausedMs,
        ).joinToString(SEP) { "${it ?: ""}" }
    }

    /** Takes up [text] from [encodeProgress]; another session's, or an unreadable one, changes nothing. */
    fun restoreProgress(text: String?) {
        val f = text?.split(SEP)?.takeIf { it.size in PROGRESS_FIELDS && it[0].toLongOrNull() == startMs } ?: return
        val fields = f.iterator().also { it.next() }
        val atMs = fields.next().toLongOrNull() ?: return
        val soc = fields.next().toDoubleOrNull() ?: return
        val stored = fields.next().toDoubleOrNull() ?: return
        val points = fields.next().toDoubleOrNull() ?: return
        val limit = fields.next().toDoubleOrNull()
        val paceMs = fields.next().toLongOrNull() ?: return
        val paceSoc = fields.next().toDoubleOrNull() ?: return
        val pacePoints = fields.next().toDoubleOrNull() ?: return
        val readMs = fields.next().toLongOrNull()
        val readSoc = fields.next().toDoubleOrNull()
        val measured = fields.next() == "true"
        settledMs = atMs
        settledSoc = soc
        settledStoredKwh = stored
        settledPoints = points
        limitKw = limit
        pace = ChargeStart(paceSoc, pacePoints, paceMs)
        lastReading = readMs?.let { at -> readSoc?.let { ChargeReading(it, at, measured) } }
        stalled = fields.next() == "true"
        pausedMs = if (fields.hasNext()) fields.next().toLongOrNull() else null
    }

    /** Level and stored energy after [minutes] of charging from [soc], one-minute steps. */
    private fun integrate(
        soc0: Double,
        stored0: Double,
        minutes: Double,
        stationKw: Double = powerNow,
    ): Pair<Double, Double> {
        var soc = soc0
        var stored = stored0
        var left = minutes
        while (left > 0 && soc < FULL) {
            val step = min(1.0, left)
            val kwh = car.powerKw(kind, stationKw, soc) * efficiency * step / MIN_PER_HOUR
            val gained = min(kwh / car.usableKwh * 100, FULL - soc)
            soc += gained
            stored += gained / 100 * car.usableKwh
            left -= step
        }
        return soc to stored
    }

    companion object {
        /** Share of the added level the estimate may be wrong by (curve, cabinet sharing, battery temperature). */
        const val MODEL_ERROR = 0.1
        private const val STEP = 0.5
        private const val MIN_KW = 0.5
        private const val FULL = 100.0

        /** Below this many points due, the rounding of the dashboard hides the pace. */
        private const val TELLING_POINTS = 5.0
        private const val STALLED_POINTS = 1.0
        private const val LIMIT_STEPS = 20
        private const val SEP = ";"

        /** 13 before the pause existed. */
        private val PROGRESS_FIELDS = 13..14
        private const val MS_PER_MIN = 60_000.0
        private const val MIN_PER_HOUR = 60.0
    }
}

/**
 * End of a session. [level] anchors the battery estimate; [stop] feeds the trip cost; [estimatedSoc] is what VoltNav
 * believed, kept to show the driver how far off it was.
 */
data class ChargeResult(val level: BatteryState, val stop: ChargeStopEnergy, val estimatedSoc: Double)

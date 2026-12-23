package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ChargingCurve
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.SocEstimator
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.cost.ChargerKind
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

    /** Power drawn from the station at [soc] on a [kind] charger of [stationKw]. */
    fun powerKw(kind: ChargerKind, stationKw: Double, soc: Double): Double = when (kind) {
        ChargerKind.DC -> min(stationKw, dcCurve.powerKw(soc))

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

    private val efficiency = if (kind ==
        ChargerKind.DC
    ) {
        ChargeStopEnergy.DC_EFFICIENCY
    } else {
        ChargeStopEnergy.AC_EFFICIENCY
    }

    /** The station turned out slower or faster (shared cabinet, cold battery): new power from [nowMs]. */
    fun changeStationPower(kw: Double, nowMs: Long) {
        require(kw > 0) { "Station power must be positive" }
        settle(nowMs)
        stationKw = kw
    }

    fun changeTarget(soc: Double) {
        targetSoc = soc.coerceIn(0.0, 100.0)
    }

    fun progressAt(nowMs: Long): ChargeProgress {
        val (soc, stored) = integrate(settledSoc, settledStoredKwh, (nowMs - settledMs).coerceAtLeast(0L) / MS_PER_MIN)
        val remaining = minutesBetween(soc, targetSoc)
        val added = soc - startSoc
        return ChargeProgress(
            socPercent = soc,
            uncertaintyPoints = startUncertaintyPoints + added * MODEL_ERROR,
            storedKwh = stored,
            deliveredKwh = stored / efficiency,
            elapsedMin = (nowMs - startMs).coerceAtLeast(0L) / MS_PER_MIN,
            remainingMin = remaining,
            powerKw = car.powerKw(kind, stationKw, soc),
        )
    }

    /** Minutes the car needs from [from] to [to] at the current station power, charging losses included. */
    fun minutesBetween(from: Double, to: Double): Double {
        if (to <= from) return 0.0
        var soc = from
        var minutes = 0.0
        while (soc < to) {
            val next = min(soc + STEP, to)
            val kw = max(car.powerKw(kind, stationKw, (soc + next) / 2) * efficiency, MIN_KW)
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
        val during = reading?.takeIf {
            it.timestampMs in startMs + 1..nowMs && (it.origin == DataOrigin.MEASURED || it.origin == DataOrigin.MANUAL)
        } ?: return finish(nowMs, null)
        val from = ChargeStart(during.socPercent, SocEstimator.TYPED_POINTS, during.timestampMs)
        val level = ChargeSession(car, kind, stationKw, from, targetSoc).finish(nowMs, null).level
        val stored = max(0.0, level.socPercent - startSoc) / 100 * car.usableKwh
        val minutes = (nowMs - startMs) / MS_PER_MIN
        return ChargeResult(level, ChargeStopEnergy(stored, minutes, kind), level.socPercent)
    }

    private fun settle(nowMs: Long) {
        val (soc, stored) = integrate(settledSoc, settledStoredKwh, (nowMs - settledMs).coerceAtLeast(0L) / MS_PER_MIN)
        settledMs = nowMs
        settledSoc = soc
        settledStoredKwh = stored
    }

    /** Level and stored energy after [minutes] of charging from [soc], one-minute steps. */
    private fun integrate(soc0: Double, stored0: Double, minutes: Double): Pair<Double, Double> {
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
        private const val MS_PER_MIN = 60_000.0
        private const val MIN_PER_HOUR = 60.0
    }
}

/**
 * End of a session. [level] anchors the battery estimate; [stop] feeds the trip cost; [estimatedSoc] is what VoltNav
 * believed, kept to show the driver how far off it was.
 */
data class ChargeResult(val level: BatteryState, val stop: ChargeStopEnergy, val estimatedSoc: Double)

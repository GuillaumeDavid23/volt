package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.charge.ChargeEta
import fr.hexoria.volt.ev.charge.ChargeSession
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * What the charging screen shows (Alpha 4.5): time left before leaving first, then the current level, the target and
 * the estimated departure. No new energy figure: the time comes from [ChargeSession.minutesBetween] (station power the
 * driver confirmed, the car's curve), started from the best level VoltNav has.
 *
 * - [Basis.MEASURED]: an OBD2 reading taken during this charge;
 * - [Basis.TYPED]: a level the driver typed during this charge (dashboard), shown with its time;
 * - [Basis.ESTIMATED]: neither, the session's own estimate with its ± points, always said to be one.
 */
data class ChargeScreen(
    val basis: Basis,
    val socPercent: Int,
    /** ± points of the estimate; null for a measured or typed level. */
    val uncertaintyPoints: Int?,
    /** When the level was read or typed; the current time for an estimate. */
    val levelAtMs: Long,
    val targetPercent: Int,
    val eta: ChargeEta,
    /** Estimated departure (now + time left), null once the target should be reached. */
    val departureMs: Long?,
) {
    enum class Basis { MEASURED, TYPED, ESTIMATED }

    val isEstimate: Boolean get() = basis == Basis.ESTIMATED

    /** Hours and minutes of a time left, for « ≈ 1 h 05 » or « ≈ 15 min ». */
    data class Duration(val hours: Int, val minutes: Int)

    companion object {
        private const val MS_PER_MIN = 60_000.0
        private const val MIN_PER_HOUR = 60

        /** The uncertainty is never shown as 0: an estimate is never exact (same floor as Alpha 3). */
        private const val MIN_POINTS = 1

        /**
         * [reading] is VoltNav's fresh battery level (null when none). It counts only when measured or typed after
         * the charge started and not dated in the future; a level typed before plugging in is the session's start.
         */
        fun of(session: ChargeSession, reading: BatteryState?, nowMs: Long): ChargeScreen {
            val target = session.targetSoc
            val used = reading?.takeIf {
                it.timestampMs > session.startMs && it.timestampMs <= nowMs &&
                    (it.origin == DataOrigin.MEASURED || it.origin == DataOrigin.MANUAL)
            }
            if (used == null) {
                val p = session.progressAt(nowMs)
                val eta = ChargeEta.of(p.socPercent, target, p.remainingMin)
                return ChargeScreen(
                    Basis.ESTIMATED,
                    p.socPercent.roundToInt(),
                    p.uncertaintyPoints.roundToInt().coerceAtLeast(MIN_POINTS),
                    nowMs,
                    target.roundToInt(),
                    eta,
                    departure(eta, nowMs),
                )
            }
            // Time from the reading's level, counted from the reading's time: a level typed 10 min ago is not now's.
            val leaveMs =
                used.timestampMs + (session.minutesBetween(used.socPercent, target) * MS_PER_MIN).roundToLong()
            val eta = ChargeEta.of(used.socPercent, target, (leaveMs - nowMs) / MS_PER_MIN)
            return ChargeScreen(
                if (used.origin == DataOrigin.MEASURED) Basis.MEASURED else Basis.TYPED,
                used.socPercent.roundToInt(),
                null,
                used.timestampMs,
                target.roundToInt(),
                eta,
                departure(eta, nowMs),
            )
        }

        private fun departure(eta: ChargeEta, nowMs: Long): Long? =
            (eta as? ChargeEta.Minutes)?.let { nowMs + it.minutes * MS_PER_MIN.toLong() }

        /** 15 → 0 h 15, 65 → 1 h 05. */
        fun split(minutes: Int): Duration =
            minutes.coerceAtLeast(0).let { Duration(it / MIN_PER_HOUR, it % MIN_PER_HOUR) }
    }
}

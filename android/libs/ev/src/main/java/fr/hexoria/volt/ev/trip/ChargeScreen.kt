package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.charge.ChargeEta
import fr.hexoria.volt.ev.charge.ChargeReading
import fr.hexoria.volt.ev.charge.ChargeSession
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * What the charging screen shows (Alpha 4.5): time left before leaving first, then the current level, the target and
 * the estimated departure. No new energy figure: the time comes from [ChargeSession.minutesBetween] (station power the
 * driver confirmed, the car's curve), started from the best level VoltNav has.
 *
 * - [Basis.MEASURED]: an OBD2 reading taken during this charge;
 * - [Basis.TYPED]: a level the driver typed during this charge (dashboard), and from the next minute what was
 *   estimated since, always said to be so ([isEstimate]);
 * - [Basis.ESTIMATED]: the session's own estimate with its ± points, from the start or from [measuredBefore].
 */
data class ChargeScreen(
    val basis: Basis,
    val socPercent: Int,
    /** ± points of the estimate; null for a level measured, or typed just now. */
    val uncertaintyPoints: Int?,
    /** When the level was read or typed; the current time for an estimate. */
    val levelAtMs: Long,
    val targetPercent: Int,
    val eta: ChargeEta,
    /** Estimated departure (now + time left), null once the target should be reached. */
    val departureMs: Long?,
    /** The last OBD2 reading of this charge, when it is too old to be shown: the estimate goes on from it. */
    val measuredBefore: ChargeReading? = null,
) {
    enum class Basis { MEASURED, TYPED, ESTIMATED }

    val isEstimate: Boolean get() = uncertaintyPoints != null

    /** Hours and minutes of a time left, for « 1 h 05 » or « 15 min ». */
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
            if (used?.origin == DataOrigin.MEASURED) {
                // Time from the reading's level, counted from the reading's time.
                val leaveMs =
                    used.timestampMs + (session.minutesBetween(used.socPercent, target) * MS_PER_MIN).roundToLong()
                val eta = ChargeEta.of(used.socPercent, target, (leaveMs - nowMs) / MS_PER_MIN)
                return ChargeScreen(
                    Basis.MEASURED,
                    used.socPercent.roundToInt(),
                    null,
                    used.timestampMs,
                    target.roundToInt(),
                    eta,
                    departure(session, eta, nowMs),
                )
            }
            val given = used?.let { ChargeReading(it.socPercent, it.timestampMs, measured = false) }
                ?.takeIf { it.atMs > (session.lastReading?.atMs ?: 0L) }
            val from = if (given == null) session else session.copyFrom(given)
            val last = given ?: session.lastReading
            val p = from.progressAt(nowMs)
            val eta = ChargeEta.of(p.socPercent, target, p.remainingMin)
            val typed = last?.takeIf { !it.measured }
            val justTyped = typed != null && nowMs - typed.atMs < MS_PER_MIN
            return ChargeScreen(
                if (typed != null) Basis.TYPED else Basis.ESTIMATED,
                p.socPercent.roundToInt(),
                p.uncertaintyPoints.roundToInt().coerceAtLeast(MIN_POINTS).takeIf { !justTyped },
                typed?.atMs ?: nowMs,
                target.roundToInt(),
                eta,
                departure(session, eta, nowMs),
                last?.takeIf { it.measured },
            )
        }

        /** None while the charge is paused: it depends on when it goes on. */
        private fun departure(session: ChargeSession, eta: ChargeEta, nowMs: Long): Long? =
            (eta as? ChargeEta.Minutes)?.takeIf { session.pausedMs == null }
                ?.let { nowMs + it.minutes * MS_PER_MIN.toLong() }

        /** 15 → 0 h 15, 65 → 1 h 05. */
        fun split(minutes: Int): Duration =
            minutes.coerceAtLeast(0).let { Duration(it / MIN_PER_HOUR, it % MIN_PER_HOUR) }
    }
}

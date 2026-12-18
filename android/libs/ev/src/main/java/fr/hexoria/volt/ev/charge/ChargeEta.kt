package fr.hexoria.volt.ev.charge

import kotlin.math.roundToInt

/**
 * The time line of the charging screen. A level already at or above the target says so: never « About 1 min to
 * 80 % » at 89 % (campaign 4, N3: the minute came from rounding 0 min up to 1).
 */
sealed interface ChargeEta {
    data class Minutes(val minutes: Int) : ChargeEta

    data object Reached : ChargeEta

    companion object {
        /** Below this many minutes the target counts as reached (one screen refresh away). */
        private const val REACHED_MIN = 0.5

        @JvmStatic
        fun of(socPercent: Double, targetSoc: Double, minutesLeft: Double): ChargeEta =
            if (socPercent >= targetSoc || minutesLeft <= REACHED_MIN) {
                Reached
            } else {
                Minutes(minutesLeft.roundToInt().coerceAtLeast(1))
            }
    }
}

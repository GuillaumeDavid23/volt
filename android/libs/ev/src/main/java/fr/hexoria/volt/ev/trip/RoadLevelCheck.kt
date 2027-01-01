package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import kotlin.math.roundToInt

/**
 * « Batterie : environ 54 % ? » on a long fast road, when nothing reads the level in the car: when to ask, and for how
 * long. Only on a calm stretch, never twice in a short time, and never about a level the car gives itself. An answer
 * is one tap: right as it is, or a few points more or less
 * ([fr.hexoria.volt.ev.ask.DriverQuestion.CheckLevel]).
 */
class RoadLevelCheck {
    /**
     * @param level the level shown now.
     * @param toManeuverKm to the next turn, exit or toll; null when the guidance does not know it.
     * @param busy an alert, another question or a spoken instruction is on.
     * @param next arrival at the next stop, or at the destination without one; null when unknown.
     */
    class Moment(
        val atMs: Long,
        val speedKmh: Double,
        val level: BatteryState?,
        val toManeuverKm: Double?,
        val busy: Boolean = false,
        val next: Arrival? = null,
    )

    /** Levels on arriving, central and prudent, and the [reservePercent] the plan keeps there. */
    class Arrival(val percent: Double, val prudentPercent: Double, val reservePercent: Double) {
        /** The central figure keeps the reserve, the prudent one does not: the level now decides. */
        val doubtful: Boolean get() = percent >= reservePercent && prudentPercent < reservePercent
    }

    private var steadySinceMs: Long? = null
    private var shownSinceMs: Long? = null
    private var lastAskedMs: Long? = null

    /**
     * The level to ask about now, rounded; null for no question (the one shown goes away).
     *
     * @param correcting the driver opened the corrections and has not picked one yet.
     */
    fun ask(now: Moment, correcting: Boolean = false): Int? {
        val steady = if (now.speedKmh >= FAST_KMH) {
            now.atMs - (steadySinceMs ?: now.atMs.also { steadySinceMs = it }) >= STEADY_MS
        } else {
            steadySinceMs = null
            false
        }
        val shown = shownSinceMs
        val wanted = if (shown != null) now.atMs - shown < (if (correcting) CORRECTING_MS else SHOWN_MS) else isDue(now)
        val ahead = now.toManeuverKm ?: 0.0
        val calm = steady && !now.busy && ahead >= if (shown == null) CLEAR_KM else STILL_CLEAR_KM
        val level = now.level?.takeIf { asksAbout(it, now.atMs) }
        if (!wanted || !calm || level == null) {
            shownSinceMs = null
            return null
        }
        if (shown == null) {
            shownSinceMs = now.atMs
            lastAskedMs = now.atMs
        }
        return level.socPercent.roundToInt()
    }

    /** The driver answered: the question goes away, and comes back no sooner than one left alone. */
    fun answered() {
        shownSinceMs = null
    }

    private fun isDue(now: Moment): Boolean {
        val level = now.level ?: return false
        val told = maxOf(level.sourceTimeMs, lastAskedMs ?: Long.MIN_VALUE)
        val doubtful = level.toConfirm || now.next?.doubtful == true
        return now.atMs - told >= if (doubtful) DOUBTFUL_MS else LONG_MS
    }

    private fun asksAbout(level: BatteryState, nowMs: Long): Boolean =
        level.origin == DataOrigin.ESTIMATED && level.usableAt(nowMs)

    companion object {
        const val FAST_KMH = 80.0
        const val STEADY_MS = 3 * 60_000L

        /** Two minutes and a half at 120 km/h: time to look at the dashboard and answer. */
        const val CLEAR_KM = 5.0
        const val STILL_CLEAR_KM = 2.5

        const val LONG_MS = 45 * 60_000L
        const val DOUBTFUL_MS = 20 * 60_000L
        const val SHOWN_MS = 20_000L

        /** From the question itself, so at least a minute to pick a correction; a forgotten list closes. */
        const val CORRECTING_MS = SHOWN_MS + 60_000L
    }
}

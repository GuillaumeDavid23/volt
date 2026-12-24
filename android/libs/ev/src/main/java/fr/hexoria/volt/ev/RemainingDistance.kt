package fr.hexoria.volt.ev

import kotlin.math.abs

/**
 * Distance left on the route for the energy estimates (Alpha 4.5.3). The router hands the app a distance formatted
 * for display, rounded to the kilometre from 10 km: the energy still to drive stayed frozen for a kilometre while the
 * battery kept draining, so the in-trip correction swung and the arrival jumped by points every kilometre (found by
 * the 20/12 emulator campaign). The router's completion percentage is not rounded: with the length of the route it
 * gives the distance left to the metre.
 */
object RemainingDistance {
    /** Rounding of the displayed distance (half a unit) plus a little slack for a route length read separately. */
    const val MAX_GAP_KM = 0.6
    const val MAX_GAP_SHARE = 0.02
    private const val PERCENT = 100.0

    /**
     * [routeLengthKm] × (1 − [completionPercent] / 100) when it agrees with the [displayedKm] the router gave (same
     * route), else [displayedKm].
     */
    @JvmStatic
    fun km(displayedKm: Double, routeLengthKm: Double?, completionPercent: Double): Double {
        if (routeLengthKm == null || !(routeLengthKm > 0) || !completionPercent.isFinite()) return displayedKm
        val precise = routeLengthKm * (1 - completionPercent.coerceIn(0.0, PERCENT) / PERCENT)
        if (!displayedKm.isFinite()) return displayedKm
        val agrees = abs(precise - displayedKm) <= MAX_GAP_KM + MAX_GAP_SHARE * displayedKm
        return if (agrees) precise else displayedKm
    }
}

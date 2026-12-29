package fr.hexoria.volt.ev

import kotlin.math.abs

/**
 * Distance left on the route for the energy estimates (Alpha 4.5.3). The router hands the app a distance formatted
 * for display, rounded to the kilometre from 10 km: the energy still to drive stayed frozen for a kilometre while the
 * battery kept draining, so the in-trip correction swung and the arrival jumped by points every kilometre (found by
 * the 20/12 emulator campaign). The length of the route less what is driven of it gives the distance left to the metre.
 *
 * The router's completion percentage also counts what was driven before the route was rebuilt: 5 km after the start of
 * a 209 km route it is 5 km short. Taken for the distance left whenever the rounding let it through, it swung by 5 km
 * and back, each swing passing for kilometres driven for free: the arrival climbed from 11 to 34 % (29/12 campaign).
 */
object RemainingDistance {
    /** Rounding of the displayed distance (half a unit) plus a little slack for a route length read separately. */
    const val MAX_GAP_KM = 0.6
    private const val PERCENT = 100.0

    /**
     * [routeLengthKm] less [drivenKm] of it, or without that figure less [completionPercent] of it, when it agrees with
     * the [displayedKm] the router gave (same route), else [displayedKm].
     */
    @JvmStatic
    @JvmOverloads
    fun km(displayedKm: Double, routeLengthKm: Double?, completionPercent: Double, drivenKm: Double? = null): Double {
        if (routeLengthKm == null || !(routeLengthKm > 0) || !displayedKm.isFinite()) return displayedKm
        val driven = drivenKm?.takeIf { it >= 0 }
            ?: (routeLengthKm * completionPercent.coerceIn(0.0, PERCENT) / PERCENT)
        val precise = (routeLengthKm - driven).coerceAtLeast(0.0)
        return if (abs(precise - displayedKm) <= MAX_GAP_KM) precise else displayedKm
    }
}

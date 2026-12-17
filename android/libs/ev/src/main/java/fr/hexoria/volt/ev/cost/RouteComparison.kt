package fr.hexoria.volt.ev.cost

import fr.hexoria.volt.ev.toll.TollEstimate
import kotlin.math.roundToInt

/**
 * Everything one route costs, under the convention of [TripCostEngine.electric]: energy the trip uses plus tolls.
 * Charging time is part of [totalTimeS] (driving + charging + stop overhead), as the driver lives it.
 */
data class RouteCost(
    val totalTimeS: Double,
    val energy: Money,
    val toll: TollEstimate,
    val chargingStops: Int = 0,
    val chargingTimeS: Double = 0.0,
) {
    /** Energy + tolls; unknown as soon as one part is unknown, never a partial sum shown as a total. */
    val total: Money get() = energy + toll.money
}

/**
 * Difference between a route and a reference route, for one-line explanations such as « 33 minutes gagnées pour
 * 19,60 € supplémentaires ». The wording stays in the app (translations); this only says what to say.
 *
 * @param minutesSaved positive when [route] is faster than the reference.
 * @param extraEur positive when [route] costs more; null when either total is unknown.
 */
data class TradeOff(val minutesSaved: Int, val extraEur: Double?) {
    /** Time difference under [MEANINGFUL_MINUTES] is noise for the driver and is not put forward. */
    val timeMatters: Boolean get() = kotlin.math.abs(minutesSaved) >= MEANINGFUL_MINUTES

    /** Price difference under [MEANINGFUL_EUR] is not put forward either. */
    val costMatters: Boolean get() = extraEur != null && kotlin.math.abs(extraEur) >= MEANINGFUL_EUR

    companion object {
        const val MEANINGFUL_MINUTES = 3
        const val MEANINGFUL_EUR = 0.5

        @JvmStatic
        fun between(route: RouteCost, reference: RouteCost): TradeOff {
            val minutes = ((reference.totalTimeS - route.totalTimeS) / 60.0).roundToInt()
            val a = route.total
            val b = reference.total
            val extra = if (a is Money.Known && b is Money.Known) roundCents(a.eur - b.eur) else null
            return TradeOff(minutes, extra)
        }

        private fun roundCents(eur: Double): Double = (eur * 100).roundToInt() / 100.0
    }
}

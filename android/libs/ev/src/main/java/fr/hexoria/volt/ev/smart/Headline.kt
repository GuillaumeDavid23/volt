package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.cost.Money
import kotlin.math.roundToInt

/**
 * The one sentence that says why a route is worth looking at, against another one. No wording here: the app words it
 * (« Économisez 12 € en roulant 8 minutes de plus. »). Every figure is a difference between two routes really
 * computed; a saving that the doubt on the prices could undo is never said.
 */
sealed interface Headline {
    /** Faster and cheaper at once. */
    data class SavesBoth(val minutes: Int, val eur: Double, val estimated: Boolean) : Headline

    /** [moreMinutes] and [moreSmallRoadsKm] are 0 when they are not worth a word. */
    data class SavesMoney(
        val eur: Double,
        val estimated: Boolean,
        val moreMinutes: Int,
        val moreSmallRoadsKm: Int,
        val avoidsToll: Boolean,
    ) : Headline

    /** [moreEur] null when a price is missing, 0 when the difference is not worth a word. */
    data class SavesTime(val minutes: Int, val moreEur: Double?, val estimated: Boolean) : Headline

    /** The same arrival, give or take a few minutes, with fewer charges. */
    data class FewerStops(val stops: Int) : Headline

    data class ShorterWithoutToll(val km: Int) : Headline

    data class AvoidsToll(val moreMinutes: Int) : Headline

    data class FewerSmallRoads(val km: Int, val moreMinutes: Int) : Headline

    /** Nothing to gain: said plainly on a route the driver picked anyway. */
    data class CostsMore(val moreMinutes: Int, val moreEur: Double?, val estimated: Boolean = false) : Headline

    /** No difference worth a word. */
    data object Equivalent : Headline

    /** Both the fastest and the cheapest of the routes proposed. */
    data object BestOfAll : Headline

    /** The router found no other one. */
    data object OnlyRoute : Headline

    companion object {
        const val WORTH_MINUTES = 3
        const val WORTH_SMALL_KM = 3
        private const val WORTH_SHORTER_KM = 5
        private const val S_PER_MIN = 60.0

        /** Why take [route] rather than [other]. */
        fun of(route: RouteFigures, other: RouteFigures): Headline {
            val faster = ((other.totalS - route.totalS) / S_PER_MIN).roundToInt()
            val saving = route.money.savedOn(other.money)
            val saved = saving?.takeIf { it.isReal() }
            val smallKm = extraSmallKm(route, other)
            return when {
                saved != null && faster >= WORTH_MINUTES -> SavesBoth(faster, saved.eur, saved.estimated)

                saved != null -> SavesMoney(
                    saved.eur,
                    saved.estimated,
                    moreMinutes = (-faster).takeIf { it >= WORTH_MINUTES } ?: 0,
                    moreSmallRoadsKm = smallKm.takeIf { it >= WORTH_SMALL_KM } ?: 0,
                    avoidsToll = avoidsToll(route, other),
                )

                faster >= WORTH_MINUTES -> SavesTime(faster, moreEur(route, other), saving?.estimated == true)

                else -> besidesTimeAndMoney(route, other, faster, smallKm)
            }
        }

        private fun besidesTimeAndMoney(
            route: RouteFigures,
            other: RouteFigures,
            faster: Int,
            smallKm: Int,
        ): Headline {
            val sameTime = -faster < WORTH_MINUTES
            val fewerStops = other.stopCount - route.stopCount
            val shorter = (other.distanceKm - route.distanceKm).roundToInt()
            val slower = if (sameTime) 0 else -faster
            val more = moreEur(route, other)
            val estimated = route.money.savedOn(other.money)?.estimated == true
            return when {
                sameTime && fewerStops > 0 -> FewerStops(fewerStops)
                avoidsToll(route, other) && sameTime && shorter >= WORTH_SHORTER_KM -> ShorterWithoutToll(shorter)
                avoidsToll(route, other) -> AvoidsToll(slower)
                -smallKm >= WORTH_SMALL_KM -> FewerSmallRoads(-smallKm, slower)
                !sameTime || (more ?: 0.0) > 0 -> CostsMore(slower, more, estimated)
                else -> Equivalent
            }
        }

        private fun avoidsToll(route: RouteFigures, other: RouteFigures) = route.tolled == false && other.tolled == true

        private fun extraSmallKm(route: RouteFigures, other: RouteFigures): Int {
            val mine = route.roads?.minorKm ?: return 0
            return (mine - (other.roads?.minorKm ?: return 0)).roundToInt()
        }

        /** Null when a price is missing, 0 under what is worth telling. */
        private fun moreEur(route: RouteFigures, other: RouteFigures): Double? {
            if (route.money.total is Money.Unknown || other.money.total is Money.Unknown) return null
            val more = other.money.savedOn(route.money)?.eur ?: return null
            return if (more >= Saving.WORTH_TELLING_EUR) more else 0.0
        }
    }
}

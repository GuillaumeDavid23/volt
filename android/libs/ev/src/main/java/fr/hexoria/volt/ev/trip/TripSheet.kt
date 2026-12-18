package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.routing.TollInfo

/**
 * What the route preparation sheet shows, read only from [TripOptions] so the summary, the route cards and the
 * timeline can never disagree (Alpha 4): the shown route's figures, every route as a card with its trade-off against
 * the shown one, and the steps of the trip in route order. No wording here: the app words it.
 */
data class TripSheet(val shown: TripOption, val routes: List<RouteCard>, val steps: List<Step>) {
    /** What sets a route apart from the others; one per card at most, so a card stays one glance. */
    enum class Tag { FASTEST, NO_TOLL, CHEAPEST, FEWEST_STOPS }

    /**
     * One route of the comparison. [vsShown] is null for the shown route itself, for every route while the shown
     * one is not checked yet (comparisons only on checked totals), and for a route not [TripOption.comparable].
     */
    data class RouteCard(val option: TripOption, val tag: Tag?, val vsShown: TripComparison?)

    /** One step of the timeline, departure first and destination last. */
    sealed interface Step {
        /** [socPercent] null when the departure level is not known yet. */
        data class Departure(val socPercent: Double?) : Step

        /** A stop the driver added that is not a charge (or whose charger the plan does not use). */
        data class DriverStop(val name: String?) : Step

        /**
         * A charge. [useful] false for a driver's own charger the trip does not need (« no charge needed here »),
         * never shown as a 0 % charge. [name] already readable (see [ChargerNames]), null when the data has none.
         */
        data class Charge(val stop: TripStop, val name: String?, val useful: Boolean) : Step {
            val arrivalSocPercent: Double get() = stop.charge.arrivalSocPercent
            val departureSocPercent: Double get() = stop.charge.departureSocPercent
            val chargeS: Double get() = stop.charge.chargeTimeS
        }

        data class Arrival(val socPercent: Double?) : Step
    }

    /** An intermediate point of the route as the router has it, in route order. */
    data class RoutePoint(val name: String?, val stationId: String?)

    companion object {
        /** Below this many points a driver's own charger brings nothing (same threshold as the route check). */
        private const val USEFUL_POINTS = PlanCheck.MIN_USEFUL_POINTS

        /**
         * The sheet for the current request, or null while no route of [options] is shown. [points] are the route's
         * intermediate points not yet passed; a charge of the shown option is matched to its point by station id, so
         * the driver's stops keep their place among the charges.
         */
        fun of(options: TripOptions, departureSocPercent: Double?, points: List<RoutePoint>): TripSheet? {
            val shown = options.active ?: return null
            val current = options.all.filter { it.id.generation == options.generation }
            return TripSheet(shown, cards(shown, current), steps(shown, departureSocPercent, points))
        }

        internal fun cards(shown: TripOption, all: List<TripOption>): List<RouteCard> {
            if (all.size < 2) return emptyList()
            // Tags and trade-offs only between routes keeping the reserves: a route arriving under it is no saving.
            val tags = tags(all.filter { it.comparable })
            return all.sortedBy { it.variant }.map { o ->
                val vs = if (o.id != shown.id && shown.checked && o.comparable) TripComparison.of(o, shown) else null
                RouteCard(o, tags[o.id], vs)
            }
        }

        /** Each tag goes to the one route that clearly holds it; a route gets its first tag only. */
        private fun tags(feasible: List<TripOption>): Map<TripOptionId, Tag> {
            if (feasible.size < 2) return emptyMap()
            val out = mutableMapOf<TripOptionId, Tag>()
            fun give(tag: Tag, winner: TripOption?) {
                if (winner != null && winner.id !in out) out[winner.id] = tag
            }
            give(Tag.FASTEST, uniqueMin(feasible) { it.totalS / SECONDS_PER_MIN })
            val tolled = feasible.any { it.toll is TollInfo.Tolled }
            if (tolled) give(Tag.NO_TOLL, feasible.singleOrNull { it.toll == TollInfo.None })
            val priced = feasible.filter { it.energyCost is Money.Known }
            if (priced.size == feasible.size) {
                give(Tag.CHEAPEST, uniqueMin(priced) { (it.energyCost as Money.Known).eur / MEANINGFUL_EUR })
            }
            give(Tag.FEWEST_STOPS, uniqueMin(feasible) { it.stopCount.toDouble() })
            return out
        }

        /** The option whose value is the smallest by at least one unit of [value]; null on a tie. */
        private fun uniqueMin(options: List<TripOption>, value: (TripOption) -> Double): TripOption? {
            val sorted = options.sortedBy(value)
            val best = sorted.first()
            return best.takeIf { value(sorted[1]) - value(best) >= 1.0 }
        }

        internal fun steps(shown: TripOption, departureSocPercent: Double?, points: List<RoutePoint>): List<Step> {
            val start = Step.Departure(departureSocPercent)
            val charges = shown.stops.toMutableList()
            val middle = mutableListOf<Step>()
            for (p in points) {
                val charge = p.stationId?.let { id ->
                    charges.firstOrNull { it.charge.stationOnRoute.station.id == id }
                }
                if (charge == null) {
                    middle += Step.DriverStop(p.name)
                    continue
                }
                charges -= charge
                middle += chargeStep(charge)
            }
            // Charges without a route point yet (route being rebuilt): after the matched ones, in plan order.
            middle += charges.map(::chargeStep)
            return listOf(start) + middle + Step.Arrival(shown.arrivalSocPercent)
        }

        private fun chargeStep(s: TripStop): Step.Charge {
            val points = s.charge.departureSocPercent - s.charge.arrivalSocPercent
            return Step.Charge(
                s,
                ChargerNames.readable(s.charge.stationOnRoute.station),
                useful = !s.driverStop || points >= USEFUL_POINTS,
            )
        }

        private const val SECONDS_PER_MIN = TripComparison.MEANINGFUL_MINUTES * 60.0
        private const val MEANINGFUL_EUR = TripComparison.MEANINGFUL_EUR
    }
}

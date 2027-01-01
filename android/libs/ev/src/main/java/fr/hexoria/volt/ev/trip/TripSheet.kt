package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.toll.TollEstimate

/**
 * What the route preparation sheet shows, read only from [TripOptions] so the summary, the route cards and the
 * timeline can never disagree (Alpha 4): the shown route's figures, every route as a card with its trade-off against
 * the shown one, and the steps of the trip in route order. No wording here: the app words it.
 */
data class TripSheet(val shown: TripOption, val routes: List<RouteCard>, val steps: List<Step>) {
    /**
     * What sets a route apart from the others; one per card at most, so a card stays one glance. [NO_TOLL] and [TOLL]
     * also name the routes left without a better reason when tolls are what separates the proposals.
     */
    enum class Tag { FASTEST, FASTEST_NO_TOLL, NO_TOLL, CHEAPEST, FEWEST_STOPS, TOLL }

    /**
     * One route of the comparison. [vsShown] is null for the shown route itself, for every route while the shown
     * one is not checked yet (comparisons only on checked totals), and for a route not [TripOption.comparable].
     * [roads] are the ones the route is recognised by, [motorway] its share of motorway when it differs.
     * [trade]: what the toll brings, on a tolled route against the fastest toll-free one, and on that one against the
     * fastest tolled one.
     */
    data class RouteCard(
        val option: TripOption,
        val tag: Tag?,
        val vsShown: TripComparison?,
        val roads: List<String> = emptyList(),
        val motorway: RouteWay.Motorway? = null,
        val trade: TollTrade? = null,
    )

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
         * the driver's stops keep their place among the charges. [ways] tell which way each route goes, by variant,
         * and [tollOf] what its tolls cost.
         */
        fun of(
            options: TripOptions,
            departureSocPercent: Double?,
            points: List<RoutePoint>,
            ways: List<RouteWay> = emptyList(),
            tollOf: (TripOption) -> TollEstimate? = { null },
        ): TripSheet? {
            val mealS = options.mealS()
            val current = options.all.filter { it.id.generation == options.generation }
                .map { it.copy(tollPrice = tollOf(it), mealS = mealS) }
            val shown = options.active?.let { a -> current.firstOrNull { it.id == a.id } ?: a.copy(mealS = mealS) }
                ?: return null
            return TripSheet(shown, cards(shown, current, ways), steps(shown, departureSocPercent, points))
        }

        /** Every route of [proposed] as a card against the [shown] one; none when there is nothing to choose. */
        fun cards(shown: TripOption, proposed: List<TripOption>, ways: List<RouteWay> = emptyList()): List<RouteCard> {
            val all = proposed.filter { it.id == shown.id || !uselessToll(it, proposed, ways) }
            if (all.size < 2) return emptyList()
            // Tags and trade-offs only between routes keeping the reserves: a route arriving under it is no saving.
            val tags = tags(all.filter { it.comparable })
            val fastest = all.filter { it.comparable }.sortedBy { it.totalS }
            val free = fastest.firstOrNull { it.toll == TollInfo.None }
            val tolled = fastest.firstOrNull { it.toll is TollInfo.Tolled }
            val routes = all.sortedBy { it.variant }
            val named = routes.map { ways.getOrNull(it.variant)?.roads.orEmpty() }
            return routes.mapIndexed { i, o ->
                val vs = if (o.id != shown.id && shown.checked && o.comparable) TripComparison.of(o, shown) else null
                val others = (routes - o).map { ways.getOrNull(it.variant) to it.distanceKm }
                val motorway = RouteWay.motorway(ways.getOrNull(o.variant), o.distanceKm, others)
                // Two cards naming the same roads tell nothing apart.
                val roads = named[i].takeIf { mine -> named.count { it == mine } == 1 }.orEmpty()
                val pair = if (o.id == free?.id) tolled to free else o.takeIf { it.comparable } to free
                val trade = pair.let { (t, f) -> if (t != null && f != null) TollTrade.of(t, f) else null }
                RouteCard(o, tags[o.id], vs, roads, motorway, trade)
            }
        }

        /** A toll that saves no time a driver feels, on a route that is not a motorway drive either. */
        private fun uselessToll(o: TripOption, all: List<TripOption>, ways: List<RouteWay>): Boolean {
            val others = (all - o).map { ways.getOrNull(it.variant) to it.distanceKm }
            if (RouteWay.motorway(ways.getOrNull(o.variant), o.distanceKm, others) != null) return false
            return all.any { free -> free.comparable && (o.savedByTollS(free) ?: return@any false) < MEANINGFUL_S }
        }

        /**
         * Each tag goes to the one route that clearly holds it; a route gets its first tag only. Routes left without
         * any then say whether they are tolled, when the proposals differ on it.
         */
        private fun tags(feasible: List<TripOption>): Map<TripOptionId, Tag> {
            if (feasible.size < 2) return emptyMap()
            val out = mutableMapOf<TripOptionId, Tag>()
            fun give(tag: Tag, winner: TripOption?) {
                if (winner != null && winner.id !in out) out[winner.id] = tag
            }
            give(Tag.FASTEST, uniqueMin(feasible) { it.totalS / MEANINGFUL_S })
            val tollFree = feasible.filter { it.toll == TollInfo.None }
            val tolled = feasible.any { it.toll is TollInfo.Tolled }
            if (tolled && tollFree.size > 1) {
                give(Tag.FASTEST_NO_TOLL, uniqueMin(tollFree) { it.totalS / MEANINGFUL_S })
            } else if (tolled) {
                give(Tag.NO_TOLL, tollFree.singleOrNull())
            }
            // Tolls included: a route whose toll is unknown leaves nobody the cheapest.
            if (feasible.all { it.totalCost is Money.Known }) {
                give(Tag.CHEAPEST, uniqueMin(feasible) { (it.totalCost as Money.Known).eur / MEANINGFUL_EUR })
            }
            give(Tag.FEWEST_STOPS, uniqueMin(feasible) { it.stopCount.toDouble() })
            if (tolled && tollFree.isNotEmpty()) {
                tollFree.forEach { give(Tag.NO_TOLL, it) }
                feasible.filter { it.toll is TollInfo.Tolled }.forEach { give(Tag.TOLL, it) }
            }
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

        private const val MEANINGFUL_S = TripComparison.MEANINGFUL_MINUTES * 60.0
        private const val MEANINGFUL_EUR = TripComparison.MEANINGFUL_EUR
    }
}

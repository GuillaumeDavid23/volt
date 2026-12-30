package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.toll.TollEstimate
import fr.hexoria.volt.ev.trip.TripOptionId
import kotlin.math.abs
import kotlin.math.max

/** What a card is for. A route holds every role it earns: one card, never two for the same route. */
enum class Role { RECOMMENDED, FASTEST, CHEAPEST, TOLL_FREE, CHOSEN }

/**
 * One route proposed to the driver.
 *
 * @param headline against the route [against], null when there is nothing to compare it with.
 * @param broken limits of the driver it does not respect: only when no route respects them all.
 */
data class Proposal(
    val route: RouteFigures,
    val roles: Set<Role>,
    val headline: Headline,
    val against: TripOptionId? = null,
    val broken: Set<TripLimits.Kind> = emptySet(),
) {
    val id: TripOptionId get() = route.id
}

/**
 * The answer to « which trip is the best for me »: at most [TripAdvisor.MAX_CARDS] [cards], the recommended one
 * first, and the [others] that are neither the same nor worse on every count.
 *
 * @param withToll the driver avoids tolls and this tolled route saves a lot of time: a separate offer, never a card.
 * @param limitsKept false when no route respects every limit: the cards say what each one breaks.
 * @param costComplete false when a price is missing somewhere: nothing is then called the cheapest.
 */
data class TripAdvice(
    val cards: List<Proposal>,
    val others: List<Proposal> = emptyList(),
    val withToll: Proposal? = null,
    val limitsKept: Boolean = true,
    val costComplete: Boolean = true,
) {
    val recommended: Proposal? get() = cards.firstOrNull { Role.RECOMMENDED in it.roles }

    companion object {
        val NONE = TripAdvice(emptyList())
    }
}

/**
 * Ranks the routes of one request for a [TripStyle] and the [TripLimits] of the driver. Pure: the same routes give the
 * same advice, and nothing is invented when a single route makes sense.
 *
 * The protections of the economic mode of the 6.1 ([fr.hexoria.volt.ev.routing.EconomyChoice]) hold for every style:
 * a recommended route is never much longer, never turns back more, never takes small roads for a few cents. What
 * changes is what counts as a saving: the whole trip, tolls and charges included, not its energy alone.
 */
class TripAdvisor(private val style: TripStyle = TripStyle.SMART, private val limits: TripLimits = TripLimits()) {
    /**
     * @param engineChoice the route the router puts first: the reference of the protections.
     * @param chosen the route the driver picked, always kept on a card.
     */
    fun advise(
        routes: List<RouteFigures>,
        engineChoice: TripOptionId? = null,
        chosen: TripOptionId? = null,
    ): TripAdvice {
        val usable = routes.filter { it.feasible }
        val fastestS = usable.minOfOrNull { it.totalS } ?: return TripAdvice.NONE
        val broken = usable.associate { it.id to limits.brokenBy(it, fastestS) }
        val within = usable.filter { broken.getValue(it.id).isEmpty() }
        // Nothing respects every limit: the ones that break the fewest, and the cards say which.
        val fewest = broken.values.minOf { it.size }
        val allowed = within.ifEmpty { usable.filter { broken.getValue(it.id).size == fewest } }

        val distinct = Shortlist(::perceivedS).keep(allowed, chosen)
        val reference = usable.firstOrNull { it.id == engineChoice } ?: usable.minBy { it.totalS }
        val best = recommend(distinct, reference)
        val fastest = distinct.minBy { it.totalS }
        val cheapest = cheapest(distinct)
        val picks = buildList {
            add(best to Role.RECOMMENDED)
            if (best.totalS - fastest.totalS >= WORTH_S || fastest == best) add(fastest to Role.FASTEST)
            if (cheapest != null && (cheapest == best || saves(cheapest, best))) add(cheapest to Role.CHEAPEST)
            tollFree(distinct, best, cheapest)?.let { add(it to Role.TOLL_FREE) }
            usable.firstOrNull { it.id == chosen }?.let { add(it to Role.CHOSEN) }
        }
        val cards = picks.groupBy({ it.first }, { it.second }).entries
            .map { (route, roles) -> route to roles.toSet() }
            .let(::atMostThree)
        val shown = cards.map { it.first.id }.toSet()
        fun proposal(route: RouteFigures, roles: Set<Role>): Proposal {
            val (headline, against) = headline(route, roles, Picks(best, fastest, cheapest, shown), distinct)
            return Proposal(route, roles, headline, against, broken.getValue(route.id))
        }
        return TripAdvice(
            cards = cards.map { (route, roles) -> proposal(route, roles) },
            others = distinct.filter { it.id !in shown }.sortedBy(::perceivedS).map { proposal(it, emptySet()) },
            withToll = withToll(usable, best),
            limitsKept = within.isNotEmpty(),
            costComplete = distinct.all { it.money.total is Money.Known },
        )
    }

    /**
     * What the trip costs the driver, in seconds: its time, its money at the style's rate, and what the style minds.
     * For ranking only, never shown.
     */
    fun perceivedS(route: RouteFigures): Double {
        val roads = route.roads
        val roadS = if (roads == null) {
            0.0
        } else {
            roads.minorKm * style.secondsPerMinorKm + roads.countryKm * style.secondsPerCountryKm +
                roads.turns * style.secondsPerTurn
        }
        return route.totalS + rankingEur(route) * style.secondsPerEuro + tollDoubtS(route) + roadS +
            route.stopCount * style.secondsPerStop
    }

    /** Euros used to rank: what is known, and litres at a nominal price when the driver gave none (never shown). */
    private fun rankingEur(route: RouteFigures): Double {
        val energy = when (val e = route.money.energyUsed) {
            is Money.Known -> e.eur
            is Money.Unknown -> (route.liters ?: 0.0) * NOMINAL_EUR_PER_LITER
        }
        val toll = when (val t = route.money.toll) {
            is TollEstimate.Partial -> t.knownEur
            else -> (t.money as? Money.Known)?.eur ?: 0.0
        }
        return energy + toll
    }

    /** A toll without a price must bring as much as the engine asks of any toll (volt_route_choice.hpp). */
    private fun tollDoubtS(route: RouteFigures): Double = when {
        route.money.toll.money is Money.Known -> 0.0
        else -> max(TOLL_DOUBT_S, TOLL_DOUBT_SHARE * route.totalS)
    }

    private fun recommend(routes: List<RouteFigures>, reference: RouteFigures): RouteFigures {
        val longestS = style.longestS(routes.minOf { it.totalS })
        val natural = routes.filter { it.id == reference.id || (it.totalS <= longestS && isNatural(it, reference)) }
        return natural.ifEmpty { routes }.minWith(compareBy(::perceivedS).thenBy { it.totalS }.thenBy { it.id.variant })
    }

    /** The protections, against the route of the engine. A route whose roads are unknown never replaces it. */
    private fun isNatural(route: RouteFigures, reference: RouteFigures): Boolean {
        val roads = route.roads
        val its = reference.roads
        if (roads == null || its == null) return roads == null && its == null
        val savedEur = route.money.savedOn(reference.money)?.sureEur ?: 0.0
        val smallKm = its.minorKm + MAX_EXTRA_MINOR_KM + (savedEur * style.kmPerEuro).coerceAtMost(MAX_BOUGHT_MINOR_KM)
        return roads.uTurns <= its.uTurns && roads.minorKm <= smallKm &&
            route.distanceKm <= reference.distanceKm * MAX_DISTANCE_RATIO
    }

    /** Null when a price is missing on any route: the cheapest is then not known. */
    private fun cheapest(routes: List<RouteFigures>): RouteFigures? {
        val fastestS = routes.minOf { it.totalS }
        val priced = routes.filter { it.totalS <= fastestS * LONGEST_CHEAP_RATIO }
        if (priced.any { it.money.total !is Money.Known }) return null
        val lowest = priced.minOf(::eur)
        // One euro less never buys a quarter of an hour of lanes: about as cheap, the best way there.
        val thrifty = TripAdvisor(TripStyle.ECONOMY)
        return priced.filter { eur(it) <= lowest + SAME_PRICE_EUR }.minWith(compareBy(thrifty::perceivedS, ::eur))
    }

    /** Without prices nothing is « the cheapest », but a way without any toll is still worth a card. */
    private fun tollFree(routes: List<RouteFigures>, best: RouteFigures, cheapest: RouteFigures?): RouteFigures? {
        if (cheapest != null || best.tolled != true) return null
        val longestS = routes.minOf { it.totalS } * LONGEST_CHEAP_RATIO
        return routes.filter { it.tolled == false && it.totalS <= longestS }.minByOrNull(::perceivedS)
    }

    private fun eur(route: RouteFigures) = (route.money.total as Money.Known).eur

    private fun saves(route: RouteFigures, other: RouteFigures) = route.money.savedOn(other.money)?.isReal() == true

    /** The recommended route, the driver's, then the others in order. */
    private fun atMostThree(cards: List<Pair<RouteFigures, Set<Role>>>): List<Pair<RouteFigures, Set<Role>>> {
        if (cards.size <= MAX_CARDS) return cards
        val kept = cards.filter { Role.RECOMMENDED in it.second || Role.CHOSEN in it.second }
        return cards.filter { it in kept || it in (cards - kept.toSet()).take(MAX_CARDS - kept.size) }
    }

    private class Picks(
        val best: RouteFigures,
        val fastest: RouteFigures,
        val cheapest: RouteFigures?,
        val shown: Set<TripOptionId>,
    )

    private fun headline(
        route: RouteFigures,
        roles: Set<Role>,
        picks: Picks,
        all: List<RouteFigures>,
    ): Pair<Headline, TripOptionId?> {
        if (route != picks.best) return Headline.of(route, picks.best) to picks.best.id
        val others = all.filter { it != route }
        val rival = when {
            others.isEmpty() -> return Headline.OnlyRoute to null

            Role.FASTEST in roles && Role.CHEAPEST in roles -> return Headline.BestOfAll to null

            // Alone on the sheet: a gain on a route nobody sees says nothing.
            picks.shown.size == 1 ->
                return (if (others.none { saves(it, route) }) Headline.BestOfAll else Headline.OnlyRoute) to null

            Role.FASTEST !in roles -> picks.fastest.takeIf { it != route }

            else -> picks.cheapest?.takeIf { it != route }
        } ?: others.minBy { perceivedS(it) + if (it.id in picks.shown) 0.0 else HIDDEN_S }
        return Headline.of(route, rival) to rival.id
    }

    /** « Without toll » is a constraint: the tolled route is only told apart, and only when it is much faster. */
    private fun withToll(usable: List<RouteFigures>, best: RouteFigures): Proposal? {
        if (!limits.avoidTolls || best.tolled != false) return null
        val others = limits.copy(avoidTolls = false)
        val fastestS = usable.minOf { it.totalS }
        val tolled = usable.filter { it.tolled == true && others.brokenBy(it, fastestS).isEmpty() }
            .minByOrNull { it.totalS } ?: return null
        val gainS = best.totalS - tolled.totalS
        if (gainS < max(TOLL_OFFER_S, best.totalS * TOLL_OFFER_SHARE)) return null
        return Proposal(tolled, emptySet(), Headline.of(tolled, best), best.id, setOf(TripLimits.Kind.TOLLS))
    }

    companion object {
        const val MAX_CARDS = 3

        /** Same limits as [fr.hexoria.volt.ev.routing.EconomyChoice]. */
        const val MAX_DISTANCE_RATIO = 1.25
        const val MAX_EXTRA_MINOR_KM = 0.5

        /** However much is saved, a trip does not become a tour of the villages. */
        const val MAX_BOUGHT_MINOR_KM = 5.0

        /** « The cheapest » is still a way to go there: beyond this it is not proposed at all. */
        const val LONGEST_CHEAP_RATIO = 1.8

        /** Two totals this close are the same price for the « cheapest » card. */
        const val SAME_PRICE_EUR = 1.0

        /** A route on a card is compared before any other. */
        private const val HIDDEN_S = 1e9

        private const val WORTH_S = Headline.WORTH_MINUTES * 60.0
        private const val TOLL_DOUBT_S = 5 * 60.0
        private const val TOLL_DOUBT_SHARE = 0.05
        private const val TOLL_OFFER_S = 15 * 60.0
        private const val TOLL_OFFER_SHARE = 0.15

        /** Mean of the French pump prices, to rank two consumptions only. */
        private const val NOMINAL_EUR_PER_LITER = 1.75
    }
}

/** Drops what a driver would call « the same route » and what another route beats on every count. */
internal class Shortlist(private val perceivedS: (RouteFigures) -> Double) {
    fun keep(routes: List<RouteFigures>, chosen: TripOptionId?): List<RouteFigures> {
        val ranked = routes.sortedWith(compareBy({ it.id != chosen }, { perceivedS(it) }))
        val kept = mutableListOf<RouteFigures>()
        for (r in ranked) {
            if (kept.none { same(it, r) }) kept += r
        }
        return kept.filter { r -> r.id == chosen || kept.none { it !== r && dominates(it, r) } }
            .sortedBy { it.id.variant }
    }

    private fun same(a: RouteFigures, b: RouteFigures): Boolean =
        abs(a.totalS - b.totalS) < SAME_S && a.stopCount == b.stopCount && a.tolled == b.tolled &&
            abs(a.distanceKm - b.distanceKm) < SAME_DISTANCE * max(a.distanceKm, b.distanceKm) &&
            abs(small(a) - small(b)) < 1.0 && sameCost(a, b)

    private fun sameCost(a: RouteFigures, b: RouteFigures): Boolean {
        val x = a.money.total
        val y = b.money.total
        return if (x is Money.Known && y is Money.Known) abs(x.eur - y.eur) < Saving.WORTH_TELLING_EUR else x == y
    }

    /** [a] is at least as good as [b] on every count, and really better on one. */
    private fun dominates(a: RouteFigures, b: RouteFigures): Boolean {
        val x = a.money.total as? Money.Known ?: return false
        val y = b.money.total as? Money.Known ?: return false
        val arrival = (a.option.arrivalSocPercent ?: 0.0) >= (b.option.arrivalSocPercent ?: 0.0) - SAME_PERCENT
        val asGood = a.totalS <= b.totalS && x.eur <= y.eur && a.stopCount <= b.stopCount && arrival &&
            small(a) <= small(b) + 1.0 && (a.tolled == false || b.tolled != false)
        return asGood && (b.totalS - a.totalS >= SAME_S || y.eur - x.eur >= Saving.WORTH_TELLING_EUR)
    }

    private fun small(r: RouteFigures) = r.roads?.minorKm ?: 0.0

    private companion object {
        const val SAME_S = 120.0
        const val SAME_DISTANCE = 0.03
        const val SAME_PERCENT = 3.0
    }
}

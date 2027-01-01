package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.smart.SmartRoutes.route
import fr.hexoria.volt.ev.trip.EnergyStatus
import fr.hexoria.volt.ev.trip.TripOptionId
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the advice always respects, whatever the routes, the way to choose and the limits. */
class TripAdvisorAnyRoutesTest {
    private val random = Random(63)

    private fun <T> Random.maybe(p: Double, value: () -> T): T? = if (nextDouble() < p) value() else null

    private fun someRoute(n: Int): RouteFigures {
        val min = random.nextDouble(20.0, 400.0)
        return route(
            n,
            min,
            energyEur = random.maybe(0.9) { random.nextDouble(1.0, 40.0) },
            toll = random.maybe(0.9) { if (random.nextBoolean()) 0.0 else random.nextDouble(1.0, 60.0) },
            km = min * random.nextDouble(0.8, 1.8),
            minorKm = random.maybe(0.9) { random.nextDouble(0.0, 12.0) },
            uTurns = random.nextInt(0, 2),
            status = if (random.nextDouble() < 0.1) EnergyStatus.Unreachable else EnergyStatus.WithinReserve,
            provenance = if (random.nextBoolean()) Provenance.MANUAL else Provenance.ESTIMATED,
        )
    }

    private fun someLimits() = TripLimits(
        avoidTolls = random.nextDouble() < 0.2,
        maxExtraMin = random.maybe(0.2) { 20 },
        maxTollEur = random.maybe(0.2) { 10.0 },
        maxTotalEur = random.maybe(0.2) { 30.0 },
        maxStops = random.maybe(0.2) { 1 },
        avoidSmallRoads = random.nextDouble() < 0.2,
    )

    @Test
    fun theAdviceAlwaysHolds() = repeat(30_000) {
        val routes = List(random.nextInt(0, 5)) { someRoute(it) }
        val limits = someLimits()
        val style = TripStyle.entries.random(random)
        val chosen = random.maybe(0.3) { TripOptionId(1, random.nextInt(0, 5)) }
        val advice = TripAdvisor(style, limits).advise(routes, TripOptionId(1, 0), chosen)
        val said = "$style $limits $chosen\n${routes.joinToString("\n")}"
        val usable = routes.filter { it.feasible }
        if (usable.isEmpty()) {
            assertTrue(said, advice.cards.isEmpty())
            return@repeat
        }
        val all = advice.cards + advice.others
        assertTrue(said, advice.cards.size in 1..TripAdvisor.MAX_CARDS)
        assertEquals(said, all.size, all.distinctBy { it.id }.size)
        assertEquals(said, 1, advice.cards.count { Role.RECOMMENDED in it.roles })
        assertTrue(said, all.all { it.route.feasible })
        usable.firstOrNull { it.id == chosen }
            ?.let { mine -> assertTrue(said, advice.cards.any { it.id == mine.id && Role.CHOSEN in it.roles }) }
        // Every limit is kept by the recommended route as soon as one route keeps them all.
        val fastestS = usable.minOf { it.totalS }
        val some = usable.any { limits.brokenBy(it, fastestS).isEmpty() }
        assertEquals(said, some, advice.limitsKept)
        assertEquals(said, some, advice.recommended!!.broken.isEmpty())
        all.forEach { honest(said, it, all) }
    }

    private fun euros(r: RouteFigures) = (r.money.total as? Money.Known)?.eur

    /** A saving is told only against a dearer route, a gain of time only against a slower one, with their true gap. */
    private fun honest(said: String, p: Proposal, all: List<Proposal>) {
        val other = p.against?.let { id -> all.firstOrNull { it.id == id }?.route } ?: return
        val mine = euros(p.route)
        val theirs = euros(other)
        val told = when (val h = p.headline) {
            is Headline.SavesBoth -> h.eur
            is Headline.SavesMoney -> h.eur
            else -> null
        }
        if (told != null) assertEquals(said, theirs!! - mine!!, told, 0.02)
        dearer(said, p, other)
        if (p.headline is Headline.SavesTime) assertTrue(said, p.route.totalS < other.totalS)
        if (mine == null || theirs == null) assertFalse(said, p.headline is Headline.SavesMoney)
    }

    /** What it costs more is told with its true gap, and as an estimate as soon as one price is. */
    private fun dearer(said: String, p: Proposal, other: RouteFigures) {
        val (more, estimated) = when (val h = p.headline) {
            is Headline.CostsMore -> h.moreEur to h.estimated
            is Headline.SavesTime -> h.moreEur to h.estimated
            else -> null to false
        }
        if (more == null || more == 0.0) return
        assertEquals(said, euros(p.route)!! - euros(other)!!, more, 0.02)
        val guess = listOf(p.route, other)
            .any { (it.money.energyUsed as? Money.Known)?.provenance == Provenance.ESTIMATED }
        assertEquals(said, guess, estimated)
    }
}

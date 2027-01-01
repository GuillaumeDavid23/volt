package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.smart.SmartRoutes.route
import fr.hexoria.volt.ev.trip.EnergyStatus
import fr.hexoria.volt.ev.trip.TripOptionId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripAdvisorTest {
    private fun advise(
        style: TripStyle,
        vararg routes: RouteFigures,
        limits: TripLimits = TripLimits(),
        chosen: Int? = null,
    ) = TripAdvisor(style, limits).advise(routes.toList(), TripOptionId(1, 0), chosen?.let { TripOptionId(1, it) })

    private fun TripAdvice.best() = recommended?.id?.variant

    @Test
    fun twentyMinutesAreNotLostForFiftyCents() {
        val fast = route(0, 60.0, energyEur = 5.0)
        val slow = route(1, 80.0, energyEur = 4.5)
        TripStyle.entries.forEach { assertEquals("$it", 0, advise(it, fast, slow).best()) }
    }

    @Test
    fun anAvoidedTollCountsAsMoney() {
        // The blind spot of the 6.1 economic mode: only the energy was compared.
        val tolled = route(0, 54.0, energyEur = 7.0, toll = 9.3)
        val free = route(1, 91.0, energyEur = 6.9)
        assertEquals(1, advise(TripStyle.ECONOMY, tolled, free).best())
        assertEquals(0, advise(TripStyle.SMART, tolled, free).best())
        assertEquals(0, advise(TripStyle.FAST, tolled, free).best())
    }

    @Test
    fun everySavingIsToldWithItsTime() {
        val advice = advise(TripStyle.SMART, route(0, 100.0, 5.0, toll = 14.0), route(1, 125.0, 4.0))
        assertEquals(1, advice.best())
        val h = advice.recommended!!.headline as Headline.SavesMoney
        assertEquals(15.0, h.eur, 1e-9)
        assertEquals(25, h.moreMinutes)
        assertTrue(h.avoidsToll)
        val fast = advice.cards.single { Role.FASTEST in it.roles }
        assertEquals(Headline.SavesTime(25, 15.0, false), fast.headline)
    }

    @Test
    fun oneRouteGivesOneCard() {
        val advice = advise(TripStyle.SMART, route(0, 60.0))
        assertEquals(1, advice.cards.size)
        assertEquals(Headline.OnlyRoute, advice.cards.single().headline)
        assertEquals(setOf(Role.RECOMMENDED, Role.FASTEST, Role.CHEAPEST), advice.cards.single().roles)
    }

    @Test
    fun aRouteWorseOnEveryCountIsNotProposed() {
        val advice = advise(TripStyle.SMART, route(0, 60.0, 5.0), route(1, 75.0, 7.0))
        assertEquals(listOf(0), advice.cards.map { it.id.variant })
        assertTrue(advice.others.isEmpty())
    }

    @Test
    fun twinsMakeOneCard() {
        val advice = advise(TripStyle.SMART, route(0, 60.0, 5.0), route(1, 61.0, 4.8, km = 101.0))
        assertEquals(1, advice.cards.size)
    }

    @Test
    fun theDriversRouteStaysWhateverItsRank() {
        val advice = advise(TripStyle.SMART, route(0, 60.0, 5.0), route(1, 75.0, 7.0), chosen = 1)
        val mine = advice.cards.single { Role.CHOSEN in it.roles }
        assertEquals(1, mine.id.variant)
        assertEquals(Headline.CostsMore(15, 2.0), mine.headline)
        assertEquals(0, advice.best())
    }

    @Test
    fun neverMoreThanThreeCards() {
        val routes = arrayOf(
            route(0, 60.0, 5.0, toll = 10.0),
            route(1, 90.0, 5.0, toll = 4.0),
            route(2, 100.0, 5.0),
            route(3, 72.0, 5.0, toll = 7.0),
        )
        for (style in TripStyle.entries) {
            for (chosen in listOf(null, 0, 1, 2, 3)) {
                val advice = advise(style, *routes, chosen = chosen)
                assertTrue(advice.cards.size in 1..3)
                assertEquals(advice.cards.size, advice.cards.map { it.id }.toSet().size)
                if (chosen != null) assertTrue(advice.cards.any { it.id.variant == chosen })
                assertNotNull(advice.recommended)
            }
        }
    }

    @Test
    fun anUnreachableRouteIsNeverRecommended() {
        val advice = advise(
            TripStyle.ECONOMY,
            route(0, 60.0, 9.0),
            route(1, 60.0, 1.0, status = EnergyStatus.Unreachable),
            route(2, 60.0, 1.0, status = EnergyStatus.BelowReserve(8.0, 15.0, false)),
        )
        assertEquals(listOf(0), (advice.cards + advice.others).map { it.id.variant })
        assertTrue(advise(TripStyle.SMART, route(0, 60.0, status = EnergyStatus.Unreachable)).cards.isEmpty())
    }

    @Test
    fun anUnknownTollIsNeverFreeNorTheCheapest() {
        val unknown = route(0, 60.0, 5.0, toll = null)
        val advice = advise(TripStyle.ECONOMY, unknown, route(1, 64.0, 5.0))
        assertEquals(1, advice.best())
        assertFalse(advice.costComplete)
        assertTrue(advice.cards.none { Role.CHEAPEST in it.roles })
        assertTrue(advice.cards.none { it.headline is Headline.SavesMoney || it.headline is Headline.SavesBoth })
        // Said as a time, with a price nobody knows.
        val fast = advice.cards.single { it.id.variant == 0 }
        assertEquals(Headline.SavesTime(4, null, false), fast.headline)
    }

    @Test
    fun withoutAnyPriceTheTollFreeWayIsStillProposed() {
        // Seen on the emulator without a vehicle: three routes on the map, a single one on the sheet.
        val routes = arrayOf(
            route(0, 113.0, null, toll = 12.0, km = 181.0),
            route(1, 175.0, null, km = 175.0),
            route(2, 190.0, null, km = 190.0),
        )
        val advice = advise(TripStyle.SMART, *routes)
        assertEquals(listOf(0, 1), advice.cards.map { it.id.variant })
        assertEquals(setOf(Role.TOLL_FREE), advice.cards[1].roles)
        assertEquals(Headline.AvoidsToll(62), advice.cards[1].headline)
        assertEquals(Headline.SavesTime(62, null, false), advice.cards[0].headline)
        assertEquals(advice.cards[1].id, advice.cards[0].against)
    }

    @Test
    fun aGainIsNeverToldAgainstARouteThatIsNotShown() {
        val advice = advise(TripStyle.SMART, route(0, 113.0, null, toll = 12.0), route(1, 175.0, null, toll = 9.0))
        assertEquals(1, advice.cards.size)
        assertEquals(Headline.BestOfAll, advice.cards.single().headline)
        assertNull(advice.cards.single().against)
        assertFalse(advice.costComplete)
        assertEquals(1, advice.others.size)
    }

    @Test
    fun smallRoadsAreNotTakenForAFewCents() {
        val main = route(0, 60.0, 6.0, minorKm = 1.0)
        val lanes = route(1, 60.0, 5.0, minorKm = 9.0)
        TripStyle.entries.forEach { assertEquals("$it", 0, advise(it, main, lanes).best()) }
        // And never for more than a few kilometres, whatever the saving.
        val tolled = route(0, 60.0, 6.0, toll = 40.0, minorKm = 1.0)
        assertEquals(0, advise(TripStyle.ECONOMY, tolled, lanes.copy(option = lanes.option)).best())
    }

    @Test
    fun aRouteThatTurnsBackOrWandersIsNotRecommended() {
        val usual = route(0, 60.0, 9.0)
        assertEquals(0, advise(TripStyle.ECONOMY, usual, route(1, 62.0, 5.0, uTurns = 1)).best())
        assertEquals(0, advise(TripStyle.ECONOMY, usual, route(1, 62.0, 5.0, km = 130.0)).best())
        assertEquals(0, advise(TripStyle.ECONOMY, usual, route(1, 62.0, 5.0, minorKm = null)).best())
        assertEquals(1, advise(TripStyle.ECONOMY, usual, route(1, 62.0, 5.0)).best())
    }

    @Test
    fun aDoubtfulSavingIsNotPromised() {
        // 20 € of energy at an indicative price against 21: the price may as well be the other way round.
        val a = route(0, 60.0, 21.0, provenance = Provenance.ESTIMATED)
        val b = route(1, 60.0, 20.9, provenance = Provenance.ESTIMATED)
        assertEquals(Headline.Equivalent, Headline.of(b, a))
        val saving = b.money.savedOn(a.money)!!
        assertTrue(saving.estimated)
        assertTrue(saving.doubtEur > 0)
    }

    @Test
    fun withoutTollIsAConstraint() {
        val tolled = route(0, 60.0, 5.0, toll = 10.0)
        val free = route(1, 100.0, 5.0)
        val advice = advise(TripStyle.FAST, tolled, free, limits = TripLimits(avoidTolls = true))
        assertEquals(1, advice.best())
        assertEquals(listOf(1), advice.cards.map { it.id.variant })
        // Told apart, because it saves a lot.
        assertEquals(0, advice.withToll?.id?.variant)
        assertNull(
            advise(
                TripStyle.FAST,
                route(0, 95.0, 5.0, toll = 10.0),
                free,
                limits = TripLimits(avoidTolls = true),
            ).withToll,
        )
        // A route the map knows nothing about may be tolled.
        val doubt = advise(TripStyle.FAST, route(0, 60.0, toll = null), free, limits = TripLimits(avoidTolls = true))
        assertEquals(1, doubt.best())
    }

    @Test
    fun theLimitsOfTheDriverAreKept() {
        val a = route(0, 60.0, 5.0, toll = 10.0)
        val b = route(1, 80.0, 5.0, toll = 3.0)
        val c = route(2, 100.0, 5.0)
        assertEquals(1, advise(TripStyle.FAST, a, b, c, limits = TripLimits(maxTollEur = 5.0)).best())
        assertEquals(1, advise(TripStyle.ECONOMY, a, b, c, limits = TripLimits(maxExtraMin = 25)).best())
        assertEquals(2, advise(TripStyle.FAST, a, b, c, limits = TripLimits(maxTotalEur = 6.0)).best())
        // A toll nobody priced may be over the budget.
        val limits = TripLimits(maxTollEur = 5.0)
        assertEquals(1, advise(TripStyle.FAST, route(0, 60.0, toll = null), b, limits = limits).best())
    }

    @Test
    fun whenNothingFitsTheLimitsItIsSaid() {
        val advice = advise(
            TripStyle.SMART,
            route(0, 60.0, 5.0, toll = 10.0),
            route(1, 100.0, 5.0),
            limits = TripLimits(maxExtraMin = 10, maxTollEur = 5.0),
        )
        assertFalse(advice.limitsKept)
        assertNotNull(advice.recommended)
        assertTrue(advice.cards.all { it.broken.isNotEmpty() })
    }

    @Test
    fun aDearTollMustBringMinutesEvenToTheFastest() {
        assertEquals(1, advise(TripStyle.FAST, route(0, 60.0, 5.0, toll = 9.0), route(1, 62.0, 5.0)).best())
    }

    @Test
    fun withoutFuelPriceTheLitresRankButNothingIsPromised() {
        val a = route(0, 60.0, energyEur = null).copy(liters = 9.0)
        val b = route(1, 63.0, energyEur = null).copy(liters = 6.0)
        val advice = advise(TripStyle.ECONOMY, a, b)
        assertEquals(1, advice.best())
        assertFalse(advice.costComplete)
        assertTrue(advice.cards.none { Role.CHEAPEST in it.roles })
    }

    @Test
    fun theOrderOfTheRoutesChangesNothing() {
        val routes = listOf(route(0, 60.0, 5.0, toll = 10.0), route(1, 90.0, 5.0), route(2, 75.0, 5.0, toll = 4.0))
        val first = TripAdvisor().advise(routes, TripOptionId(1, 0))
        val other = TripAdvisor().advise(routes.reversed(), TripOptionId(1, 0))
        assertEquals(first.cards.map { it.id }.toSet(), other.cards.map { it.id }.toSet())
        assertEquals(first.recommended, other.recommended)
    }
}

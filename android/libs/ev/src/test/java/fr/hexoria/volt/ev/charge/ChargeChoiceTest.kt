package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.StationTariff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Price against time: the trade-offs the multi-criteria charger choice must get right. */
class ChargeChoiceTest {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val planner = EVRoutePlanner(profile, EnergyConsumptionEstimator(profile))
    private val route = (1..280).map { RouteSegment(1.0, 110.0) }

    private fun station(id: String, km: Double, kw: Double = 150.0, detour: Double = 1.0, network: String = id) =
        StationOnRoute(
            ChargingStation(id, id, 0.0, 0.0, kw, setOf(Connector.CCS), network = network, source = "test"),
            km,
            detour,
        )

    private fun plan(
        stations: List<StationOnRoute>,
        prices: Map<String, Double>,
        choice: ChargeChoicePrefs = ChargeChoicePrefs(),
    ): ChargePlan {
        val pricing = ChargePricing(
            tariffOf = { s, _ -> prices[s.id]?.let { StationTariff(eurPerKwh = it, reliable = true) } },
            prefs = choice,
        )
        return planner.plan(route, 75.0, stations, PlannerPreferences(choice = choice, pricing = pricing))
    }

    private fun ChargePlan.ids() = stops.map { it.stationOnRoute.station.id }

    @Test
    fun aFewCentsNeverBuyALongDetour() {
        // 0.05 €/kWh cheaper but 15 km of detour (about 18 min at 50 km/h).
        val plan = plan(
            listOf(station("near", 130.0), station("cheap", 132.0, detour = 15.0)),
            mapOf("near" to 0.50, "cheap" to 0.45),
        )
        assertEquals(listOf("near"), plan.ids())
    }

    @Test
    fun aClearSavingForAFewMinutesWins() {
        // Same place, slower charger (100 vs 150 kW, a few minutes more on an e-208 capped near 100 kW anyway).
        val plan = plan(
            listOf(station("dear", 130.0), station("cheap", 131.0, kw = 100.0)),
            mapOf("dear" to 0.79, "cheap" to 0.39),
        )
        assertEquals(listOf("cheap"), plan.ids())
        assertTrue(plan.chargeCost is Money.Known)
    }

    @Test
    fun fastStrategyIgnoresTheSaving() {
        val stations = listOf(station("fast", 130.0, detour = 0.5), station("cheap", 131.0, kw = 50.0))
        val prices = mapOf("fast" to 0.79, "cheap" to 0.39)
        assertEquals(listOf("fast"), plan(stations, prices, ChargeChoicePrefs(ChargeStrategy.FAST)).ids())
        assertEquals(listOf("cheap"), plan(stations, prices, ChargeChoicePrefs(ChargeStrategy.ECONOMY)).ids())
    }

    @Test
    fun unknownPriceIsNeitherFreeNorExpensive() {
        val stations = listOf(station("unknown", 130.0), station("average", 131.0))
        val plan = plan(stations, mapOf("average" to 0.55))
        assertEquals(1, plan.stops.size)
        val onlyUnknown = plan(listOf(station("unknown", 130.0)), emptyMap())
        assertFalse(onlyUnknown.stops.single().price!!.known)
        assertTrue("an unknown price is never a known total", onlyUnknown.chargeCost is Money.Unknown)
    }

    @Test
    fun subscriptionPriceBeatsThePublicOne() {
        val stations = listOf(station("public", 130.0, network = "A"), station("club", 131.0, network = "B"))
        val prices = mapOf("public" to 0.45, "club" to 0.69)
        assertEquals(listOf("public"), plan(stations, prices).ids())
        val subscribed = ChargeChoicePrefs(subscriptions = mapOf("B" to 0.30))
        assertEquals(listOf("club"), plan(stations, prices, subscribed).ids())
    }

    @Test
    fun avoidedNetworkIsUsedOnlyWhenNothingElseWorks() {
        val avoid = ChargeChoicePrefs(avoidedNetworks = setOf("bad"))
        val both = listOf(station("bad", 130.0), station("ok", 140.0, kw = 50.0))
        assertEquals(listOf("ok"), plan(both, emptyMap(), avoid).ids())
        val alone = plan(listOf(station("bad", 130.0)), emptyMap(), avoid)
        assertTrue(alone.feasible)
        assertEquals(listOf("bad"), alone.ids())
    }

    @Test
    fun priceLimitIsAPreferenceNotAWall() {
        val limit = ChargeChoicePrefs(maxEurPerKwh = 0.50)
        val plan = plan(listOf(station("dear", 130.0)), mapOf("dear" to 0.79), limit)
        assertTrue("the trip stays feasible above the limit", plan.feasible)
        assertEquals(listOf("dear"), plan.ids())
    }

    @Test
    fun excessiveDetourIsAvoidedWhenPossible() {
        val limit = ChargeChoicePrefs(maxDetourMin = 5.0)
        val stations = listOf(station("far", 130.0, kw = 300.0, detour = 8.0), station("close", 135.0, kw = 100.0))
        assertEquals(listOf("close"), plan(stations, emptyMap(), limit).ids())
    }

    @Test
    fun networkNamesAreComparedLoosely() {
        assertEquals(Networks.key("Izivia"), Networks.key("IZIVIA FAST"))
        assertEquals(Networks.key("Power Dot France"), Networks.key("power-dot"))
        assertEquals("", Networks.key(null))
    }

    @Test
    fun rankingGroupsSpellingsAndKeepsTheCommonOne() {
        val stations = listOf("IZIVIA FAST", "Izivia", "Izivia", "Tesla", "Slow").mapIndexed { i, n ->
            station("s$i", 0.0, kw = if (n == "Slow") 22.0 else 150.0, network = n).station
        }
        assertEquals(listOf("Izivia", "Tesla"), Networks.ranking(stations))
    }

    @Test
    fun explainsASavingAgainstTheFastestPlan() {
        val stations = listOf(station("dear", 130.0), station("cheap", 131.0, kw = 50.0))
        val prices = mapOf("dear" to 0.79, "cheap" to 0.39)
        val chosen = plan(stations, prices)
        val fastest = plan(stations, prices, ChargeChoiceExplainer.FASTEST)
        assertEquals(listOf("cheap"), chosen.ids())
        assertEquals(listOf("dear"), fastest.ids())
        val reasons = ChargeChoiceExplainer.explain(chosen, fastest, null, ChargeChoicePrefs())
        val saving = reasons.filterIsInstance<ChoiceReason.Saving>().single()
        assertTrue(saving.eur > 5)
    }

    @Test
    fun explainsAPreferredNetworkLeftAsideAndAPriceOverTheLimit() {
        val prefs = ChargeChoicePrefs(preferredNetworks = setOf("mine"), maxEurPerKwh = 0.5)
        val chosen = plan(listOf(station("other", 130.0)), mapOf("other" to 0.79), prefs)
        val reasons = ChargeChoiceExplainer.explain(chosen, null, null, prefs)
        assertTrue(ChoiceReason.PreferredCosts(null) in reasons)
        assertTrue(ChoiceReason.OverPriceLimit(1) in reasons)
    }
}

package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.charge.ChargePricing
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.StationTariff
import fr.hexoria.volt.ev.nav.NavTripSummary
import fr.hexoria.volt.ev.nav.StopAhead
import fr.hexoria.volt.ev.routing.TollInfo
import kotlin.math.roundToLong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression guard (Guillaume, 18/12): the planner's perceived costs (stop penalty, network and limit preferences,
 * money as time) choose the plan, they never lengthen a shown duration. One charger only, so both plans stop at the
 * same place with the same charge: any penalty leaking into a shown figure makes the two differ.
 */
class PenaltyNeverInEtaTest {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val planner = EVRoutePlanner(profile, EnergyConsumptionEstimator(profile))
    private val route = (1..280).map { RouteSegment(1.0, 110.0) }
    private val stations = listOf(
        StationOnRoute(
            ChargingStation("only", "only", 0.0, 0.0, 150.0, setOf(Connector.CCS), network = "Avoided", source = "t"),
            130.0,
            1.0,
        ),
    )

    private val noPenalty = PlannerPreferences(extraStopPenaltyS = 0.0)

    /** Every perceived cost at once, far heavier than any real figure. */
    private val heavy: PlannerPreferences = run {
        val choice = ChargeChoicePrefs(secondsPerEuro = 600.0, avoidedNetworks = setOf("Avoided"), maxDetourMin = 0.1)
        PlannerPreferences(
            extraStopPenaltyS = 3 * 3600.0,
            choice = choice,
            pricing = ChargePricing(tariffOf = { _, _ ->
                StationTariff(eurPerKwh = 0.79, reliable = true)
            }, prefs = choice),
        )
    }

    private fun plan(prefs: PlannerPreferences): ChargePlan =
        planner.plan(route, 75.0, stations, prefs).also { assertTrue("$it", it.feasible && it.stops.size == 1) }

    private fun option(plan: ChargePlan, variant: Int = 0) =
        TripOption.estimate(TripOptionId(1, variant), true, plan, route, plan.chargeCost, TollInfo.None)

    @Test
    fun thePenaltiesStayInTheObjective() {
        val light = plan(noPenalty)
        val weighed = plan(heavy)
        assertEquals(0.0, light.penaltyS, 0.0)
        // 3 h per stop, 30 min avoided network, 20 min detour over the limit, and the money.
        assertTrue("${weighed.penaltyS}", weighed.penaltyS > 3 * 3600.0 + 50 * 60.0)
        assertEquals(weighed.totalTimeS + weighed.penaltyS, weighed.objectiveS, 1e-6)
        assertEquals(light.driveTimeS, weighed.driveTimeS, 0.0)
        assertEquals(light.chargeTimeS, weighed.chargeTimeS, 0.0)
        assertEquals(light.totalTimeS, weighed.totalTimeS, 0.0)
        assertEquals(weighed.driveTimeS + weighed.stops.single().chargeTimeS, weighed.totalTimeS, 1e-9)
    }

    @Test
    fun noShownFigureContainsAPenalty() {
        val light = option(plan(noPenalty))
        val weighed = option(plan(heavy))
        val now = 1_000_000L
        // Trip sheet: total, arrival, next stop.
        assertEquals(light.totalS, weighed.totalS, 0.0)
        assertEquals(light.times(now), weighed.times(now))
        assertEquals(light.arrivalMs(now), weighed.arrivalMs(now))
        assertEquals(light.nextStopArrivalMs(now), weighed.nextStopArrivalMs(now))
        assertEquals(weighed.driveS + weighed.stops.single().charge.chargeTimeS, weighed.totalS, 1e-9)
        // Guidance, notification and Android Auto read NavTripSummary.
        fun nav(o: TripOption) = NavTripSummary.compute(
            now,
            o.driveS.roundToLong(),
            280.0,
            o.stops.map { StopAhead("only", 130.0, it.charge.arrivalSocPercent, it.charge.chargeTimeS.roundToLong()) },
        )
        assertEquals(nav(light), nav(weighed))
        assertEquals(weighed.times(now).arrivalMs, nav(weighed).times.arrivalMs)
    }

    @Test
    fun fastestAndComparisonsUseRealTime() {
        // A route with the penalised stop against one without stop, 10 min slower in real time: the penalised one is
        // still the fastest, by 10 min, although its objective carries hours of perceived cost.
        val weighed = option(plan(heavy), variant = 0)
        val slower = weighed.copy(
            id = TripOptionId(1, 1),
            active = false,
            driveS = weighed.totalS + 10 * 60.0,
            stops = emptyList(),
        )
        val tags = TripSheet.cards(weighed, listOf(weighed, slower)).associate { it.option.id to it.tag }
        assertEquals(TripSheet.Tag.FASTEST, tags[weighed.id])
        assertEquals(10, TripComparison.of(weighed, slower).minutesSaved)
        assertTrue(weighed.energyCost is Money.Known)
    }
}

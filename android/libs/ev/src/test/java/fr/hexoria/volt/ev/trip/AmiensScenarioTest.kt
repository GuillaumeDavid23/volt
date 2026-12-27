package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rural start → Amiens (Alpha 3 road test, e-208): the plan was made on the 75 km route without stops, the router built
 * a 63 km route through the charger, and the check showed a stop arriving 29 %, leaving 29 %, 0 kWh, 0 €.
 * Synthetic routes of those lengths; the departure level is chosen so the long one needs a charge and the short one
 * does not.
 */
class AmiensScenarioTest {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val estimator = EnergyConsumptionEstimator(profile)
    private val prefs = PlannerPreferences()

    private fun road(km: Int) = (1..km).map { RouteSegment(1.0, 80.0) }
    private fun percent(km: Int) = estimator.routeKwh(road(km)) / profile.usableCapacityKwh * 100
    private val charger =
        StationOnRoute(
            ChargingStation("amiens-sud", "Amiens Sud", 0.0, 0.0, 100.0, setOf(Connector.CCS), source = "t"),
            40.0,
            0.5,
        )

    /** Enough for 63 km with the arrival margin, not for 75 km. */
    private val soc get() = prefs.arrivalMinSocPercent + percent(SHORT_KM) + 0.3

    @Test
    fun theLevelsOfTheScenarioHold() {
        assertTrue(soc - percent(LONG_KM) < prefs.arrivalMinSocPercent)
        assertTrue(soc - percent(SHORT_KM) >= prefs.arrivalMinSocPercent)
    }

    @Test
    fun aStopUselessOnTheRouteThroughItIsRemoved() {
        val plan = EVRoutePlanner(profile, estimator).plan(road(LONG_KM), soc, listOf(charger), prefs)
        assertEquals(1, plan.stops.size)
        val stopKm = listOf(35.0)
        val before = PlanCheck.run(road(SHORT_KM), stopKm, plan.stops, soc, profile, estimator, prefs)
        assertFalse("the bug: a stop that charges nothing", before.legs.first().chargesUsefully)

        val pruned = StopPruning.prune(road(SHORT_KM), stopKm, plan.stops, soc, profile, estimator, prefs, { false })
        assertTrue(pruned.changed)
        assertTrue(pruned.kept.isEmpty())
        assertTrue(pruned.check.feasible && pruned.check.comfortable)
        assertTrue(pruned.check.legs.none { it.stop != null && !it.chargesUsefully })
        val lighter = StopPruning.planWithout(plan, pruned, prefs)
        assertTrue(lighter.stops.isEmpty())
        assertEquals(0.0, lighter.chargeTimeS, 0.0)
    }

    /** The route built through the charger is shorter: what was a real charge is now a point or two of reserve. */
    @Test
    fun aChargeOfAPointOnTheRouteBuiltIsRemovedAndSaid() {
        val start = prefs.arrivalMinSocPercent + percent(SHORT_KM) - 1.5
        val plan = EVRoutePlanner(profile, estimator).plan(road(LONG_KM), start, listOf(charger), prefs)
        assertEquals(1, plan.stops.size)
        fun prune(prefs: PlannerPreferences, start: Double) =
            StopPruning.prune(road(SHORT_KM), listOf(35.0), plan.stops, start, profile, estimator, prefs, { false })
        val pruned = prune(prefs, start)
        assertTrue(pruned.kept.isEmpty())
        val lighter = StopPruning.planWithout(plan, pruned, prefs)
        assertFalse(lighter.topUp!!.kept)
        assertEquals(13.0, lighter.topUp!!.arrivalWithoutPercent, 0.0)
        // The next check keeps it so: the same stop does not come back with raised margins.
        assertEquals(10.0, lighter.relaxedArrivalPercent!!, 0.0)
        val relaxed = prefs.copy(arrivalMinSocPercent = lighter.relaxedArrivalPercent!!)
        assertTrue(
            TripPreparation.holds(
                PlanCheck.run(road(SHORT_KM), emptyList(), emptyList(), start, profile, estimator, relaxed),
            ),
        )

        assertFalse("the driver keeps it", prune(prefs.copy(keepLastTopUp = true), start).changed)
        assertFalse("strict reserve", prune(prefs.copy(strictArrivalReserve = true), start).changed)
        assertFalse("a real shortage", prune(prefs, start - 7.0).changed)
    }

    @Test
    fun theDriversOwnStopIsNeverRemoved() {
        val plan = EVRoutePlanner(profile, estimator).plan(road(LONG_KM), soc, listOf(charger), prefs)
        val pruned = StopPruning.prune(road(SHORT_KM), listOf(35.0), plan.stops, soc, profile, estimator, prefs, {
            true
        })
        assertFalse(pruned.changed)
        assertEquals(plan.stops, pruned.kept)
    }

    @Test
    fun aStopTheRouteNeedsIsKept() {
        // Checked on the route it was planned on, the stop really charges.
        val plan = EVRoutePlanner(profile, estimator).plan(road(LONG_KM), soc, listOf(charger), prefs)
        val km = plan.stops.map { it.stationOnRoute.routeKm }
        val pruned = StopPruning.prune(road(LONG_KM), km, plan.stops, soc, profile, estimator, prefs, { false })
        assertFalse(pruned.changed)
        assertTrue(pruned.check.legs.first().chargesUsefully)
    }

    @Test
    fun aSmallChargeIsKeptWhenTheChargerMarginNeedsIt() {
        val stop = ChargeStop(charger, 0.0, 0.0, 0.0)
        fun prune(prefs: PlannerPreferences): Pruned {
            // 1-2 points short of the reserve at the destination without the stop.
            val start = prefs.arrivalMinSocPercent + percent(LONG_KM) - 1.5
            val km = listOf(40.0)
            val check = PlanCheck.run(road(LONG_KM), km, listOf(stop), start, profile, estimator, prefs)
            assertTrue(check.legs.first().chargedPoints in 0.5..PlanCheck.MIN_USEFUL_POINTS)
            return StopPruning.prune(road(LONG_KM), km, listOf(stop), start, profile, estimator, prefs, { false })
        }
        assertFalse(prune(prefs.copy(arrivalMinSocPercent = prefs.stationMinSocPercent)).changed)
        assertTrue("only for the usual reserve", prune(prefs).changed)
    }

    @Test
    fun aStopForLessThanTheRoundingIsRemoved() {
        // The route check tolerates half a point: a stop adding less than that is not worth five minutes.
        val start = prefs.arrivalMinSocPercent + percent(LONG_KM) - 0.4
        val stop = ChargeStop(charger, 0.0, 0.0, 0.0)
        val pruned = StopPruning.prune(road(LONG_KM), listOf(40.0), listOf(stop), start, profile, estimator, prefs, {
            false
        })
        assertTrue(pruned.kept.isEmpty())
        assertTrue(TripPreparation.holds(pruned.check))
    }

    @Test
    fun theSummaryAndTheComparisonReadTheSameFigures() {
        val plan = EVRoutePlanner(profile, estimator).plan(road(LONG_KM), soc, listOf(charger), prefs)
        val pruned = StopPruning.prune(road(SHORT_KM), listOf(35.0), plan.stops, soc, profile, estimator, prefs, {
            false
        })
        val gen = 7
        val options = TripOptions().apply { reset(gen) }
        val long = TripOption.estimate(
            TripOptionId(gen, 0),
            true,
            plan,
            road(LONG_KM),
            fr.hexoria.volt.ev.cost.Money.ZERO,
            fr.hexoria.volt.ev.routing.TollInfo.None,
        )
        val other = TripOption.estimate(
            TripOptionId(gen, 1),
            false,
            EVRoutePlanner(profile, estimator).plan(road(54), soc, listOf(charger), prefs),
            road(54),
            fr.hexoria.volt.ev.cost.Money.ZERO,
            fr.hexoria.volt.ev.routing.TollInfo.Tolled(20.0),
        )
        assertTrue(options.offer(listOf(long, other)))
        // Router: 63 km in 58 min through the former charger position, no stop left.
        val shown = TripOption.checked(
            TripOptionId(gen, 0),
            pruned.check,
            58 * 60.0,
            63.0,
            fr.hexoria.volt.ev.cost.Money.ZERO,
            fr.hexoria.volt.ev.routing.TollInfo.None,
        )
        assertTrue(options.settle(shown))
        val active = options.active!!
        assertEquals(58 * 60.0, active.totalS, 0.0)
        assertEquals(63.0, active.distanceKm, 0.0)
        assertEquals(0, active.stopCount)
        val c = options.comparisons().single()
        assertEquals(((other.totalS - active.totalS) / 60).let { Math.round(it).toInt() }, c.minutesSaved)
        assertEquals(TripComparison.TollChange.AVOIDS_TOLL, c.toll)
    }

    private companion object {
        const val LONG_KM = 75
        const val SHORT_KM = 63
    }
}

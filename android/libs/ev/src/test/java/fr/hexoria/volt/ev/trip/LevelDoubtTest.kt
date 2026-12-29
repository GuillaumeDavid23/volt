package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.charge.BuiltRouteCheck
import fr.hexoria.volt.ev.energy.EnergyFixtures
import fr.hexoria.volt.ev.energy.EnergyFixtures.E208
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A typed level is within two points: counted once, when a charger is proposed, then never held against the charger
 * the driver accepted. The roads are SYNTHETIC.
 */
class LevelDoubtTest {
    private val estimator = EnergyFixtures.physics()
    private val planner = EVRoutePlanner(E208, estimator)
    private val sure = PlannerPreferences()
    private val typed = sure.startingFrom(BatteryState(50.0, 0, DataOrigin.MANUAL))

    private fun road(km: Int, moreKm: Double = 0.0) =
        listOf(RouteSegment(1.0 + moreKm, 50.0)) + (2..km).map { RouteSegment(1.0, 105.0) }

    private fun stations(km: Int) = (12 until km step 9).map {
        StationOnRoute(
            ChargingStation("$it", "S$it", 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t"),
            it.toDouble(),
            0.5,
        )
    }

    private fun plan(soc: Int, km: Int, prefs: PlannerPreferences) =
        planner.plan(road(km), soc.toDouble(), stations(km), prefs)

    private fun check(plan: ChargePlan, soc: Double, km: Int, moreKm: Double, prefs: PlannerPreferences) =
        PlanCheck.run(
            road(km, moreKm),
            plan.stops.map { it.stationOnRoute.routeKm + moreKm },
            plan.stops,
            soc,
            E208,
            estimator,
            prefs,
        )

    private fun trips(block: (soc: Int, km: Int) -> Unit) {
        for (soc in 25..95 step 5) for (km in listOf(120, 200, 300, 420)) block(soc, km)
    }

    @Test
    fun onlyALevelNobodyMeasuredIsDoubted() {
        assertEquals(2.0, typed.startErrorPercent, 0.0)
        val followed = BatteryState(50.0, 0, DataOrigin.ESTIMATED, uncertaintyPoints = 3.2)
        assertEquals("whole points", 4.0, sure.startingFrom(followed).startErrorPercent, 0.0)
        assertEquals("read from the car: the plan is unchanged", sure, sure.startingFrom(measured))
        assertEquals("no level", sure, typed.startingFrom(null))
    }

    /** 6 % announced within two points may be 4: another charger, unless only that one is within reach. */
    @Test
    fun theDoubtIsCountedInTheProposal() {
        var under = 0
        trips { soc, km ->
            fun prudent(prefs: PlannerPreferences): Double? = plan(soc, km, prefs).takeIf {
                it.feasible && !it.lowFirstLeg && it.stops.isNotEmpty()
            }?.let { check(it, soc.toDouble(), km, 0.0, prefs).legs.first().prudentArrival - 2 }
            prudent(sure)?.let { if (it < PlanCheck.HARD_FLOOR_PERCENT) under++ }
            prudent(typed)?.let { assertTrue("$soc %, $km km: $it", it >= PlanCheck.HARD_FLOOR_PERCENT - 0.6) }
        }
        assertTrue("nothing to refuse without it", under > 0)
    }

    /** Built two kilometres longer, or a point lower: the charger accepted stays. Really lower: the driver is asked. */
    @Test
    fun theChargerAcceptedIsNotRefusedForTheSameDoubt() {
        var asked = 0
        trips { soc, km ->
            val plan = plan(soc, km, typed)
            if (!plan.feasible || plan.lowFirstLeg || plan.stops.isEmpty()) return@trips
            val label = "$soc %, $km km"
            val rest = road(km, 1.0)
            val stops = plan.stops.map {
                it.copy(stationOnRoute = it.stationOnRoute.copy(routeKm = it.stationOnRoute.routeKm + 1))
            }
            fun gap(level: Double) =
                BuiltRouteCheck(E208, estimator, typed).run(rest, stops, level).gap?.takeIf { it.next }
            assertNull(label, gap(soc - 0.5))
            // Taken up after VoltNav was closed: checked as accepted, the doubt is not held against it again.
            val resumed = check(plan, soc - 0.5, km, 1.0, typed.copy(startErrorPercent = 0.0))
            assertTrue(label, resumed.legs.first().prudentArrival >= PlanCheck.HARD_FLOOR_PERCENT)
            if (gap(soc - 8.0) != null) asked++
        }
        assertTrue("a level really lower is told", asked > 0)
    }

    @Test
    fun aDoubtThatGrewIsTold() {
        val soc = 60
        val plan = plan(soc, 300, typed)
        val lowest = check(plan, 60.0, 300, 0.0, typed).legs.first().prudentArrival
        val lost = typed.copy(startErrorPercent = lowest)
        assertNotNull(BuiltRouteCheck(E208, estimator, lost).run(road(300), plan.stops, 60.0).gap)
    }

    /** What the doubt costs the drivers without an adapter; the figures are in ENERGY_CAMPAIGN.md. */
    @Test
    fun fewTripsGainAStop() {
        var all = 0
        var stop = 0
        var longer = 0
        var moved = 0
        for (soc in 20..100) {
            for (km in 60..480 step 20) {
                val a = plan(soc, km, sure)
                val b = plan(soc, km, typed)
                if (!a.feasible) continue
                all++
                assertTrue("$soc %, $km km: no longer possible", b.feasible)
                val minutes = (b.stops.sumOf { it.chargeTimeS } - a.stops.sumOf { it.chargeTimeS }) / 60
                when {
                    b.stops.size > a.stops.size -> stop++
                    minutes > 2 -> longer++
                    a.stops.map { it.stationOnRoute.routeKm } != b.stops.map { it.stationOnRoute.routeKm } -> moved++
                }
            }
        }
        val told = "$all trips: $stop gain a stop, $longer charge over 2 min longer, $moved another charger"
        assertTrue(told, stop * 100 <= all * 3 && longer * 100 <= all * 12)
    }

    private val measured = BatteryState(50.0, 0, DataOrigin.MEASURED)
}

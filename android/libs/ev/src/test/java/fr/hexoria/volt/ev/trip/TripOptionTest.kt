package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.routing.TollInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripOptionTest {
    private fun stop(km: Double, chargeS: Double) = ChargeStop(
        StationOnRoute(ChargingStation("s$km", "s", 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t"), km, 0.0),
        12.0,
        70.0,
        chargeS,
    )

    private val road = (1..300).map { RouteSegment(1.0, 100.0) }
    private val plan = ChargePlan(true, listOf(stop(100.0, 1200.0), stop(200.0, 900.0)), 18.0, 3 * 3600.0, 2100.0)

    private fun option(gen: Int, variant: Int, active: Boolean, p: ChargePlan = plan) =
        TripOption.estimate(TripOptionId(gen, variant), active, p, road, Money.ZERO, TollInfo.None)

    @Test
    fun totalIsDrivingPlusCharging() {
        val o = option(1, 0, true)
        assertEquals(3 * 3600.0, o.driveS, 0.0)
        assertEquals(2100.0, o.chargeS, 0.0)
        assertEquals(o.driveS + o.chargeS, o.totalS, 0.0)
        val t = o.times(1_000L)
        assertEquals(10_800L, t.driveSeconds)
        assertEquals(2_100L, t.chargeSeconds)
        assertEquals(t.driveSeconds + t.chargeSeconds, t.totalSeconds)
        assertEquals(1_000L + t.totalSeconds * 1000, o.arrivalMs(1_000L))
    }

    @Test
    fun nextStopArrivalCountsTheDrivingBeforeIt() {
        val o = option(1, 0, true)
        assertEquals(3600.0, o.stops[0].driveFromStartS, 1.0)
        // The second stop is reached after the first charge.
        assertEquals(7200.0 + 1200.0, o.stops[1].driveFromStartS, 1.0)
        assertEquals(3_600_000.0, o.nextStopArrivalMs(0L)!!.toDouble(), 1000.0)
        assertNull(option(1, 0, true, plan.copy(stops = emptyList())).nextStopArrivalMs(0L))
    }

    @Test
    fun aStaleResultIsDropped() {
        val board = TripOptions()
        board.reset(2)
        assertFalse(board.offer(listOf(option(1, 0, true), option(1, 1, false))))
        assertTrue(board.all.isEmpty())
        assertTrue(board.offer(listOf(option(2, 0, true), option(2, 1, false))))
        board.reset(3)
        assertTrue(board.all.isEmpty())
    }

    @Test
    fun anEstimateNeverOverwritesTheCheckedRoute() {
        val board = TripOptions()
        board.reset(4)
        val check = PlanCheck.run(
            road,
            listOf(100.0),
            listOf(stop(100.0, 0.0)),
            90.0,
            fr.hexoria.volt.ev.VehicleProfile.PEUGEOT_E208_2020,
            fr.hexoria.volt.ev.EnergyConsumptionEstimator(fr.hexoria.volt.ev.VehicleProfile.PEUGEOT_E208_2020),
        )
        val checked = TripOption.checked(TripOptionId(4, 1), check, 11_000.0, 305.0, Money.ZERO, TollInfo.None)
        assertTrue(board.settle(checked))
        assertTrue(board.offer(listOf(option(4, 0, false), option(4, 1, true))))
        assertEquals(checked, board.active)
        assertEquals(11_000.0, board.active!!.driveS, 0.0)
        assertEquals(check.chargeTimeS, board.active!!.chargeS, 1e-9)
        assertFalse(board.settle(checked.copy(id = TripOptionId(3, 1))))
    }

    @Test
    fun checkedStopsAddUpToTheRouterTime() {
        val profile = fr.hexoria.volt.ev.VehicleProfile.PEUGEOT_E208_2020
        val check = PlanCheck.run(
            road,
            listOf(150.0),
            listOf(stop(150.0, 0.0)),
            80.0,
            profile,
            fr.hexoria.volt.ev.EnergyConsumptionEstimator(profile),
        )
        val o = TripOption.checked(TripOptionId(1, 0), check, 12_000.0, 300.0, Money.ZERO, TollInfo.None)
        // Leg times scaled to the router's 12 000 s: half the route before the stop.
        assertEquals(6_000.0, o.stops.single().driveFromStartS, 1.0)
        assertEquals(12_000.0 + check.chargeTimeS, o.totalS, 1e-6)
    }

    @Test
    fun comparisonIsMadeOnTotalsWithCharging() {
        val board = TripOptions()
        board.reset(5)
        val fastDriving = option(5, 1, false, plan.copy(driveTimeS = 2.5 * 3600))
        val check = PlanCheck.run(
            road,
            emptyList(),
            emptyList(),
            95.0,
            fr.hexoria.volt.ev.VehicleProfile.PEUGEOT_E208_2020,
            fr.hexoria.volt.ev.EnergyConsumptionEstimator(fr.hexoria.volt.ev.VehicleProfile.PEUGEOT_E208_2020),
        )
        val shown = TripOption.checked(TripOptionId(5, 0), check, 3 * 3600.0, 300.0, Money.ZERO, TollInfo.None)
        assertTrue(board.comparisons().isEmpty())
        board.offer(listOf(option(5, 0, true), fastDriving))
        assertTrue(board.comparisons().isEmpty()) // shown route not checked yet: no « x min gagnées »
        board.settle(shown)
        val c = board.comparisons().single()
        // Other: 2 h 30 driving + 35 min charging = 3 h 05; shown: 3 h without charging -> 5 min saved, 2 stops fewer.
        assertEquals(5, c.minutesSaved)
        assertEquals(-2, c.extraStops)
        assertTrue(c.timeMatters)
    }

    private val e208 = fr.hexoria.volt.ev.VehicleProfile.PEUGEOT_E208_2020
    private val legacy = fr.hexoria.volt.ev.EnergyConsumptionEstimator(e208)

    /** A checked option of [variant]: [driveS] of driving, one stop at km 30 when [stop], from 40 %. */
    private fun built(gen: Int, variant: Int, driveS: Double, stop: Boolean, eur: Double): TripOption {
        val short = road.take(60)
        val stops = if (stop) listOf(stop(30.0, 0.0)) else emptyList()
        val check = PlanCheck.run(short, stops.map { 30.0 }, stops, 30.0, e208, legacy)
        return TripOption.checked(
            TripOptionId(gen, variant),
            check,
            driveS,
            61.0,
            Money.Known(eur, Provenance.ESTIMATED),
            TollInfo.None,
        )
    }

    @Test
    fun amiens30AnAutomaticChoiceTheBuiltRouteDoesNotKeepIsUndone() {
        val board = TripOptions()
        // Request 1, route 0 shown: built 1 h 04 with a charge. Route 1 estimated 1 h 02 without charge.
        board.reset(1, "amiens 30")
        val noCharge = plan.copy(stops = emptyList(), driveTimeS = 62 * 60.0, chargeTimeS = 0.0)
        board.offer(
            listOf(
                option(1, 0, true),
                option(1, 1, false, noCharge).copy(energyCost = Money.Known(1.11, Provenance.ESTIMATED)),
            ),
        )
        val first = built(1, 0, 57 * 60.0, stop = true, eur = 1.78)
        board.settle(first)
        assertEquals(1, board.preferred()!!.variant)
        // Request 2, route 1 chosen automatically: once built it needs a charge too and takes longer.
        board.reset(2, "amiens 30")
        board.offer(listOf(option(2, 0, false), option(2, 1, true, noCharge)))
        // Route 0 keeps its checked figures, not the planner's estimate.
        assertTrue(board.all.first { it.variant == 0 }.checked)
        val second = built(2, 1, 61 * 60.0, stop = true, eur = 2.47)
        board.settle(second)
        assertEquals(second, board.active)
        assertEquals(1, board.all.count { it.active })
        // The route whose real figures are better is offered again, with its checked figures.
        val back = board.preferred()!!
        assertEquals(0, back.variant)
        assertTrue(back.checked)
        assertEquals(first.totalS, back.totalS, 0.0)
        // Another trip context forgets them.
        board.reset(3, "amiens 50")
        board.offer(listOf(option(3, 0, true), option(3, 1, false)))
        assertFalse(board.all.any { it.checked })
    }

    @Test
    fun aLateEstimateNeverMakesTwoShownRoutes() {
        val board = TripOptions()
        board.reset(7)
        board.settle(built(7, 1, 3600.0, stop = false, eur = 1.0))
        // The router's flags say route 0 is active: the checked route stays the only shown one.
        board.offer(listOf(option(7, 0, true), option(7, 1, false)))
        assertEquals(1, board.all.count { it.active })
        assertEquals(1, board.active!!.variant)
    }

    @Test
    fun anElectricTripLeavesATollDetourThatSavesThreeMinutes() {
        // Amiens -> Arras: 102 km by the A29 and the A1 in 70 min 12, against 63 km on the D929 in 72 min 50.
        val board = TripOptions()
        board.reset(7, "amiens arras")
        val direct = plan.copy(stops = emptyList(), driveTimeS = 4370.0, chargeTimeS = 0.0)
        board.offer(
            listOf(
                option(7, 0, true).copy(toll = TollInfo.Tolled(88.0)),
                option(7, 1, false, direct).copy(energyCost = Money.Known(1.0, Provenance.ESTIMATED)),
            ),
        )
        board.settle(built(7, 0, 4212.0, stop = false, eur = 1.6).copy(toll = TollInfo.Tolled(88.0)))
        assertEquals(1, board.preferred()?.variant)
    }
}

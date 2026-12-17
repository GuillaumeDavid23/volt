package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.cost.Money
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
}

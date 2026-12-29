package fr.hexoria.volt.ev.energy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** SYNTHETIC drives: the predicted energy left falls with distance, the SoC falls faster or slower. */
class InTripEnergyTest {
    private val perPoint = EnergyFixtures.E208_KWH_PER_POINT_SOH

    @Test
    fun anEstimatedLevelCannotProveSavingsOnTheRoadAhead() {
        val trip = InTripEnergy(reservePercent = 15.0)
        trip.measured = false
        trip.observe(90.0, 37.0, 0.46, 1.0)
        val seen = trip.observe(89.0, 35.0, 0.46, 1.0)!!
        assertEquals(1.0, seen.ratio, 0.00001)
        assertTrue(seen.belowReserve)
    }

    /**
     * Rural start → next town: 2.5 kWh predicted for the trip, the car really uses 2.9 kWh (7 points from 37 %).
     * Readings every 10 % of the way, SoC in whole percent as the car gives it.
     */
    @Test
    fun aCarUsingMoreThanPredictedLowersTheArrivalAsItDrives() {
        val trip = InTripEnergy(reservePercent = 15.0)
        var last: InTripEstimate? = null
        for (i in 0..9) {
            val remaining = 2.5 * (1 - i / 10.0)
            val soc = kotlin.math.round(37.0 - 2.9 * i / 10.0 / perPoint)
            last = trip.observe(soc, remaining, perPoint, 0.0)
        }
        val e = last!!
        assertTrue("ratio ${e.ratio}", e.ratio > 1.0)
        // Without correction: 31 - 0.25 / 0.42 ≈ 30.4; the correction lowers it.
        assertTrue(e.centralArrivalSocPercent < 31.0 - 0.25 / perPoint)
        assertTrue(e.prudentArrivalSocPercent < e.centralArrivalSocPercent)
        assertFalse(e.fromMeter)
    }

    @Test
    fun oneRoundedPointEarlyOnMovesLittle() {
        val trip = InTripEnergy(reservePercent = 15.0)
        trip.observe(60.0, 10.0, perPoint, 0.0)
        // 0.3 kWh predicted, the SoC display dropped by 2 points (0.84 kWh): mostly rounding.
        val e = trip.observe(58.0, 9.7, perPoint, 0.0)!!
        assertTrue("ratio ${e.ratio}", e.ratio < 1.4)
    }

    @Test
    fun aNewRouteKeepsWhatWasLearnedAndAChargeStartsOver() {
        val trip = InTripEnergy(reservePercent = 15.0)
        trip.observe(80.0, 10.0, perPoint, 0.0)
        // 5 kWh predicted, 15.5 points (6.5 kWh) really used.
        val before = trip.observe(64.5, 5.0, perPoint, 0.0)!!
        assertTrue(before.ratio > 1.1)
        // Rerouted: more energy left than before; the ratio learned so far is kept.
        val rerouted = trip.observe(64.0, 6.0, perPoint, 0.0)!!
        assertEquals(before.ratio, rerouted.ratio, 0.05)
        // Charged: the SoC jumps up, a new window starts from it; no observed energy is negative.
        val charged = trip.observe(90.0, 6.0, perPoint, 0.0)!!
        assertTrue(charged.observedKwh >= 0)
    }

    @Test
    fun theMeterIsPreferredWhenItCoversTheTrip() {
        var net = 0.0
        val trip = InTripEnergy(reservePercent = 15.0, meter = { ObservedEnergy(net, 0.95) })
        trip.observe(50.0, 4.0, perPoint, 0.0)
        net = 1.2
        val e = trip.observe(49.0, 3.0, perPoint, 0.0)!!
        assertTrue(e.fromMeter)
        assertEquals(1.2, e.observedKwh, 1e-9)
        assertTrue(e.ratio > 1.0)
        // A meter with gaps is not used.
        val gappy = InTripEnergy(reservePercent = 15.0, meter = { ObservedEnergy(1.0, 0.5) })
        gappy.observe(50.0, 4.0, perPoint, 0.0)
        assertFalse(gappy.observe(49.0, 3.0, perPoint, 0.0)!!.fromMeter)
    }

    @Test
    fun aPrudentArrivalUnderTheReserveRaisesTheFlagWhileTheCentralOneStaysAbove() {
        val trip = InTripEnergy(reservePercent = 15.0)
        val e = trip.observe(23.0, 3.2, perPoint, 2.0)!!
        assertTrue(e.centralArrivalSocPercent > 15.0)
        assertTrue(e.belowReserve)
    }

    /**
     * Destination changed to a closer one: the energy left drops at once. Without a new window those kWh would count
     * as driven and the ratio would collapse; the trip is compared on the portion driven on each route only.
     */
    @Test
    fun aCloserDestinationIsNotMistakenForDriving() {
        val trip = InTripEnergy(reservePercent = 15.0)
        trip.observe(80.0, 10.0, perPoint, 0.0)
        val before = trip.observe(76.0, 8.3, perPoint, 0.0)!! // 1.7 kWh predicted, 4 points (1.68 kWh) used
        val after = trip.observe(76.0, 3.0, perPoint, 0.0)!! // new destination: 3 kWh left
        assertEquals(before.predictedKwh, after.predictedKwh, 1e-9)
        assertEquals(before.ratio, after.ratio, 1e-9)
        val later = trip.observe(74.0, 2.2, perPoint, 0.0)!!
        assertEquals(before.predictedKwh + 0.8, later.predictedKwh, 1e-9)
    }

    @Test
    fun anAnnouncedRouteChangeClosesTheWindowEvenWhenTheEnergyLeftLooksPlausible() {
        val trip = InTripEnergy(reservePercent = 15.0)
        trip.observe(80.0, 10.0, perPoint, 0.0)
        val before = trip.observe(76.0, 8.3, perPoint, 0.0)!!
        trip.routeChanged()
        // 1 kWh less on the new route: within what driving could explain, only the announcement tells.
        val after = trip.observe(76.0, 7.3, perPoint, 0.0)!!
        assertEquals(before.predictedKwh, after.predictedKwh, 1e-9)
    }

    /**
     * 4.5.3: an OBD2 level read to the hundredth is the evidence, not a meter sampled every 20 s. With the level, the
     * arrival in points hardly depends on the capacity used to convert: only the unexplained share keeps it, so two
     * capacities 15 % apart land within a fifth of a point.
     */
    @Test
    fun aFineMeasuredLevelIsPreferredAndTheCapacityCancelsOut() {
        fun drive(kwhPerPoint: Double): InTripEstimate {
            val trip = InTripEnergy(reservePercent = 15.0, meter = { ObservedEnergy(2.0, 1.0, 0.05) })
            var e: InTripEstimate? = null
            for (i in 0..60) {
                // 4 kWh predicted for the stretch; the car uses 30 % more, read in steps under a fifth of a point.
                val soc = 70.0 - 1.3 * 4.0 * i / 60.0 / 0.463
                e = trip.observe(soc, 4.0 * (1 - i / 60.0) + 2.0, kwhPerPoint, 0.0)
            }
            return e!!
        }
        val a = drive(0.463)
        val b = drive(0.463 * 0.85)
        assertFalse(a.fromMeter)
        assertEquals(a.centralArrivalSocPercent, b.centralArrivalSocPercent, 0.2)
        assertTrue("ratio ${a.ratio}", a.ratio > 1.2)
    }

    @Test
    fun aCoarselySampledMeterIsNotUsed() {
        // Whole-point levels; a meter whose own uncertainty is 15 % of what it counted (20 s sampling) is left out.
        var net = 0.0
        val coarse = InTripEnergy(reservePercent = 15.0, meter = { ObservedEnergy(net, 1.0, net * 0.15) })
        coarse.observe(50.0, 4.0, perPoint, 0.0)
        net = 1.2
        assertFalse(coarse.observe(49.0, 3.0, perPoint, 0.0)!!.fromMeter)
        val fine = InTripEnergy(reservePercent = 15.0, meter = { ObservedEnergy(net, 1.0, 0.02) })
        net = 0.0
        fine.observe(50.0, 4.0, perPoint, 0.0)
        net = 1.2
        assertTrue(fine.observe(49.0, 3.0, perPoint, 0.0)!!.fromMeter)
    }

    /**
     * Campaign of 28/12: 15 km at 90 km/h below the prediction, then a motorway above it. The prudent arrival, the one
     * that warns, was up to 6 points above what the car reached.
     */
    @Test
    fun aSlowStartDoesNotMakeTheMotorwaySure() {
        val trip = InTripEnergy(reservePercent = 15.0)
        var level = 90.0
        fun drive(from: DoubleArray, to: DoubleArray, used: Double): List<InTripEstimate> {
            val start = level
            return (1..100).map { i ->
                val left = DoubleArray(4) { from[it] + (to[it] - from[it]) * i / 100 }
                level = start - used * i / 100 / 0.46
                trip.observe(level, left.sum(), 0.46, 0.0, left)!!
            }
        }
        val slow = doubleArrayOf(0.0, 0.0, 2.7, 33.0)
        val motorway = doubleArrayOf(0.0, 0.0, 0.0, 33.0)
        // 14 % less than predicted, then 5 % more to the end.
        val seen = drive(slow, motorway, 2.7 * 0.86) + drive(motorway, DoubleArray(4), 33.0 * 1.05)
        val reached = level
        val highest = seen.drop(50).maxOf { it.prudentArrivalSocPercent } - reached
        assertTrue("$highest", highest < 1.0)
        assertTrue("sure at the end", seen[180].let { it.centralArrivalSocPercent - it.prudentArrivalSocPercent } < 1.0)
    }

    /** A frugal village start says little about the motorway ahead, and more about more villages. */
    @Test
    fun aBiasSeenOnOneKindOfRoadIsOnlyPartlyExtendedToAnother() {
        fun ratio(ahead: DoubleArray, rest: DoubleArray): Double {
            val trip = InTripEnergy(reservePercent = 15.0)
            var e: InTripEstimate? = null
            for (i in 0..60) {
                val left = 3.0 * (1 - i / 60.0)
                val bands = DoubleArray(4) { ahead[it] * left + rest[it] * 5.0 }
                e = trip.observe(70.0 - 0.7 * 3.0 * i / 60.0 / 0.463, left + 5.0, 0.463, 0.0, bands)
            }
            return e!!.ratio
        }
        val town = doubleArrayOf(1.0, 0.0, 0.0, 0.0)
        val same = ratio(town, town)
        val other = ratio(town, doubleArrayOf(0.0, 0.0, 0.0, 1.0))
        assertTrue("same $same other $other", same < other && other < 1.0)
    }

    /**
     * What the gauge hides early is taken off the arrival instead of lifting it. A level that stands still for good
     * (0.2 point for 0.6 kWh) still says something: at the ratio seen it would promise 13 points more.
     */
    @Test
    fun aGaugeThatStandsStillAtTheStartDoesNotPromiseMore() {
        val trip = InTripEnergy(reservePercent = 15.0)
        val first = trip.observe(60.0, 8.0, 0.463, 0.0)!!.centralArrivalSocPercent
        var last = first
        for (i in 1..20) last = trip.observe(60.0 - 0.01 * i, 8.0 - 0.03 * i, 0.463, 0.0)!!.centralArrivalSocPercent
        assertTrue("$first -> $last", last - first < 2.0)
    }

    /** The first kilometres cost a third more: the arrival falls by more than what is already burnt, never less. */
    @Test
    fun anUnknownGaugeNeverHidesARealLoss() {
        fun arrival(gauge: GaugeBehaviour): Double {
            val trip = InTripEnergy(reservePercent = 15.0).also { it.gauge = gauge }
            var e: InTripEstimate? = null
            for (i in 0..30) e = trip.observe(60.0 - 1.3 * 0.05 * i / 0.463, 6.0 - 0.05 * i, 0.463, 0.0)
            return e!!.centralArrivalSocPercent
        }
        val burnt = 60.0 - (6.0 + 0.3 * 1.5) / 0.463
        assertTrue(arrival(GaugeBehaviour()) < burnt - 0.5)
        // The same drop on a car whose level is known to fall too fast at first says less.
        val early = GaugeBehaviour(List(GaugeBehaviour.MAX_TRIPS) { GaugeTrip(-2.0, 0.463, 0.1, 10.0) })
        assertTrue(arrival(early) > arrival(GaugeBehaviour()) + 0.5)
    }
}

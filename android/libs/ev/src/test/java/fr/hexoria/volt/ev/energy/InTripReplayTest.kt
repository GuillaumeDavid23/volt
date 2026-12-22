package fr.hexoria.volt.ev.energy

import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Replays of five REAL trips of one e-208 (OBD2 level every 10 s, 8 to 30 km, battery at 8 to 20 °C), reduced to the
 * energy the model still expected, the level read and the energy counted by voltage × current: no place, no date.
 * They guard the in-trip correction, whatever trip it is; no constant of [InTripEnergy] was fitted on one of them.
 */
class InTripReplayTest {
    private class Row(val s: Double, val remaining: Double, val level: Double, val newRoute: Boolean, val shown: Double)

    private class Outcome(val meanError: Double, val highest: Double, val lowest: Double, val largestStep: Double)

    private fun rows(name: String): List<Row> =
        checkNotNull(javaClass.getResource("/energy-replay/trip-$name.csv")).readText().trim().lines().drop(1).map {
            val c = it.split(",")
            Row(c[0].toDouble(), c[1].toDouble(), c[2].toDouble(), c[4] == "1", c[5].toDouble())
        }

    /** Level at the destination: the last one read, less what was left to drive (under 1 point, or b's 3 km). */
    private fun arrival(rows: List<Row>) = rows.last().let { it.level - it.remaining / KWH_PER_POINT }

    private fun replay(rows: List<Row>): List<Double> {
        val trip = InTripEnergy(reservePercent = 15.0)
        return rows.map {
            if (it.newRoute) trip.routeChanged()
            trip.observe(it.level, it.remaining, KWH_PER_POINT, 0.0)!!.centralArrivalSocPercent
        }
    }

    private fun outcome(shown: List<Double>, truth: Double) = Outcome(
        shown.sumOf { abs(it - truth) } / shown.size,
        shown.max() - truth,
        shown.min() - truth,
        shown.zipWithNext { a, b -> abs(b - a) }.max(),
    )

    private fun before(name: String) = rows(name).let { r -> outcome(r.map { it.shown }, arrival(r)) }

    private fun after(name: String) = rows(name).let { r -> outcome(replay(r), arrival(r)) }

    /** Trip d: the arrival climbed from 41 to 44 % in the first 4 km, then came back to the 41 % really reached. */
    @Test
    fun aSlowGaugeAtTheStartNoLongerLiftsTheArrival() {
        val before = before("d")
        val after = after("d")
        assertTrue("before ${before.highest}", before.highest > 3.0)
        assertTrue("after ${after.highest}", after.highest < 1.2)
        assertTrue("mean ${after.meanError}", after.meanError < before.meanError)
    }

    @Test
    fun noRealTripIsMoreOptimisticThanBefore() {
        TRIPS.forEach {
            val before = before(it)
            val after = after(it)
            assertTrue("$it ${after.highest} / ${before.highest}", after.highest <= before.highest + 0.05)
        }
    }

    /** Between two readings 15 s apart on the same route the arrival moves by a point at most. */
    @Test
    fun theArrivalMovesSmoothlyOnRealTrips() {
        TRIPS.forEach { name ->
            val rows = rows(name)
            val shown = replay(rows)
            for (i in 1 until rows.size) {
                // A new route is allowed to change the arrival: another distance, other roads.
                if (rows[i].newRoute || rows[i - 1].newRoute) continue
                val step = abs(shown[i] - shown[i - 1])
                val routeStep = abs(rows[i].remaining - rows[i - 1].remaining) > InTripEnergy.NEW_ROUTE_KWH
                assertTrue("$name at ${rows[i].s} s: $step", routeStep || step < 1.0)
            }
        }
    }

    /** Trip c really used 40 % more than predicted: the correction must still see it well before the end. */
    @Test
    fun aRealOverConsumptionIsStillCaughtEarly() {
        val rows = rows("c")
        val shown = replay(rows)
        val truth = arrival(rows)
        val initial = shown.first() - truth
        val third = rows.indexOfFirst { it.remaining < rows.first().remaining * 2 / 3 }
        assertTrue("start $initial, then ${shown[third] - truth}", shown[third] - truth < initial * 0.6)
    }

    private companion object {
        const val KWH_PER_POINT = 0.463
        val TRIPS = listOf("a", "b", "c", "d", "e")
    }
}

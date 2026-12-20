package fr.hexoria.volt.ev.energy

import kotlin.math.abs
import kotlin.math.floor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SYNTHETIC: a Kona-like level read in half points once a second. Before 4.5.3 the drop was counted from the window
 * start, which falls anywhere inside a step: the arrival jumped by up to 2 points at each step (and up to 7 at the
 * simulator, 20/12). Counted between level changes, it moves by less than the shown point.
 */
class InTripQuantizedTest {
    private val kwhPerPoint = 0.48
    private val tripKwh = 8.0

    private fun drive(realShare: Double): List<Double> {
        val trip = InTripEnergy(reservePercent = 15.0)
        val centrals = mutableListOf<Double>()
        val n = 1800 // 30 min
        for (i in 0..n) {
            val predictedUsed = tripKwh * i / n
            val trueSoc = 70.0 - predictedUsed * realShare / kwhPerPoint
            val soc = floor(trueSoc * 2) / 2
            trip.observe(soc, tripKwh - predictedUsed, kwhPerPoint, 0.5)?.let {
                centrals += it.centralArrivalSocPercent
            }
        }
        return centrals
    }

    @Test
    fun halfPointLevelsDoNotMakeTheArrivalSawtooth() {
        val truth = 70.0 - tripKwh / kwhPerPoint
        val centrals = drive(1.0).drop(60)
        assertTrue(centrals.all { abs(it - truth) < 0.6 })
        assertTrue(centrals.zipWithNext { a, b -> abs(b - a) }.all { it < SteadyArrival.DEADBAND_POINTS })
    }

    @Test
    fun aRealOverConsumptionIsStillLearned() {
        val truth = 70.0 - tripKwh * 1.3 / kwhPerPoint
        assertEquals(truth, drive(1.3).last(), 0.6)
        // Halfway, most of the gap is already seen.
        val half = drive(1.3)[900]
        assertTrue("half $half", half < 70.0 - tripKwh * 1.15 / kwhPerPoint)
    }
}

package fr.hexoria.volt.ev.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * D865 (available energy) against the battery level: what the line through the pairs implies. Only the first pair is
 * real (13.52 kWh at 37.57 %, 17/12/2026); the three-level cases are hypotheses the road tests will decide between.
 */
class EnergyCheckFitTest {
    private val usable = 46.3 // e-208 2020, ev-database
    private val check = EnergyCheck("fp", "AA")

    @Test
    fun oneRealPairGivesOnlyTheProportionalRatio() {
        val fit = check.with(37.57, 13.52).fit()!!
        assertEquals(35.99, fit.ratioFullKwh!!, 0.01)
        assertNull(fit.slopeKwhPerPoint)
        assertEquals(EnergyCheck.Interpretation.SINGLE_LEVEL, fit.interpretation(usable))
        assertEquals(EnergyCheck.Result.COLLECTING, check.with(37.57, 13.52).evaluate(usable))
    }

    @Test
    fun hypothesisBottomReserveOnTheSohCapacity() {
        // 46.3 × 0.9056 = 41.93 kWh over 100 points, zero at 5.3 %: passes through the real pair.
        val a = 46.3 * 0.9056 / 100
        val zero = 37.57 - 13.52 / a
        fun e(soc: Double) = a * (soc - zero)
        val c = check.with(37.57, 13.52).with(60.0, e(60.0)).with(80.0, e(80.0))
        val fit = c.fit()!!
        assertEquals(41.93, fit.pointsToFullKwh!!, 0.01)
        assertEquals(5.33, fit.zeroEnergySocPercent!!, 0.05)
        assertEquals(EnergyCheck.Interpretation.BOTTOM_RESERVE_EXCLUDED, fit.interpretation(usable))
        assertEquals(EnergyCheck.Result.COLLECTING, c.evaluate(usable))
        assertEquals(EnergyCheck.Result.VALIDATED, c.evaluate(usable, 41.93))
    }

    @Test
    fun hypothesisProportionalOnASmallerBasis() {
        // Proportional with 35.99 kWh at 100 %: another capacity basis (or a cold derating) than 46.3 × SoH.
        val c = check.with(37.57, 13.52).with(60.0, 0.3599 * 60).with(80.0, 0.3599 * 80)
        val fit = c.fit()!!
        assertEquals(35.99, fit.pointsToFullKwh!!, 0.01)
        assertEquals(EnergyCheck.Interpretation.PROPORTIONAL, fit.interpretation(usable))
        // Validated only if voltage × current agrees; the field measurement of 19/12 (45.8 kWh) rules it out.
        assertEquals(EnergyCheck.Result.VALIDATED, c.evaluate(usable, 35.99))
        assertEquals(EnergyCheck.Result.INCONSISTENT, c.evaluate(usable, 45.8))
    }

    @Test
    fun theLineIsShownBeforeTheCheckConcludes() {
        val c = check.with(37.57, 13.52).with(45.0, 16.2)
        val fit = c.fit()!!
        assertEquals(EnergyCheck.Interpretation.TOO_CLOSE, fit.interpretation(usable))
        assertEquals(EnergyCheck.Result.COLLECTING, c.evaluate(usable))
    }
}

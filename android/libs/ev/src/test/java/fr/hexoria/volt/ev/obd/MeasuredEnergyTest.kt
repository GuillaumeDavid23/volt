package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.DataOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeasuredEnergyTest {
    private fun r(signal: Signal, atMs: Long, value: Double, origin: DataOrigin = DataOrigin.MEASURED) =
        ObdReading(signal, value, atMs, PidConfidence.SINGLE_SOURCE, origin, "test")

    /** e-CMP cadence: voltage then current 40 ms later, every [periodMs]. */
    @Suppress("LongParameterList") // Test helper, every argument named at the call sites.
    private fun feed(
        m: MeasuredEnergyIntegrator,
        fromMs: Long,
        count: Int,
        periodMs: Long,
        volts: Double,
        amps: (Int) -> Double,
    ) {
        repeat(count) { k ->
            val t = fromMs + k * periodMs
            m.onReading(r(Signal.PACK_VOLTAGE, t, volts))
            m.onReading(r(Signal.PACK_CURRENT, t + 40, amps(k)))
        }
    }

    @Test
    fun constantPowerIntegratesExactly() {
        val m = MeasuredEnergyIntegrator(CurrentSign.DISCHARGE_POSITIVE)
        // 400 V × 25 A = 10 kW for 30 min (91 samples 20 s apart).
        feed(m, 0, 91, 20_000, 400.0, { 25.0 })
        val meter = m.meter()!!
        assertEquals(5.0, meter.usedKwh, 1e-9)
        assertEquals(0.0, meter.regenKwh, 1e-9)
        assertEquals(1800.0, meter.coveredS, 1e-9)
        assertEquals(0.0, meter.gapS, 1e-9)
        assertEquals(91, m.samples)
    }

    @Test
    fun theSamplingUncertaintyShrinksWithTheCadenceAndIsReset() {
        // Same 10 min of town driving (power swinging between 30 kW and -10 kW every 6 s), sampled every 20 s or 2 s.
        fun amps(tMs: Long) = if ((tMs / 6_000) % 2 == 0L) 75.0 else -25.0
        fun sigma(periodMs: Long): Double {
            val m = MeasuredEnergyIntegrator(CurrentSign.DISCHARGE_POSITIVE)
            val n = (600_000 / periodMs).toInt() + 1
            feed(m, 0, n, periodMs, 400.0) { k -> amps(k * periodMs) }
            return m.meter()!!.sigmaKwh
        }
        val coarse = sigma(20_000)
        val fine = sigma(2_000)
        assertTrue("20 s $coarse vs 2 s $fine", fine < coarse / 2)
        val constant = MeasuredEnergyIntegrator(CurrentSign.DISCHARGE_POSITIVE)
        feed(constant, 0, 31, 20_000, 400.0, { 25.0 })
        assertEquals(0.0, constant.meter()!!.sigmaKwh, 1e-12)
        val m = MeasuredEnergyIntegrator(CurrentSign.DISCHARGE_POSITIVE)
        feed(m, 0, 31, 20_000, 400.0) { k -> amps(k * 20_000L) }
        m.reset()
        feed(m, 0, 2, 20_000, 400.0, { 25.0 })
        assertEquals(0.0, m.meter()!!.sigmaKwh, 1e-12)
    }

    @Test
    fun voltageAndCurrentTooFarApartMakeNoPower() {
        val m = MeasuredEnergyIntegrator(CurrentSign.DISCHARGE_POSITIVE)
        m.onReading(r(Signal.PACK_VOLTAGE, 0, 400.0))
        assertNull(m.onReading(r(Signal.PACK_CURRENT, MeasuredEnergyIntegrator.MAX_SKEW_MS + 1, 10.0)))
        assertNotNull(m.onReading(r(Signal.PACK_VOLTAGE, MeasuredEnergyIntegrator.MAX_SKEW_MS + 500, 400.0)))
        // Each reading pairs once: the same current is not reused with the next voltage.
        assertNull(m.onReading(r(Signal.PACK_VOLTAGE, MeasuredEnergyIntegrator.MAX_SKEW_MS + 900, 400.0)))
    }

    @Test
    fun gapsAreCountedNeverExtrapolated() {
        val m = MeasuredEnergyIntegrator(CurrentSign.DISCHARGE_POSITIVE)
        feed(m, 0, 4, 20_000, 400.0, { 25.0 }) // 60 s covered
        feed(m, 60_000 + 120_000, 4, 20_000, 400.0, { 25.0 }) // 2 min hole, then 60 s
        val meter = m.meter()!!
        assertEquals(120.0, meter.coveredS, 1e-9)
        assertEquals(120.0, meter.gapS, 1e-9)
        assertEquals(10.0 * 120 / 3600, meter.usedKwh, 1e-9)
        assertEquals(0.5, meter.coverage, 1e-9)
    }

    @Test
    fun aLinkLossClosesTheSegmentEvenForAShortHole() {
        val m = MeasuredEnergyIntegrator(CurrentSign.DISCHARGE_POSITIVE)
        feed(m, 0, 2, 20_000, 400.0, { 25.0 })
        m.interrupt(25_000)
        feed(m, 40_000, 2, 20_000, 400.0, { 25.0 })
        val meter = m.meter()!!
        assertEquals(40.0, meter.coveredS, 1e-9)
        assertEquals(20.0, meter.gapS, 1e-9)
    }

    @Test
    fun polarityChangeIsSplitAtZero() {
        val m = MeasuredEnergyIntegrator(CurrentSign.DISCHARGE_POSITIVE)
        m.onReading(r(Signal.PACK_VOLTAGE, 0, 400.0))
        m.onReading(r(Signal.PACK_CURRENT, 0, 25.0)) // +10 kW
        m.onReading(r(Signal.PACK_VOLTAGE, 20_000, 400.0))
        m.onReading(r(Signal.PACK_CURRENT, 20_000, -25.0)) // -10 kW: crossing at 10 s
        val meter = m.meter()!!
        assertEquals(10.0 * 5 / 3600, meter.usedKwh, 1e-9)
        assertEquals(10.0 * 5 / 3600, meter.regenKwh, 1e-9)
        // The other convention swaps them, from the same integrals.
        val swapped = m.snapshot().toMeter(CurrentSign.DISCHARGE_NEGATIVE)!!
        assertEquals(meter.usedKwh, swapped.regenKwh, 1e-12)
    }

    @Test
    fun unknownSignGivesNoMeterButKeepsPolarities() {
        val m = MeasuredEnergyIntegrator()
        feed(m, 0, 4, 20_000, 400.0, { 25.0 })
        assertEquals(CurrentSign.UNKNOWN, m.sign)
        assertNull(m.meter())
        assertEquals(10.0 * 60 / 3600, m.snapshot().positiveKwh, 1e-9)
    }

    @Test
    fun simulatedReadingsNeverMakeAMeasuredMeter() {
        val m = MeasuredEnergyIntegrator(CurrentSign.DISCHARGE_POSITIVE)
        m.onReading(r(Signal.PACK_VOLTAGE, 0, 400.0, DataOrigin.SIMULATED))
        assertNull(m.onReading(r(Signal.PACK_CURRENT, 10, 25.0, DataOrigin.SIMULATED)))
        assertEquals(0, m.samples)
    }

    @Test
    fun signIsEstablishedFromALevelDropWithChargeFlowing() {
        val m = MeasuredEnergyIntegrator()
        m.onReading(r(Signal.SOC_DISPLAY, 0, 60.0))
        // 20 min at +40 A (about 5 kWh at 390 V): the level falls 10 points.
        feed(m, 0, 61, 20_000, 390.0, { 40.0 })
        m.onReading(r(Signal.SOC_DISPLAY, 1_200_000, 59.0))
        assertEquals(CurrentSign.UNKNOWN, m.sign) // one point is jitter
        m.onReading(r(Signal.SOC_DISPLAY, 1_200_100, 50.0))
        assertEquals(CurrentSign.DISCHARGE_POSITIVE, m.sign)
        assertNotNull(m.meter())
        assertEquals(m.meter()!!.usedKwh, m.snapshot().positiveKwh, 1e-12)
    }

    @Test
    fun theOppositeConventionIsFoundToo() {
        val m = MeasuredEnergyIntegrator()
        m.onReading(r(Signal.SOC_DISPLAY, 0, 60.0))
        feed(m, 0, 61, 20_000, 390.0, { -40.0 })
        m.onReading(r(Signal.SOC_DISPLAY, 1_200_100, 50.0))
        assertEquals(CurrentSign.DISCHARGE_NEGATIVE, m.sign)
    }

    @Test
    fun aParkedCarDecidesNothing() {
        // 17/12/2026, car on and parked: +0.55 to +0.91 A, level steady at 37.57 %.
        val m = MeasuredEnergyIntegrator()
        m.onReading(r(Signal.SOC_DISPLAY, 0, 37.57))
        feed(m, 0, 30, 20_000, 390.88, { listOf(0.84, 0.91, 0.55)[it % 3] })
        m.onReading(r(Signal.SOC_DISPLAY, 600_000, 37.57))
        assertEquals(CurrentSign.UNKNOWN, m.sign)
        assertEquals(CurrentSign.UNKNOWN, m.detector.verdict)
    }

    @Test
    fun aConfiguredSignWinsOverTheDetector() {
        val m = MeasuredEnergyIntegrator(CurrentSign.DISCHARGE_NEGATIVE)
        m.onReading(r(Signal.SOC_DISPLAY, 0, 60.0))
        feed(m, 0, 61, 20_000, 390.0, { 40.0 })
        m.onReading(r(Signal.SOC_DISPLAY, 1_200_100, 50.0))
        assertEquals(CurrentSign.DISCHARGE_POSITIVE, m.detector.verdict)
        assertEquals(CurrentSign.DISCHARGE_NEGATIVE, m.sign)
        m.reset()
        assertEquals(0, m.samples)
        assertEquals(EnergyMeter.ZERO, m.meter())
    }
}

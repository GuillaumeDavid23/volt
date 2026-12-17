package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.obd.CurrentSign
import fr.hexoria.volt.ev.obd.MeasuredEnergyIntegrator
import fr.hexoria.volt.ev.obd.ObdReading
import fr.hexoria.volt.ev.obd.PidConfidence
import fr.hexoria.volt.ev.obd.Signal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The OBD2 meter (U × I integrated) plugged into the in-trip estimator. SYNTHETIC readings at the e-CMP cadence
 * (voltage then current 40 ms later every 20 s); nothing here was driven.
 */
class MeasuredEnergyInTripTest {
    private val perPoint = EnergyFixtures.E208_KWH_PER_POINT_SOH

    private fun r(signal: Signal, atMs: Long, value: Double, origin: DataOrigin = DataOrigin.MEASURED) =
        ObdReading(signal, value, atMs, PidConfidence.SINGLE_SOURCE, origin, "test")

    /** [count] power samples of [volts] × [amps] from [fromMs], 20 s apart. */
    private fun feed(m: MeasuredEnergyIntegrator, fromMs: Long, count: Int, volts: Double, amps: Double) {
        repeat(count) { k ->
            val t = fromMs + k * PERIOD_MS
            m.onReading(r(Signal.PACK_VOLTAGE, t, volts))
            m.onReading(r(Signal.PACK_CURRENT, t + 40, amps))
        }
    }

    @Test
    fun unknownSignGivesNoObservedEnergy() {
        val m = MeasuredEnergyIntegrator()
        feed(m, 0, 10, 390.0, 25.0)
        assertEquals(CurrentSign.UNKNOWN, m.sign)
        assertNull(MeasuredEnergySource(m).observed())
    }

    @Test
    fun knownSignGivesNetEnergyAndCoverage() {
        val m = MeasuredEnergyIntegrator(CurrentSign.DISCHARGE_POSITIVE)
        // 400 V × 25 A = 10 kW for 3 min, then 400 V × −10 A = 4 kW back for 1 min.
        feed(m, 0, 10, 400.0, 25.0)
        feed(m, 10 * PERIOD_MS, 3, 400.0, -10.0)
        val o = MeasuredEnergySource(m).observed()!!
        val meter = m.meter()!!
        assertEquals(meter.usedKwh - meter.regenKwh, o.netKwh, 1e-12)
        assertTrue(meter.regenKwh > 0)
        assertEquals(1.0, o.coverage, 1e-12)
    }

    @Test
    fun simulatedReadingsNeverFeedTheEstimator() {
        val m = MeasuredEnergyIntegrator(CurrentSign.DISCHARGE_POSITIVE)
        repeat(10) { k ->
            m.onReading(r(Signal.PACK_VOLTAGE, k * PERIOD_MS, 400.0, DataOrigin.SIMULATED))
            m.onReading(r(Signal.PACK_CURRENT, k * PERIOD_MS + 40, 25.0, DataOrigin.SIMULATED))
        }
        // The integrator only takes measured readings: nothing covered, so nothing usable.
        assertEquals(0.0, MeasuredEnergySource(m).observed()!!.coverage, 0.0)
        val trip = InTripEnergy(15.0, meter = MeasuredEnergySource(m))
        trip.observe(50.0, 4.0, perPoint, 0.0)
        assertFalse(trip.observe(49.0, 3.0, perPoint, 0.0)!!.fromMeter)
    }

    /**
     * Sign unknown at departure (always, until the detector sees 2 points drop on this trip): the SoC drop is used;
     * once the sign is known the stretch so far is closed on the SoC and the meter counts from there.
     */
    @Test
    fun theMeterTakesOverOnceTheSignIsEstablished() {
        val m = MeasuredEnergyIntegrator()
        val trip = InTripEnergy(15.0, meter = MeasuredEnergySource(m))
        // 0-5 min: 10 kW, level 60 → 58 (detector: 2 points with ≥ 1 Ah over ≥ 5 min).
        m.onReading(r(Signal.SOC_DISPLAY, 0, 60.0))
        feed(m, 0, 16, 400.0, 25.0)
        val early = trip.observe(60.0, 6.0, perPoint, 0.0)!!
        assertFalse(early.fromMeter)
        m.onReading(r(Signal.SOC_DISPLAY, 16 * PERIOD_MS, 58.0))
        assertEquals(CurrentSign.DISCHARGE_POSITIVE, m.sign)
        // The meter now answers: the window switches to it.
        val switched = trip.observe(58.0, 5.2, perPoint, 0.0)!!
        assertTrue(switched.fromMeter)
        val atSwitch = MeasuredEnergySource(m).observed()!!.netKwh
        // 5 more minutes at 10 kW: 0.833 kWh counted by the meter, whatever the rounded level says.
        feed(m, 16 * PERIOD_MS + PERIOD_MS, 15, 400.0, 25.0)
        val later = trip.observe(58.0, 4.4, perPoint, 0.0)!!
        assertTrue(later.fromMeter)
        val meterPart = MeasuredEnergySource(m).observed()!!.netKwh - atSwitch
        // Closed SoC stretch (2 points) plus the meter's part since the switch.
        assertEquals(2 * perPoint + meterPart, later.observedKwh, 1e-9)
        assertEquals(6.0 - 4.4, later.predictedKwh, 1e-9)
    }

    @Test
    fun aMeterWithTooManyGapsFallsBackToTheSoc() {
        val m = MeasuredEnergyIntegrator(CurrentSign.DISCHARGE_POSITIVE)
        feed(m, 0, 5, 400.0, 25.0)
        feed(m, 10 * 60_000L, 2, 400.0, 25.0) // 9 min hole: coverage well under 80 %
        val o = MeasuredEnergySource(m).observed()
        assertNotNull(o)
        assertTrue(o!!.coverage < InTripEnergy.MIN_COVERAGE)
        val trip = InTripEnergy(15.0, meter = MeasuredEnergySource(m))
        trip.observe(50.0, 4.0, perPoint, 0.0)
        assertFalse(trip.observe(49.0, 3.0, perPoint, 0.0)!!.fromMeter)
    }

    private companion object {
        const val PERIOD_MS = 20_000L
    }
}

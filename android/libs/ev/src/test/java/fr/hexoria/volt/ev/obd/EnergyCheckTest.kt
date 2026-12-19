package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.DataOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnergyCheckTest {
    private val profile = ObdProfiles.PEUGEOT_E208_2020
    private val capacity = 46.3

    /** Energy of a battery whose full charge holds 35.58 kWh: the ratio of the 17/12 reading (13.52 kWh at 38 %). */
    private fun aged(soc: Double) = soc / 100 * 35.58

    private fun check(vararg socs: Double, energy: (Double) -> Double = ::aged) =
        socs.fold(EnergyCheck.start(profile, "AA:BB")) { c, s -> c.with(s, energy(s)) }

    @Test
    fun theRealReadingAloneValidatesNothing() {
        val c = check(38.0)
        assertEquals(EnergyCheck.Result.COLLECTING, c.evaluate(capacity))
    }

    @Test
    fun threeLevelsTwentyPointsApartValidate() {
        assertEquals(EnergyCheck.Result.COLLECTING, check(38.0, 45.0, 52.0).evaluate(capacity)) // 14 points only
        assertEquals(EnergyCheck.Result.VALIDATED, check(38.0, 55.0, 80.0).evaluate(capacity, 35.58))
    }

    @Test
    fun aPlausibleLineIsNotEnoughWithoutTheVoltageTimesCurrentMeasurement() {
        // Field trip of 19/12/2026 (e-208): 72.35 -> 62.16 % took 4.66 kWh by voltage x current (45.8 kWh per 100
        // points) while the signal read 26.66 -> 22.73 kWh (about 38.6 kWh per 100 points): not the usable energy.
        val field = check(42.0, 62.0, 72.0) { s -> 0.386 * s - 1.27 }
        assertEquals(EnergyCheck.Result.COLLECTING, field.evaluate(capacity))
        assertEquals(EnergyCheck.Result.INCONSISTENT, field.evaluate(capacity, 45.8))
        assertEquals(
            EnergyCheck.Result.VALIDATED,
            check(38.0, 55.0, 80.0) { s ->
                s / 100 * 45.8
            }.evaluate(capacity, 45.8),
        )
    }

    @Test
    fun sameBandKeepsOneLevel() {
        val c = check(38.0, 39.0, 40.0)
        assertEquals(1, c.samples.size)
        assertEquals(EnergyCheck.Result.COLLECTING, c.evaluate(capacity))
    }

    @Test
    fun anEnergyThatDoesNotTrackTheLevelIsRejected() {
        // Constant value (a counter or another quantity), then a curve far from a line.
        assertEquals(EnergyCheck.Result.INCONSISTENT, check(30.0, 55.0, 80.0) { 13.5 }.evaluate(capacity))
        val curved = check(20.0, 50.0, 80.0) { s -> if (s == 50.0) 30.0 else aged(s) }
        assertEquals(EnergyCheck.Result.INCONSISTENT, curved.evaluate(capacity))
    }

    @Test
    fun aUnitOrScaleErrorIsRejected() {
        // Wh instead of kWh, or twice the capacity: a straight line, but not a battery of this car.
        assertEquals(
            EnergyCheck.Result.INCONSISTENT,
            check(30.0, 55.0, 80.0) { s ->
                aged(s) * 1000
            }.evaluate(capacity),
        )
        assertEquals(
            EnergyCheck.Result.INCONSISTENT,
            check(30.0, 55.0, 80.0) { s ->
                s / 100 * 92.0
            }.evaluate(capacity),
        )
    }

    @Test
    fun aLaterInconsistentPairWithdrawsTheValidation() {
        val ok = check(38.0, 55.0, 80.0)
        assertEquals(EnergyCheck.Result.VALIDATED, ok.evaluate(capacity, 35.58))
        assertEquals(EnergyCheck.Result.INCONSISTENT, ok.with(55.0, 30.0).evaluate(capacity, 35.58))
    }

    @Test
    fun boundToProfileAndAdapterAndSurvivesStorage() {
        val c = check(38.0, 55.0, 80.0)
        val back = EnergyCheck.decode(c.encode())!!
        assertEquals(c, back)
        assertTrue(back.covers(profile, "aa:bb"))
        assertFalse(back.covers(profile, "CC:DD"))
        assertFalse(back.covers(ObdProfiles.PEUGEOT_E208_2023, "AA:BB"))
        assertNull(EnergyCheck.decode("a1|x|y|z"))
        assertNull(EnergyCheck.decode("e1|x|y|1:abc"))
        assertEquals(listOf(38, 55, 80), back.levels)
    }

    // ---- through the provider, with the simulator standing in for a real car (origin MEASURED) ----

    private var now = 1_000_000L

    @Test
    fun theProviderHandsTheEnergyToNavigationOnlyOnceChecked() {
        val sim = SimulatedElm327(profile, latencyMs = 0, sleeper = {}).apply {
            state.usableKwh = 35.58
            state.socPercent = 38.0
        }
        val p =
            ObdVehicleDataProvider(sim, profile, DataOrigin.MEASURED, ObdLog(clock = { now }), { now }, { now += it })
        p.navigationApproved = true
        p.usableCapacityKwh = capacity
        val stored = mutableListOf<EnergyCheck>()
        p.energyCheck = EnergyCheck.start(profile, "AA:BB")
        p.onEnergyCheck = { stored += it }
        p.pollOnce()
        assertNotNull(p.lastBattery)
        assertNull("one level is not a validation", p.lastBattery!!.energyKwh)
        for (soc in listOf(55.0, 80.0)) {
            sim.state.socPercent = soc
            now += 61_000
            p.pollOnce()
        }
        assertFalse("not without the voltage × current cross-check", p.energyValidated)
        p.throughputFullKwh = 35.58
        now += 61_000
        p.pollOnce()
        assertTrue(p.energyValidated)
        assertEquals(80.0 / 100 * 35.58, p.lastBattery!!.energyKwh!!, 0.05)
        assertEquals(3, stored.last().samples.size)
        // The SoH stays single-source: still out of the calculations.
        assertNull(p.lastBattery!!.sohPercent)
    }

    @Test
    fun simulatedReadingsNeverFeedTheCheck() {
        val sim = SimulatedElm327(profile, latencyMs = 0, sleeper = {})
        val p =
            ObdVehicleDataProvider(sim, profile, DataOrigin.SIMULATED, ObdLog(clock = { now }), { now }, { now += it })
        p.energyCheck = EnergyCheck.start(profile, "AA:BB")
        p.usableCapacityKwh = capacity
        p.pollOnce()
        assertTrue(p.energyCheck!!.samples.isEmpty())
    }
}

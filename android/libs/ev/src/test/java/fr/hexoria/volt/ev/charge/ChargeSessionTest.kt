package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.cost.ChargerKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeSessionTest {
    private val e208 = VehicleProfile.PEUGEOT_E208_2020
    private val car = ChargingCar(e208.usableCapacityKwh, e208.dcCurve, e208.maxAcKw)
    private val min = 60_000L

    @Test
    fun fastChargeFollowsTheCarCurveAndSlowsDownNearTheTarget() {
        val s = ChargeSession(car, ChargerKind.DC, 150.0, ChargeStart(20.0, 2.0, 0L), 80.0)
        val p10 = s.progressAt(10 * min)
        // 76 kW between 21 and 48 %: about 12 points in 10 minutes for 46.3 kWh at 93 %.
        assertTrue("soc ${p10.socPercent}", p10.socPercent in 40.0..50.0)
        assertEquals("76 kW into the battery, the losses on top", 76.0 / 0.93, s.progressAt(5 * min).powerKw, 1.0)
        assertTrue(p10.remainingMin > 10)
        assertEquals(p10.storedKwh / 0.93, p10.deliveredKwh, 1e-9)
        assertTrue(p10.uncertaintyPoints > 2.0)
    }

    /** The losses were taken off the car's curve here and not in the plan: the followed charge was said longer. */
    @Test
    fun aFollowedChargeLastsWhatThePlanSaid() {
        for (kw in listOf(50.0, 100.0, 150.0)) {
            val s = ChargeSession(car, ChargerKind.DC, kw, ChargeStart(15.0, 2.0, 0L), 80.0)
            val planned = e208.dcCurve.chargeTimeS(15.0, 80.0, e208.usableCapacityKwh, kw) / 60
            assertEquals("$kw kW", planned, s.progressAt(0).remainingMin, 0.1)
            assertEquals("$kw kW", 80.0, s.progressAt((planned * min).toLong()).socPercent, 1.0)
            assertTrue("never more than the station gives", s.progressAt(5 * min).powerKw <= kw)
        }
    }

    @Test
    fun stationPowerLimitsAndChangesOnlyFromNow() {
        val s = ChargeSession(car, ChargerKind.DC, 50.0, ChargeStart(20.0, 2.0, 0L), 80.0)
        val slow = s.progressAt(10 * min).socPercent
        s.changeStationPower(100.0, 10 * min)
        assertEquals(slow, s.progressAt(10 * min).socPercent, 1e-9)
        assertTrue(s.progressAt(20 * min).socPercent - slow > slow - 20.0)
    }

    @Test
    fun acChargeIsCappedByTheOnBoardCharger() {
        val s = ChargeSession(car, ChargerKind.AC, 22.0, ChargeStart(30.0, 2.0, 0L), 100.0)
        assertEquals(7.4, s.progressAt(0).powerKw, 1e-9)
        // 7.4 kW x 0.88 for 60 min = 6.5 kWh = 14 points.
        assertEquals(44.1, s.progressAt(60 * min).socPercent, 0.5)
        assertTrue(s.progressAt(24 * 60 * min).socPercent <= 100.0)
    }

    @Test
    fun confirmedLevelBecomesATypedLevelAndSetsTheStoredEnergy() {
        val s = ChargeSession(car, ChargerKind.DC, 100.0, ChargeStart(20.0, 2.0, 0L), 80.0)
        val r = s.finish(25 * min, confirmedSoc = 70.0)
        assertEquals(DataOrigin.MANUAL, r.level.origin)
        assertEquals(70.0, r.level.socPercent, 0.0)
        assertEquals(0.5 * e208.usableCapacityKwh, r.stop.storedKwh, 1e-9)
        assertEquals(25.0, r.stop.durationMin, 1e-9)
        assertEquals(ChargerKind.DC, r.stop.kind)
    }

    @Test
    fun skippedConfirmationKeepsAnEstimate() {
        val s = ChargeSession(car, ChargerKind.DC, 100.0, ChargeStart(20.0, 2.0, 0L), 80.0)
        val r = s.finish(25 * min, confirmedSoc = null)
        assertEquals(DataOrigin.ESTIMATED, r.level.origin)
        assertEquals(r.estimatedSoc, r.level.socPercent, 0.0)
        assertTrue(r.level.uncertaintyPoints!! > 2.0)
    }

    @Test
    fun aCarThatLeftWithTheSessionOpenKeepsItsEstimate() {
        val s = ChargeSession(car, ChargerKind.DC, 120.0, ChargeStart(9.0, 3.0, 0L), 38.0)
        val before = BatteryState(9.0, 0L, DataOrigin.MANUAL)
        val r = s.left(15 * min, before)
        assertEquals("a level from before the charge says nothing of it", s.finish(15 * min, null), r)
        assertEquals(DataOrigin.ESTIMATED, r.level.origin)
        assertTrue("soc ${r.level.socPercent}", r.level.socPercent > 25.0)
    }

    @Test
    fun aLevelTypedDuringTheChargeIsCarriedOn() {
        val s = ChargeSession(car, ChargerKind.DC, 120.0, ChargeStart(9.0, 3.0, 0L), 38.0)
        val r = s.left(11 * min, BatteryState(20.0, 10 * min, DataOrigin.MANUAL))
        assertEquals(DataOrigin.ESTIMATED, r.level.origin)
        // Eleven points in ten minutes, far fewer than the station announces: one minute more adds about one.
        assertTrue("soc ${r.level.socPercent}", r.level.socPercent in 20.8..21.5)
        assertEquals((r.level.socPercent - 9.0) / 100 * e208.usableCapacityKwh, r.stop.storedKwh, 1e-9)
        assertEquals(11.0, r.stop.durationMin, 1e-9)
    }

    @Test
    fun minutesToTargetMatchTheIntegration() {
        val s = ChargeSession(car, ChargerKind.DC, 150.0, ChargeStart(20.0, 2.0, 0L), 80.0)
        val minutes = s.minutesBetween(20.0, 80.0)
        val reached = s.progressAt((minutes * min).toLong()).socPercent
        assertEquals(80.0, reached, 2.0)
    }
}

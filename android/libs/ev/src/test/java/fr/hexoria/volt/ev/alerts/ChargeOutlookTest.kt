package fr.hexoria.volt.ev.alerts

import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeOutlookTest {
    @Test
    fun levelsAreProgressive() {
        assertEquals(OutlookLevel.OK, ChargeOutlook.evaluate(50.0, 20.0, 15.0)?.level)
        // 30 points used: margin 4.5, 20 − 4.5 < 15 is false; 32 used: 18 − 4.8 < 15.
        assertEquals(OutlookLevel.OK, ChargeOutlook.evaluate(50.0, 30.0, 15.0)?.level)
        assertEquals(OutlookLevel.ADVISED, ChargeOutlook.evaluate(50.0, 32.0, 15.0)?.level)
        assertEquals(OutlookLevel.RECOMMENDED, ChargeOutlook.evaluate(50.0, 36.0, 15.0)?.level)
        assertEquals(OutlookLevel.NEEDED, ChargeOutlook.evaluate(50.0, 52.0, 15.0)?.level)
    }

    @Test
    fun shortLegsKeepAMinimumMargin() {
        val outlook = ChargeOutlook.evaluate(17.0, 1.0, 15.0)!!
        assertEquals(ChargeOutlook.MIN_MARGIN_PERCENT, outlook.marginPercent, 1e-9)
        assertEquals(OutlookLevel.ADVISED, outlook.level)
    }

    @Test
    fun invalidInputsGiveNothing() {
        assertNull(ChargeOutlook.evaluate(Double.NaN, 10.0, 15.0))
        assertNull(ChargeOutlook.evaluate(50.0, Double.POSITIVE_INFINITY, 15.0))
        assertNull(ChargeOutlook.evaluate(50.0, -1.0, 15.0))
    }

    @Test
    fun estimatorModelRejectsUnusableLegs() {
        val profile = VehicleProfile.PEUGEOT_E208_2020
        val model = EstimatorSocModel(profile, EnergyConsumptionEstimator(profile))
        assertNull(model.socUsedPercent(10.0, 0.0))
        assertNull(model.socUsedPercent(Double.NaN, 600.0))
        assertEquals(0.0, model.socUsedPercent(0.0, 600.0)!!, 1e-9)
        val used = model.socUsedPercent(100.0, 3600.0)!!
        assertTrue("100 km use a plausible share of the battery: $used", used in 10.0..60.0)
    }
}

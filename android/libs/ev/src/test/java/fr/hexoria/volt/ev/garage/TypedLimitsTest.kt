package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TypedLimitsTest {
    @Test
    fun realCarsFitAndTypingErrorsDoNot() {
        // A quadricycle, the profile followed on the road, a large pick-up.
        listOf(6.1, VehicleProfile.PEUGEOT_E208_2020.usableCapacityKwh, 205.0)
            .forEach { assertTrue("$it", it in TypedLimits.USABLE_KWH) }
        listOf(0.0, 463.0, 999.0).forEach { assertFalse("$it", it in TypedLimits.USABLE_KWH) }
        // Wh per km typed for kWh per 100 km.
        assertFalse(163.0 in TypedLimits.KWH_PER_100KM)
        assertFalse(500.0 in TypedLimits.TANK_LITERS)
    }
}

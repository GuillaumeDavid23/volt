package fr.hexoria.volt.ev.charge

import org.junit.Assert.assertEquals
import org.junit.Test

class ChargeEtaTest {
    @Test
    fun aLevelAboveTheTargetSaysReachedNeverOneMinute() {
        // Campaign 4, N3: « About 1 min to 80 % » at 89 %.
        assertEquals(ChargeEta.Reached, ChargeEta.of(89.0, 80.0, 0.0))
        assertEquals(ChargeEta.Reached, ChargeEta.of(80.0, 80.0, 0.0))
        assertEquals(ChargeEta.Reached, ChargeEta.of(79.9, 80.0, 0.4))
        assertEquals(ChargeEta.Minutes(1), ChargeEta.of(79.0, 80.0, 0.6))
        assertEquals(ChargeEta.Minutes(23), ChargeEta.of(40.0, 80.0, 23.2))
    }
}

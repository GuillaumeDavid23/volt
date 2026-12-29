package fr.hexoria.volt.ev.nav

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VagueFixTest {
    @Test
    fun theNetworksPositionIsNotTheCars() {
        assertTrue(VagueFix.guides(5.0))
        assertTrue("Between tall buildings", VagueFix.guides(60.0))
        assertTrue("A receiver that gives no accuracy", VagueFix.guides(0.0))
        assertFalse("In a tunnel", VagueFix.guides(300.0))
        assertFalse("Approximate position only", VagueFix.guides(2_000.0))
    }
}

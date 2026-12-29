package fr.hexoria.volt.ev.nav

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VagueFixTest {
    private val fixes = VagueFix()

    @Test
    fun theNetworksPositionInATunnelIsNotTheCars() {
        assertTrue(fixes.accepts(5.0))
        assertTrue("Between tall buildings", fixes.accepts(60.0))
        assertFalse(fixes.accepts(300.0))
        assertFalse(fixes.accepts(1_500.0))
        assertTrue("Out of the tunnel", fixes.accepts(20.0))
    }

    @Test
    fun aPhoneWithoutAnyPreciseOneKeepsWhatItHas() {
        assertTrue(fixes.accepts(800.0))
        assertTrue(fixes.accepts(800.0))
        assertTrue("A receiver that gives no accuracy", fixes.accepts(0.0))
        assertFalse(fixes.accepts(800.0))
        fixes.reset()
        assertTrue("Another guidance", fixes.accepts(800.0))
    }
}

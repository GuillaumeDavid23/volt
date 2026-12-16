package fr.hexoria.volt.ev.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ObdLogTest {
    @Test
    fun exportMasksAddressesAndVin() {
        var t = 5_000L
        val log = ObdLog(clock = { t })
        log.event("open BLE 00:1D:A5:68:98:8B")
        t += 1500
        log.exchange("0902", "VF3ABCDEFGH123456", "vin echo")
        val out = log.export(listOf("adapter AA-BB-CC-DD-EE-FF"))
        assertFalse(out.contains("00:1D:A5"))
        assertFalse(out.contains("AA-BB-CC"))
        assertFalse(out.contains("VF3ABCDEFGH123456"))
        assertTrue(out.contains("<VIN>"))
        assertTrue(out.contains("1.500\tEXCHANGE"))
    }

    @Test
    fun ringBufferDropsOldest() {
        val log = ObdLog(capacity = 3)
        repeat(5) { log.event("e$it") }
        assertEquals(listOf("e2", "e3", "e4"), log.snapshot().map { it.detail })
    }

    @Test
    fun hexLinesAreNotMistakenForVin() {
        val line = "7EC2101FFFFFFFF9B00\r7EC22FFFFFFFFFFFF00"
        assertEquals(line, ObdLog.anonymise(line))
    }
}

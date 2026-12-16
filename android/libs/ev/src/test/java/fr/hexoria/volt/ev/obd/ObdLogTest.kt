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

    @Test
    fun sinkReceivesEveryEntryAsAnAbsoluteAnonymisedLine() {
        val lines = mutableListOf<String>()
        val log = ObdLog(capacity = 2, clock = { 1_765_875_600_000L })
        log.sink = { lines += ObdLog.line(it) }
        log.exchange("22D410", "6946462D410C800\r\r>", "SOC_DISPLAY=50.00%")
        log.error("timeout: no answer", "22D815")
        log.event("open BLE 00:1D:A5:68:98:8B")
        assertEquals(3, lines.size) // the disk copy keeps what the ring buffer drops
        val cols = lines[0].split('\t')
        assertEquals(6, cols.size)
        assertEquals("2025-12-16T09:00:00.000Z", cols[0])
        assertEquals("1765875600000", cols[1])
        assertEquals("EXCHANGE", cols[2])
        assertEquals("22D410", cols[3])
        assertEquals("6946462D410C800\\r\\r>", cols[4])
        assertTrue(lines[1].contains("ERROR\t22D815"))
        assertFalse(lines[2].contains("00:1D:A5"))
    }
}

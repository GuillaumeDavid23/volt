package fr.hexoria.volt.ev.testers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReportOutboxTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun aRefusedReportNeverBlocksTheOthers() {
        val box = ReportOutbox(tmp.root)
        listOf("bad", "good").forEach { box.add(it, it) }
        assertTrue(box.flush { if (it == "bad") TesterReply.Refused(400, "bad_request") else TesterReply.Ok(null) })
        assertEquals(0, box.pending().size)
    }

    @Test
    fun keptWithoutNetworkAndBounded() {
        val box = ReportOutbox(tmp.root, max = 3)
        (1..5).forEach { n ->
            box.add("r$n", "$n")
            java.io.File(tmp.root, "r$n.json").setLastModified(n * 1000L)
        }
        assertFalse(box.flush { TesterReply.Unreachable })
        assertEquals(3, box.pending().size)
        box.clear()
        assertTrue(box.flush { error("nothing to send") })
    }
}

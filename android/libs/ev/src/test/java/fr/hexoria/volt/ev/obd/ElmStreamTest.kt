package fr.hexoria.volt.ev.obd

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ElmStreamTest {
    private var nanos = 0L

    /** Bytes become available as the fake clock advances; -1 once [closedAt] is reached. */
    private inner class Timed(text: String, private val perByteMs: Long, private val closedAt: Int = Int.MAX_VALUE) :
        InputStream() {
        private val bytes = text.toByteArray()
        private var pos = 0

        private fun ready() = minOf(bytes.size, (nanos / 1_000_000 / perByteMs).toInt())

        override fun available(): Int = if (pos >= closedAt) 1 else (ready() - pos).coerceAtLeast(0)

        override fun read(): Int = if (pos >= closedAt || pos >= bytes.size) -1 else bytes[pos++].toInt()
    }

    private fun stream(input: InputStream, out: ByteArrayOutputStream = ByteArrayOutputStream()) =
        ElmStream(input, out, { nanos }, { nanos += it * 1_000_000 })

    @Test
    fun readsUpToThePromptAndSendsACarriageReturn() {
        val out = ByteArrayOutputStream()
        val s = stream(Timed("6940562D4104B24\r\r>", perByteMs = 1), out)
        assertEquals("6940562D4104B24\r\r", s.exchange("22D4101", 2_000))
        assertEquals("22D4101\r", out.toString())
    }

    @Test
    fun timesOutWithoutPrompt() {
        val s = stream(Timed("6940562D4", perByteMs = 1))
        try {
            s.exchange("22D4101", 500)
            fail()
        } catch (e: ObdTimeoutException) {
            assertTrue(e.message!!.contains("22D4101"))
        }
    }

    @Test
    fun aClosedStreamIsALinkLossNotATimeout() {
        val s = stream(Timed("69405", perByteMs = 1, closedAt = 3))
        val e = runCatching { s.exchange("22D4101", 2_000) }.exceptionOrNull()
        assertTrue("closed stream reported as $e", e is IOException && e !is ObdTimeoutException)
        assertEquals("Stream closed", e!!.message)
    }

    @Test
    fun drainStopsAtThePromptOrAtTheEndOfTheStream() {
        val late = Timed("LATE>NEXT", perByteMs = 1)
        stream(late).drain(1_000)
        assertEquals('N'.code, late.read())
        val closing = Timed("xx", perByteMs = 1, closedAt = 1)
        val before = nanos
        stream(closing).drain(10_000)
        assertTrue("drain spun on a closed stream", nanos - before < 1_000_000_000L)
    }

    @Test
    fun nullBytesOfTheAdapterAreIgnored() {
        val s = stream(Timed("694\u00000562D4\u0000104B24\r\r>", perByteMs = 1))
        assertEquals("6940562D4104B24\r\r", s.exchange("22D4101", 2_000))
    }
}

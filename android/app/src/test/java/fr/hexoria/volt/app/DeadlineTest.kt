package fr.hexoria.volt.app

import java.io.InputStream
import java.net.SocketTimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeadlineTest {
    /** A server that sends a byte now and then never reaches the timeout of a read. */
    private val drips = object : InputStream() {
        override fun read(): Int {
            Thread.sleep(5)
            return 'a'.code
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            b[off] = read().toByte()
            return 1
        }
    }

    @Test
    fun aServerThatDripsIsCut() {
        val startNs = System.nanoTime()
        assertThrows(SocketTimeoutException::class.java) { Deadline(200).watch(drips).readBytes() }
        assertTrue((System.nanoTime() - startNs) / 1_000_000 in 190..5_000)
    }

    @Test
    fun aPartNeverOutlivesTheWhole() {
        val whole = Deadline(60_000)
        assertEquals(8_000, whole.within(8_000))
        assertTrue(whole.part(1_000).within(8_000) <= 1_000)
        assertTrue(Deadline(1_000).part(60_000).within(8_000) <= 1_000)
        val part = whole.part(30_000)
        whole.end()
        assertThrows(SocketTimeoutException::class.java) { part.within(8_000) }
    }
}

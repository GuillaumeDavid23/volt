package fr.hexoria.volt.ev.obd

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * ELM327 text protocol over a byte stream without read timeouts (Bluetooth Classic RFCOMM): send a command, read up to
 * the '>' prompt. Kept out of the transport so it can be tested on the JVM.
 *
 * @param nanoTime monotonic clock, [sleep] waits that many ms: injected by tests.
 */
class ElmStream(
    private val input: InputStream,
    private val output: OutputStream,
    private val nanoTime: () -> Long = System::nanoTime,
    private val sleep: (Long) -> Unit = Thread::sleep,
) {
    /**
     * Sends [command] and returns the text before the prompt.
     *
     * @throws ObdTimeoutException when no prompt arrives within [timeoutMs], [IOException] when the stream ended.
     */
    fun exchange(command: String, timeoutMs: Long): String {
        // Drop late bytes left by a command that timed out, so they are not read as this answer.
        while (input.available() > 0) readByte()
        output.write((command + "\r").toByteArray(Charsets.US_ASCII))
        output.flush()
        val out = StringBuilder()
        val deadline = nanoTime() + timeoutMs * NANOS_PER_MS
        while (nanoTime() < deadline) {
            if (input.available() > 0) {
                val c = readByte()
                if (c.toChar() == PROMPT) return out.toString()
                if (c != 0) out.append(c.toChar()) // the ELM327 may insert null bytes, to be ignored (data sheet)
            } else {
                sleep(POLL_MS)
            }
        }
        throw ObdTimeoutException("Timeout waiting for ELM327 prompt after $command")
    }

    /**
     * Discards bytes until the prompt or [maxMs]. A closed stream (-1) ends the drain at once: it is never read as a
     * character.
     */
    fun drain(maxMs: Long) {
        val deadline = nanoTime() + maxMs * NANOS_PER_MS
        while (nanoTime() < deadline) {
            if (input.available() > 0) {
                val c = input.read()
                if (c < 0 || c.toChar() == PROMPT) return
            } else {
                sleep(POLL_MS)
            }
        }
    }

    private fun readByte(): Int {
        val c = input.read()
        if (c < 0) throw IOException("Stream closed")
        return c
    }

    companion object {
        const val POLL_MS = 10L
        private const val NANOS_PER_MS = 1_000_000L
        private const val PROMPT = '>'
    }
}

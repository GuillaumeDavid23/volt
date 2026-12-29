package fr.hexoria.volt.app

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException

/**
 * The time a whole download may take. The timeouts of a connection count for one address and one read: a server that
 * sends a byte now and then, or a service with many silent addresses, goes through them for minutes.
 */
internal class Deadline private constructor(private val endNs: Long, private val whole: Deadline?) {
    constructor(limitMs: Long) : this(System.nanoTime() + limitMs * NS_PER_MS, null)

    @Volatile
    private var ended = false

    /** A share of the time, which ends with the whole at the latest. */
    fun part(limitMs: Long) = Deadline(minOf(endNs, System.nanoTime() + limitMs * NS_PER_MS), this)

    /** Nobody waits for it any more. */
    fun end() {
        ended = true
    }

    private fun over(): Boolean = ended || whole?.ended == true

    /** [timeoutMs], or what is left if that is less; throws when nothing is left. */
    fun within(timeoutMs: Int): Int {
        val left = (endNs - System.nanoTime()) / NS_PER_MS
        if (over() || left <= 0) throw SocketTimeoutException("no time left")
        return minOf(timeoutMs.toLong(), left).toInt()
    }

    /** [input], cut at the deadline. */
    fun watch(input: InputStream): InputStream = object : FilterInputStream(input) {
        @Throws(IOException::class)
        override fun read(): Int {
            within(1)
            return super.read()
        }

        @Throws(IOException::class)
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            within(1)
            return super.read(b, off, len)
        }
    }

    private companion object {
        const val NS_PER_MS = 1_000_000L
    }
}

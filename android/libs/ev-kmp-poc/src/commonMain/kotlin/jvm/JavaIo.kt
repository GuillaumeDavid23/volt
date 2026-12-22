// Streams, readers and writers of java.io used by the shared files, for the native targets. UTF-8 only.
@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER")

package java.io

import kotlin.math.min

private const val BUFFER = 64 * 1024

open class IOException(message: String? = null, cause: Throwable? = null) : Exception(message, cause) {
    constructor(cause: Throwable) : this(cause.toString(), cause)
}

class FileNotFoundException(message: String? = null) : IOException(message)

class EOFException(message: String? = null) : IOException(message)

interface Closeable : AutoCloseable

abstract class InputStream : Closeable {
    /** One byte as 0..255, or -1 at the end. */
    abstract fun read(): Int

    open fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        var n = 0
        while (n < len) {
            val c = read()
            if (c < 0) break
            b[off + n++] = c.toByte()
        }
        return if (n == 0) -1 else n
    }

    fun read(b: ByteArray): Int = read(b, 0, b.size)

    open fun available(): Int = 0

    override fun close() = Unit

    fun readBytes(): ByteArray = ByteArrayOutputStream().also { copyTo(it) }.toByteArray()

    fun copyTo(out: OutputStream, bufferSize: Int = BUFFER): Long {
        val buffer = ByteArray(bufferSize)
        var total = 0L
        while (true) {
            val n = read(buffer)
            if (n < 0) return total
            out.write(buffer, 0, n)
            total += n
        }
    }

    fun buffered(): InputStream = this

    fun reader(charset: Charsets = Charsets.UTF_8) = InputStreamReader(this, charset)

    fun bufferedReader(charset: Charsets = Charsets.UTF_8) = BufferedReader(reader(charset))
}

open class FilterInputStream(protected val `in`: InputStream) : InputStream() {
    override fun read(): Int = `in`.read()

    override fun read(b: ByteArray, off: Int, len: Int): Int = `in`.read(b, off, len)

    override fun available() = `in`.available()

    override fun close() = `in`.close()
}

class ByteArrayInputStream(private val bytes: ByteArray, private var at: Int, length: Int) : InputStream() {
    constructor(bytes: ByteArray) : this(bytes, 0, bytes.size)

    private val end = min(at + length, bytes.size)

    override fun read(): Int = if (at < end) bytes[at++].toInt() and 0xFF else -1

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val n = min(len, end - at)
        if (n <= 0) return -1
        bytes.copyInto(b, off, at, at + n)
        at += n
        return n
    }

    override fun available() = end - at
}

abstract class OutputStream : Closeable {
    abstract fun write(b: ByteArray, off: Int, len: Int)

    fun write(b: ByteArray) = write(b, 0, b.size)

    fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    open fun flush() = Unit

    override fun close() = Unit

    fun writer(charset: Charsets = Charsets.UTF_8) = OutputStreamWriter(this, charset)

    fun bufferedWriter(charset: Charsets = Charsets.UTF_8) = BufferedWriter(writer(charset))
}

class ByteArrayOutputStream(size: Int = 32) : OutputStream() {
    private var bytes = ByteArray(size)
    private var count = 0

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (count + len > bytes.size) bytes = bytes.copyOf(maxOf(bytes.size * 2, count + len))
        b.copyInto(bytes, count, off, off + len)
        count += len
    }

    fun size() = count

    fun reset() {
        count = 0
    }

    fun toByteArray(): ByteArray = bytes.copyOf(count)

    override fun toString() = bytes.decodeToString(0, count)
}

abstract class Reader : Closeable {
    abstract fun read(b: CharArray, off: Int, len: Int): Int

    fun read(b: CharArray): Int = read(b, 0, b.size)

    /** One UTF-16 unit, or -1 at the end. */
    open fun read(): Int {
        val one = CharArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].code
    }

    override fun close() = Unit

    fun readText(): String {
        val out = StringBuilder()
        val buffer = CharArray(BUFFER)
        while (true) {
            val n = read(buffer, 0, buffer.size)
            if (n < 0) return out.toString()
            out.appendRange(buffer, 0, n)
        }
    }

    fun buffered(): BufferedReader = this as? BufferedReader ?: BufferedReader(this)

    fun <T> useLines(block: (Sequence<String>) -> T): T = buffered().use { block(it.lineSequence()) }

    fun forEachLine(action: (String) -> Unit) = useLines { it.forEach(action) }

    fun readLines(): List<String> = useLines { it.toList() }
}

class StringReader(private val text: String) : Reader() {
    private var at = 0

    override fun read(b: CharArray, off: Int, len: Int): Int {
        val n = min(len, text.length - at)
        if (n == 0) return -1
        for (i in 0 until n) b[off + i] = text[at + i]
        at += n
        return n
    }
}

class InputStreamReader(private val input: InputStream, charset: Charsets = Charsets.UTF_8) : Reader() {
    private val bytes = ByteArray(BUFFER)
    private var kept = 0
    private var chars = ""
    private var at = 0
    private var ended = false

    override fun read(b: CharArray, off: Int, len: Int): Int {
        while (at == chars.length) if (!decodeMore()) return -1
        val n = min(len, chars.length - at)
        for (i in 0 until n) b[off + i] = chars[at + i]
        at += n
        return n
    }

    private fun decodeMore(): Boolean {
        if (ended) return false
        val n = input.read(bytes, kept, bytes.size - kept)
        ended = n < 0
        val end = kept + maxOf(n, 0)
        // A character cut by the end of the buffer waits for its last bytes.
        val whole = if (ended) end else end - cutBytes(end)
        chars = bytes.decodeToString(0, whole)
        at = 0
        bytes.copyInto(bytes, 0, whole, end)
        kept = end - whole
        return !ended || chars.isNotEmpty()
    }

    private fun cutBytes(end: Int): Int {
        for (back in 1..min(3, end)) {
            val c = bytes[end - back].toInt() and 0xFF
            if (c and 0xC0 == 0x80) continue
            val length = if (c >= 0xF0) 4 else if (c >= 0xE0) 3 else if (c >= 0xC0) 2 else 1
            return if (length > back) back else 0
        }
        return 0
    }

    override fun close() = input.close()
}

class BufferedReader(private val input: Reader) : Reader() {
    private val buffer = CharArray(BUFFER)
    private var at = 0
    private var end = 0

    private fun fill(): Boolean {
        if (at < end) return true
        at = 0
        end = maxOf(input.read(buffer, 0, buffer.size), 0)
        return end > 0
    }

    override fun read(): Int = if (fill()) buffer[at++].code else -1

    override fun read(b: CharArray, off: Int, len: Int): Int {
        if (!fill()) return -1
        val n = min(len, end - at)
        buffer.copyInto(b, off, at, at + n)
        at += n
        return n
    }

    /** Lines end with \n, \r or \r\n, like the JDK. */
    fun readLine(): String? {
        if (!fill()) return null
        val line = StringBuilder()
        while (fill()) {
            val from = at
            while (at < end && buffer[at] != '\n' && buffer[at] != '\r') at++
            line.appendRange(buffer, from, at)
            if (at < end) {
                if (buffer[at++] == '\r' && fill() && buffer[at] == '\n') at++
                break
            }
        }
        return line.toString()
    }

    fun lineSequence(): Sequence<String> = generateSequence { readLine() }

    override fun close() = input.close()
}

abstract class Writer : Closeable {
    abstract fun write(text: String)

    fun write(c: Int) = write(c.toChar().toString())

    fun append(text: CharSequence): Writer = apply { write(text.toString()) }

    fun append(c: Char): Writer = apply { write(c.toString()) }

    open fun flush() = Unit

    override fun close() = Unit
}

class StringWriter : Writer() {
    private val out = StringBuilder()

    override fun write(text: String) {
        out.append(text)
    }

    override fun toString() = out.toString()
}

class OutputStreamWriter(private val out: OutputStream, charset: Charsets = Charsets.UTF_8) : Writer() {
    override fun write(text: String) = out.write(text.encodeToByteArray())

    override fun flush() = out.flush()

    override fun close() = out.close()
}

class BufferedWriter(private val out: Writer) : Writer() {
    private val pending = StringBuilder()

    override fun write(text: String) {
        pending.append(text)
        if (pending.length >= BUFFER) push()
    }

    fun newLine() = write("\n")

    private fun push() {
        out.write(pending.toString())
        pending.clear()
    }

    override fun flush() {
        push()
        out.flush()
    }

    override fun close() {
        push()
        out.close()
    }
}

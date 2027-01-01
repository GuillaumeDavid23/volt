// gzip streams over the zlib of the system, for the native targets.
@file:Suppress("PackageDirectoryMismatch", "unused")
@file:OptIn(ExperimentalForeignApi::class)

package java.util.zip

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import platform.posix.memset
import platform.zlib.ZLIB_VERSION
import platform.zlib.Z_BUF_ERROR
import platform.zlib.Z_DEFAULT_COMPRESSION
import platform.zlib.Z_DEFAULT_STRATEGY
import platform.zlib.Z_DEFLATED
import platform.zlib.Z_FINISH
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.deflate
import platform.zlib.deflateEnd
import platform.zlib.deflateInit2_
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.inflateReset
import platform.zlib.z_stream

private const val BUFFER = 64 * 1024
private const val GZIP_WINDOW = 15 + 16
private const val MEMORY_LEVEL = 8

class ZipException(message: String? = null) : IOException(message)

private fun newStream() = nativeHeap.alloc<z_stream>().also { memset(it.ptr, 0, sizeOf<z_stream>().convert()) }

class GZIPInputStream(private val input: InputStream) : InputStream() {
    private val z = newStream()
    private val compressed = ByteArray(BUFFER)
    private var at = 0
    private var end = 0
    private var finished = false
    private var closed = false

    init {
        check(inflateInit2_(z.ptr, GZIP_WINDOW, ZLIB_VERSION, sizeOf<z_stream>().toInt()) == Z_OK) { "zlib" }
        // The JDK reads the header here: a file that is not gzip fails at once.
        try {
            if (!fill()) throw EOFException()
            if (end < 2 || compressed[0] != 0x1F.toByte() || compressed[1] != 0x8B.toByte()) {
                throw ZipException("Not in GZIP format")
            }
        } catch (e: IOException) {
            release()
            throw e
        }
    }

    private fun fill(): Boolean {
        if (at < end) return true
        at = 0
        end = maxOf(input.read(compressed, 0, compressed.size), 0)
        return end > 0
    }

    override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (closed) throw IOException("Stream closed")
        if (len == 0) return 0
        while (!finished) {
            if (!fill()) throw EOFException("Unexpected end of ZLIB input stream")
            val (code, produced) = inflateInto(b, off, len)
            if (code == Z_STREAM_END) {
                // A gzip file may hold several members, one after the other.
                if (fill()) inflateReset(z.ptr) else finished = true
            } else if (code != Z_OK && code != Z_BUF_ERROR) {
                throw ZipException("Corrupt GZIP data ($code)")
            }
            if (produced > 0) return produced
        }
        return -1
    }

    private fun inflateInto(b: ByteArray, off: Int, len: Int): Pair<Int, Int> = compressed.usePinned { from ->
        b.usePinned { to ->
            z.next_in = from.addressOf(at).reinterpret()
            z.avail_in = (end - at).convert()
            z.next_out = to.addressOf(off).reinterpret()
            z.avail_out = len.convert()
            val code = inflate(z.ptr, Z_NO_FLUSH)
            at = end - z.avail_in.toInt()
            code to len - z.avail_out.toInt()
        }
    }

    private fun release() {
        if (closed) return
        closed = true
        inflateEnd(z.ptr)
        nativeHeap.free(z)
    }

    override fun close() {
        release()
        input.close()
    }
}

class GZIPOutputStream(private val out: OutputStream) : OutputStream() {
    private val z = newStream()
    private val compressed = ByteArray(BUFFER)
    private var closed = false

    init {
        val size = sizeOf<z_stream>().toInt()
        val code = deflateInit2_(
            z.ptr, Z_DEFAULT_COMPRESSION, Z_DEFLATED, GZIP_WINDOW, MEMORY_LEVEL, Z_DEFAULT_STRATEGY, ZLIB_VERSION, size,
        )
        check(code == Z_OK) { "zlib" }
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (closed) throw IOException("Stream closed")
        if (len == 0) return
        b.usePinned { from ->
            z.next_in = from.addressOf(off).reinterpret()
            z.avail_in = len.convert()
            while (z.avail_in > 0u) push(Z_NO_FLUSH)
        }
    }

    private fun push(flush: Int): Int {
        var code = Z_OK
        val produced = compressed.usePinned { to ->
            z.next_out = to.addressOf(0).reinterpret()
            z.avail_out = compressed.size.convert()
            code = deflate(z.ptr, flush)
            compressed.size - z.avail_out.toInt()
        }
        out.write(compressed, 0, produced)
        return code
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            z.avail_in = 0u
            while (push(Z_FINISH) != Z_STREAM_END) Unit
        } finally {
            deflateEnd(z.ptr)
            nativeHeap.free(z)
            out.close()
        }
    }
}

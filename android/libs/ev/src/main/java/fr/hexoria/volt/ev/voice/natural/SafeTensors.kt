package fr.hexoria.volt.ev.voice.natural

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Reader for the safetensors format (8-byte little-endian header size, JSON header, raw little-endian data),
 * used for the voice states published by Kyutai. Only F32 and I64 tensors are needed.
 */
class SafeTensors(private val bytes: ByteArray) {
    data class Entry(val dtype: String, val shape: List<Int>, val begin: Int, val end: Int)

    val entries: Map<String, Entry>
    private val dataStart: Int

    init {
        require(bytes.size >= HEADER_SIZE_BYTES) { "truncated safetensors" }
        val headerSize = ByteBuffer.wrap(bytes, 0, HEADER_SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN).long
        require(headerSize in 2..(bytes.size - HEADER_SIZE_BYTES).toLong()) { "bad header size $headerSize" }
        dataStart = HEADER_SIZE_BYTES + headerSize.toInt()
        val header = MiniJson.parse(String(bytes, HEADER_SIZE_BYTES, headerSize.toInt(), Charsets.UTF_8)).asMap()
        entries = header.filterKeys { it != "__metadata__" }.mapValues { (name, v) ->
            val m = v.asMap()
            val offsets = m["data_offsets"].asList()
            val e =
                Entry(
                    m["dtype"] as String,
                    m["shape"].asList().map {
                        it.asInt()
                    },
                    offsets[0].asInt(),
                    offsets[1].asInt(),
                )
            require(e.begin in 0..e.end && dataStart + e.end <= bytes.size) { "tensor $name out of bounds" }
            e
        }
    }

    fun floats(name: String): FloatArray {
        val e = entry(name, "F32")
        val out = FloatArray((e.end - e.begin) / Float.SIZE_BYTES)
        buffer(e).asFloatBuffer().get(out)
        return out
    }

    fun longs(name: String): LongArray {
        val e = entry(name, "I64")
        val out = LongArray((e.end - e.begin) / Long.SIZE_BYTES)
        buffer(e).asLongBuffer().get(out)
        return out
    }

    private fun entry(name: String, dtype: String): Entry {
        val e = requireNotNull(entries[name]) { "missing tensor $name" }
        require(e.dtype == dtype) { "$name is ${e.dtype}, $dtype expected" }
        return e
    }

    private fun buffer(e: Entry) =
        ByteBuffer.wrap(bytes, dataStart + e.begin, e.end - e.begin).slice().order(ByteOrder.LITTLE_ENDIAN)

    private companion object {
        const val HEADER_SIZE_BYTES = 8
    }
}

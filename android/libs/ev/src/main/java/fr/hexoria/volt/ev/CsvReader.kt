package fr.hexoria.volt.ev

import java.io.IOException
import java.io.Reader

/**
 * Streaming RFC 4180 CSV reader: quoted fields, doubled quotes, line breaks inside quotes, CRLF or LF.
 * The IRVE file is about 130 MB, so records are read one at a time and never kept.
 * End of input inside a quoted field throws: the file was cut off.
 */
class CsvReader(private val reader: Reader, private val delimiter: Char = ',') {
    private val buffer = CharArray(BUFFER_SIZE)
    private var length = 0
    private var position = 0

    /** Next record, or null at end of input. A blank line gives a single empty field. */
    @Throws(IOException::class)
    fun readRecord(): List<String>? {
        if (peek() == EOF) return null
        val fields = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var endOfRecord = false
        while (!endOfRecord) {
            val c = next()
            if (quoted) {
                quoted = readQuoted(c, field)
            } else {
                when (c) {
                    EOF, '\n'.code -> endOfRecord = true

                    // CR of a CRLF is dropped; a lone CR also ends the record.
                    '\r'.code -> endOfRecord = peek() != '\n'.code

                    '"'.code -> quoted = true

                    delimiter.code -> {
                        fields += field.toString()
                        field.setLength(0)
                    }

                    else -> field.append(c.toChar())
                }
            }
        }
        fields += field.toString()
        return fields
    }

    /** Handles one char inside quotes; returns whether the field is still quoted. */
    private fun readQuoted(c: Int, field: StringBuilder): Boolean {
        when {
            c == EOF -> throw IOException("CSV ends inside a quoted field: truncated file")
            c != '"'.code -> field.append(c.toChar())
            peek() == '"'.code -> field.append(next().toChar())
            else -> return false
        }
        return true
    }

    private fun fill(): Boolean {
        if (position < length) return true
        length = reader.read(buffer)
        position = 0
        return length > 0
    }

    private fun next(): Int = if (fill()) buffer[position++].code else EOF

    private fun peek(): Int = if (fill()) buffer[position].code else EOF

    private companion object {
        const val BUFFER_SIZE = 64 * 1024
        const val EOF = -1
    }
}

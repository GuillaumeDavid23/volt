package fr.hexoria.volt.ev.voice.natural

import java.util.Locale

/**
 * Minimal JSON reader, the only one of this library: the files VoltNav owns, the servers' answers, the voice model.
 * Objects become [Map], arrays [List], plus [String], [Boolean] and null. Throws [IllegalArgumentException] on
 * malformed or cut input.
 */
object MiniJson {
    /** Numbers are [Double], or [Long] when integral and written without a dot or exponent. */
    fun parse(text: String): Any? = parse(Parser(text, longs = true))

    /** Every number is a [Double], as the readers of the garage, the settings and the tariffs expect. */
    fun parseDoubles(text: String): Any? = parse(Parser(text, longs = false))

    private fun parse(p: Parser): Any? = try {
        val v = p.value()
        p.skipSpace()
        require(p.i == p.s.length) { "trailing data at ${p.i}" }
        v
    } catch (@Suppress("TooGenericExceptionCaught") e: IndexOutOfBoundsException) {
        throw IllegalArgumentException("unexpected end", e)
    }

    /** [s] as a JSON string, with its quotes. */
    fun quote(s: String): String = buildString {
        append('"')
        for (c in s) {
            when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c < ' ' -> append(String.format(Locale.ROOT, "\\u%04x", c.code))
                else -> append(c)
            }
        }
        append('"')
    }

    private class Parser(val s: String, val longs: Boolean) {
        var i = 0

        fun skipSpace() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        fun value(): Any? {
            skipSpace()
            require(i < s.length) { "unexpected end" }
            return when (val c = s[i]) {
                '{' -> obj()

                '[' -> arr()

                '"' -> str()

                't' -> literal("true", true)

                'f' -> literal("false", false)

                'n' -> literal("null", null)

                else -> {
                    require(c == '-' || c.isDigit()) { "bad char '$c' at $i" }
                    num()
                }
            }
        }

        private fun literal(word: String, v: Any?): Any? {
            require(s.startsWith(word, i)) { "bad literal at $i" }
            i += word.length
            return v
        }

        private fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++
            skipSpace()
            if (s[i] == '}') return m.also { i++ }
            while (true) {
                skipSpace()
                val k = str()
                skipSpace()
                require(s[i] == ':') { "':' expected at $i" }
                i++
                m[k] = value()
                skipSpace()
                when (s[i++]) {
                    ',' -> continue
                    '}' -> return m
                    else -> throw IllegalArgumentException("',' or '}' expected at ${i - 1}")
                }
            }
        }

        private fun arr(): List<Any?> {
            val l = ArrayList<Any?>()
            i++
            skipSpace()
            if (s[i] == ']') return l.also { i++ }
            while (true) {
                l.add(value())
                skipSpace()
                when (s[i++]) {
                    ',' -> continue
                    ']' -> return l
                    else -> throw IllegalArgumentException("',' or ']' expected at ${i - 1}")
                }
            }
        }

        private fun str(): String {
            require(s[i] == '"') { "'\"' expected at $i" }
            i++
            val b = StringBuilder()
            while (true) {
                require(i < s.length) { "unterminated string" }
                val c = s[i++]
                when (c) {
                    '"' -> return b.toString()

                    '\\' -> {
                        when (val e = s[i++]) {
                            'n' -> b.append('\n')

                            't' -> b.append('\t')

                            'r' -> b.append('\r')

                            'b' -> b.append('\b')

                            'f' -> b.append('\u000C')

                            'u' -> {
                                b.append(s.substring(i, i + 4).toInt(16).toChar())
                                i += 4
                            }

                            else -> b.append(e)
                        }
                    }

                    else -> b.append(c)
                }
            }
        }

        private fun num(): Any {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            val t = s.substring(start, i)
            return if (!longs || t.any { it in ".eE" }) t.toDouble() else t.toLongOrNull() ?: t.toDouble()
        }
    }
}

internal fun Any?.asMap(): Map<String, Any?> = requireNotNull(this as? Map<String, Any?>) { "object expected" }

internal fun Any?.asList(): List<Any?> = requireNotNull(this as? List<Any?>) { "array expected" }

internal fun Any?.asDouble(): Double = requireNotNull(this as? Number) { "number expected" }.toDouble()

internal fun Any?.asInt(): Int = requireNotNull(this as? Number) { "number expected" }.toInt()

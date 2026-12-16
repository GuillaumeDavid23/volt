package fr.hexoria.volt.ev.voice.natural

/**
 * Minimal JSON reader for the VoltNav Natural model files (tokenizer.json, model.json, safetensors headers).
 * Objects become [Map], arrays [List], numbers [Double] (or [Long] when integral and written without a dot or
 * exponent), plus [String], [Boolean] and null. Throws [IllegalArgumentException] on malformed input.
 */
object MiniJson {
    fun parse(text: String): Any? {
        val p = Parser(text)
        val v = p.value()
        p.skipSpace()
        require(p.i == text.length) { "trailing data at ${p.i}" }
        return v
    }

    private class Parser(val s: String) {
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
            return if (t.any { it in ".eE" }) t.toDouble() else t.toLongOrNull() ?: t.toDouble()
        }
    }
}

internal fun Any?.asMap(): Map<String, Any?> = requireNotNull(this as? Map<String, Any?>) { "object expected" }

internal fun Any?.asList(): List<Any?> = requireNotNull(this as? List<Any?>) { "array expected" }

internal fun Any?.asDouble(): Double = requireNotNull(this as? Number) { "number expected" }.toDouble()

internal fun Any?.asInt(): Int = requireNotNull(this as? Number) { "number expected" }.toInt()

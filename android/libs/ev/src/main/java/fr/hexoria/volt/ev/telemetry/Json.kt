package fr.hexoria.volt.ev.telemetry

/** Minimal JSON writer for telemetry records: no dependency, deterministic key order (insertion order). */
internal object Json {
    fun write(value: Any?): String = StringBuilder().also { append(it, value) }.toString()

    fun append(sb: StringBuilder, value: Any?) {
        when (value) {
            null -> sb.append("null")
            is String -> string(sb, value)
            is Boolean -> sb.append(value)
            is Double -> number(sb, value)
            is Float -> number(sb, value.toDouble())
            is Number -> sb.append(value.toLong())
            is Enum<*> -> string(sb, value.name)
            is Map<*, *> -> obj(sb, value)
            is Iterable<*> -> array(sb, value)
            is Array<*> -> array(sb, value.asIterable())
            else -> string(sb, value.toString())
        }
    }

    private fun number(sb: StringBuilder, d: Double) {
        if (!d.isFinite()) {
            sb.append("null")
        } else if (d == Math.rint(d) && kotlin.math.abs(d) < LONG_SAFE) {
            sb.append(d.toLong())
        } else {
            sb.append(d)
        }
    }

    private fun obj(sb: StringBuilder, map: Map<*, *>) {
        sb.append('{')
        var first = true
        for ((k, v) in map) {
            if (!first) sb.append(',')
            first = false
            string(sb, k.toString())
            sb.append(':')
            append(sb, v)
        }
        sb.append('}')
    }

    private fun array(sb: StringBuilder, items: Iterable<*>) {
        sb.append('[')
        var first = true
        for (v in items) {
            if (!first) sb.append(',')
            first = false
            append(sb, v)
        }
        sb.append(']')
    }

    private fun string(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")

                '\\' -> sb.append("\\\\")

                '\n' -> sb.append("\\n")

                '\r' -> sb.append("\\r")

                '\t' -> sb.append("\\t")

                else -> if (c < ' ' || c == '\u2028' || c == '\u2029') {
                    sb.append("\\u").append(String.format(java.util.Locale.ROOT, "%04x", c.code))
                } else {
                    sb.append(c)
                }
            }
        }
        sb.append('"')
    }

    private const val LONG_SAFE = 9.0e15
}

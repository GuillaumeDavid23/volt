package fr.hexoria.volt.ev.routing

import java.io.File
import java.util.Locale

/** A circle the driver wants the car route to stay out of. [strict] = forbidden, otherwise only avoided. */
data class AvoidZone(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val radiusM: Double,
    val strict: Boolean = true,
    val enabled: Boolean = true,
    /** Epoch milliseconds after which the zone no longer applies; null = permanent. */
    val expiresAtMs: Long? = null,
    /** Ignored by the router when the start, a stop or the finish is inside (ready-made zones, [AvoidPresets]). */
    val skipWhenInside: Boolean = false,
) {
    fun isActive(nowMs: Long): Boolean = enabled && (expiresAtMs == null || expiresAtMs > nowMs)
}

/**
 * Reads and writes the avoid areas file shared with the C++ router (`volt_avoid_areas.json` in the writable
 * directory, format in docs/volt/AVOID_AREAS.md). Polygons written by another client are kept as they are; this
 * store only edits circles.
 */
object AvoidAreasFile {
    const val FILE_NAME = "volt_avoid_areas.json"
    const val VERSION = 1
    const val MIN_RADIUS_M = 100.0
    const val MAX_RADIUS_M = 50_000.0

    fun read(file: File): List<AvoidZone> = if (file.isFile) parse(file.readText()) else emptyList()

    /** Writes through a temporary file so the router never reads a half-written file. */
    fun write(file: File, zones: List<AvoidZone>) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(toJson(zones))
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "Cannot replace $file" }
        }
    }

    fun parse(json: String): List<AvoidZone> {
        val root = runCatching { MiniJson.parse(json) }.getOrNull() as? Map<*, *> ?: return emptyList()
        val areas = root["areas"] as? List<*> ?: return emptyList()
        return areas.mapNotNull { a ->
            val area = a as? Map<*, *> ?: return@mapNotNull null
            val circle = area["circle"] as? Map<*, *> ?: return@mapNotNull null
            val lat = (circle["lat"] as? Double) ?: return@mapNotNull null
            val lon = (circle["lon"] as? Double) ?: return@mapNotNull null
            val radius = (circle["radiusM"] as? Double) ?: return@mapNotNull null
            AvoidZone(
                id = area["id"] as? String ?: return@mapNotNull null,
                name = area["name"] as? String ?: "",
                lat = lat,
                lon = lon,
                radiusM = radius,
                strict = area["mode"] != "prefer",
                enabled = area["enabled"] as? Boolean ?: true,
                expiresAtMs = (area["expiresAtMs"] as? Double)?.toLong(),
                skipWhenInside = area["skipWhenInside"] as? Boolean ?: false,
            )
        }
    }

    fun toJson(zones: List<AvoidZone>): String = buildString {
        append("{\"version\":").append(VERSION).append(",\"areas\":[")
        zones.forEachIndexed { i, z ->
            if (i > 0) append(',')
            append("{\"id\":").append(MiniJson.quote(z.id))
            append(",\"name\":").append(MiniJson.quote(z.name))
            append(",\"enabled\":").append(z.enabled)
            append(",\"mode\":\"").append(if (z.strict) "strict" else "prefer").append('"')
            z.expiresAtMs?.let { append(",\"expiresAtMs\":").append(it) }
            if (z.skipWhenInside) append(",\"skipWhenInside\":true")
            append(",\"circle\":{\"lat\":").append(num(z.lat))
            append(",\"lon\":").append(num(z.lon))
            append(",\"radiusM\":").append(num(z.radiusM)).append("}}")
        }
        append("]}")
    }

    private fun num(v: Double) = String.format(Locale.ROOT, "%.7f", v).trimEnd('0').trimEnd('.')
}

/** Just enough JSON for the files Volt owns: objects, arrays, strings, numbers (as Double), booleans, null. */
internal object MiniJson {
    fun parse(text: String): Any? {
        val p = Parser(text)
        val v = p.value()
        p.skipWs()
        require(p.i == text.length) { "Trailing data" }
        return v
    }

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

    private class Parser(val s: String) {
        var i = 0

        fun skipWs() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        fun value(): Any? {
            skipWs()
            require(i < s.length) { "Unexpected end" }
            return when (s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> number()
            }
        }

        private fun literal(word: String, v: Any?): Any? {
            require(s.startsWith(word, i)) { "Bad literal at $i" }
            i += word.length
            return v
        }

        private fun number(): Double {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            return s.substring(start, i).toDouble()
        }

        private fun str(): String {
            i++
            val sb = StringBuilder()
            while (true) {
                require(i < s.length) { "Unterminated string" }
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()

                    '\\' -> {
                        val e = s[i++]
                        when (e) {
                            'n' -> sb.append('\n')

                            't' -> sb.append('\t')

                            'r' -> sb.append('\r')

                            'b' -> sb.append('\b')

                            'f' -> sb.append('\u000c')

                            'u' -> {
                                sb.append(s.substring(i, i + 4).toInt(HEX).toChar())
                                i += 4
                            }

                            else -> sb.append(e)
                        }
                    }

                    else -> sb.append(c)
                }
            }
        }

        private fun arr(): List<Any?> {
            i++
            val out = mutableListOf<Any?>()
            skipWs()
            if (s.getOrNull(i) == ']') return out.also { i++ }
            while (true) {
                out.add(value())
                skipWs()
                when (s.getOrNull(i++)) {
                    ',' -> continue
                    ']' -> return out
                    else -> error("Bad array at $i")
                }
            }
        }

        private fun obj(): Map<String, Any?> {
            i++
            val out = LinkedHashMap<String, Any?>()
            skipWs()
            if (s.getOrNull(i) == '}') return out.also { i++ }
            while (true) {
                skipWs()
                val key = str()
                skipWs()
                require(s.getOrNull(i++) == ':') { "Missing colon at $i" }
                out[key] = value()
                skipWs()
                when (s.getOrNull(i++)) {
                    ',' -> continue
                    '}' -> return out
                    else -> error("Bad object at $i")
                }
            }
        }

        companion object {
            const val HEX = 16
        }
    }
}

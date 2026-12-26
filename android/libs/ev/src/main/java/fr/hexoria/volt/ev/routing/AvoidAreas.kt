package fr.hexoria.volt.ev.routing

import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.io.File
import java.io.IOException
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

    /** No area when the file is absent, damaged or cannot be read. */
    fun read(file: File, onUnreadable: (IOException) -> Unit = {}): List<AvoidZone> =
        SharedSettingFile.read(file, onUnreadable)?.let(::parse).orEmpty()

    @Throws(IOException::class)
    fun write(file: File, zones: List<AvoidZone>) = SharedSettingFile.write(file, toJson(zones))

    fun parse(json: String): List<AvoidZone> {
        val root = runCatching { MiniJson.parseDoubles(json) }.getOrNull() as? Map<*, *> ?: return emptyList()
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

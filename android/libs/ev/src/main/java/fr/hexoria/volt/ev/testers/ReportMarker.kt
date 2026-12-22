package fr.hexoria.volt.ev.testers

import fr.hexoria.volt.ev.telemetry.Json
import fr.hexoria.volt.ev.voice.natural.MiniJson

/**
 * A moment flagged with one tap while driving, to be described once stopped. It stays on the phone: [place] leaves
 * only if the tester says so on the report, and a marker never described is dropped after [KEEP_MS].
 */
data class ReportMarker(val timeMs: Long, val context: Map<String, Any?>, val place: Map<String, Any?>) {
    companion object {
        const val MAX = 20
        const val KEEP_MS = 7 * 24 * 60 * 60_000L

        fun encode(markers: List<ReportMarker>): String = Json.write(
            markers.takeLast(MAX).map { mapOf("t" to it.timeMs, "context" to it.context, "place" to it.place) },
        )

        fun decode(s: String?, nowMs: Long): List<ReportMarker> {
            val list = runCatching { MiniJson.parse(s.orEmpty()) as List<*> }.getOrNull().orEmpty()
            return list.mapNotNull { x ->
                val m = x as? Map<*, *> ?: return@mapNotNull null
                val t = (m["t"] as? Number)?.toLong() ?: return@mapNotNull null
                ReportMarker(t, fields(m["context"]), fields(m["place"])).takeIf { nowMs - t < KEEP_MS }
            }
        }

        private fun fields(v: Any?): Map<String, Any?> = (v as? Map<*, *>).orEmpty().entries.associate {
            it.key.toString() to it.value
        }
    }
}

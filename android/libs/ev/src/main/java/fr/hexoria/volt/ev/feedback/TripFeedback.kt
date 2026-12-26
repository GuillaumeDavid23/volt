package fr.hexoria.volt.ev.feedback

import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.util.Locale

/** How the trip went, in the driver's words (A3-12). */
enum class TripRating { GOOD, MIXED, BAD }

/** What a remark is about, so the driver's notes can be sorted without reading them all. */
enum class TripTopic { ROUTE, BATTERY, CHARGING, GUIDANCE, COST, APP }

/**
 * One local trip feedback. Kept on the phone only (privacy by default): no position, no address, only what the
 * driver chose to say and the trip's size, so it can be shared by hand with the maintainer if the driver wants.
 */
data class TripFeedback(
    val timeMs: Long,
    val durationMin: Int,
    val distanceKm: Double?,
    val vehicle: String?,
    val rating: TripRating,
    val topics: Set<TripTopic> = emptySet(),
    val comment: String = "",
    val chargeStops: Int = 0,
)

/** When to ask, and how a feedback is stored: one JSON object per line, readable and appendable. */
object TripFeedbackFile {
    const val FILE_NAME = "volt_trip_feedback.jsonl"

    /** A trip shorter than this is a test or a manoeuvre: the driver is not asked. */
    const val MIN_GUIDED_MIN = 5

    @JvmStatic
    fun worthAsking(guidedMs: Long): Boolean = guidedMs >= MIN_GUIDED_MIN * MS_PER_MIN

    @JvmStatic
    fun line(f: TripFeedback): String = buildString {
        append("{\"t\":").append(f.timeMs)
        append(",\"min\":").append(f.durationMin)
        f.distanceKm?.let { append(",\"km\":").append(String.format(Locale.ROOT, "%.1f", it)) }
        f.vehicle?.let { append(",\"vehicle\":").append(MiniJson.quote(it)) }
        append(",\"rating\":").append(MiniJson.quote(f.rating.name))
        append(",\"topics\":[").append(f.topics.joinToString(",") { MiniJson.quote(it.name) }).append(']')
        append(",\"comment\":").append(MiniJson.quote(f.comment))
        append(",\"charges\":").append(f.chargeStops)
        append('}')
    }

    /** Null for a line that is not a feedback (truncated write, other version): the others still load. */
    @JvmStatic
    fun parse(line: String): TripFeedback? = runCatching {
        val m = MiniJson.parseDoubles(line) as Map<*, *>
        TripFeedback(
            timeMs = (m["t"] as Double).toLong(),
            durationMin = (m["min"] as Double).toInt(),
            distanceKm = m["km"] as? Double,
            vehicle = m["vehicle"] as? String,
            rating = TripRating.valueOf(m["rating"] as String),
            topics = (m["topics"] as? List<*>).orEmpty()
                .mapNotNull { t -> TripTopic.entries.firstOrNull { it.name == t } }.toSet(),
            comment = m["comment"] as? String ?: "",
            chargeStops = (m["charges"] as? Double)?.toInt() ?: 0,
        )
    }.getOrNull()

    @JvmStatic
    fun parseAll(text: String): List<TripFeedback> = text.lineSequence().filter { it.isNotBlank() }
        .mapNotNull(::parse).toList()

    private const val MS_PER_MIN = 60_000L
}

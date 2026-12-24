package fr.hexoria.volt.ev.testers

import fr.hexoria.volt.ev.telemetry.Json
import fr.hexoria.volt.ev.voice.natural.MiniJson

/** An optional thing to try, proposed when the car is stopped only. */
data class TesterMission(val id: String, val title: String, val body: String)

/** What the server says about this phone's access. */
data class TesterProfile(
    val name: String,
    val channel: String,
    /** Versions the server holds back for this phone. It can only withhold: the signed manifest decides the rest. */
    val held: Set<Long>,
    val missions: List<TesterMission>,
) {
    fun encode(): String = Json.write(
        mapOf(
            "name" to name,
            "channel" to channel,
            "held" to held,
            "missions" to missions.map { mapOf("id" to it.id, "title" to it.title, "body" to it.body) },
        ),
    )

    companion object {
        fun of(m: Map<*, *>): TesterProfile = TesterProfile(
            m["name"] as? String ?: "",
            m["channel"] as? String ?: "",
            (m["held"] as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toLong() }.toSet(),
            (m["missions"] as? List<*>).orEmpty().mapNotNull { x ->
                val e = x as? Map<*, *> ?: return@mapNotNull null
                TesterMission(
                    e["id"] as? String ?: return@mapNotNull null,
                    e["title"] as? String ?: "",
                    e["body"] as? String ?: "",
                )
            },
        )

        fun decode(s: String?): TesterProfile? = runCatching {
            of(MiniJson.parse(s.orEmpty()) as Map<*, *>)
        }.getOrNull()
    }
}

/** The access of one phone, given once at enrolment; it opens no telemetry. [key] must be stored encrypted. */
class TesterAccess(val device: String, val key: String, val profile: TesterProfile, val user: UserProfile?) {
    /** Never the secrets, even in a log. */
    override fun toString(): String = "TesterAccess(device=$device)"
}

enum class ReportCategory(val id: String) {
    ROUTE("route"),
    EXIT("exit"),
    BLOCKED_ROAD("blocked_road"),
    DESTINATION("destination"),
    CHARGING("charging"),
    RANGE("range"),
    VOICE("voice"),
    DISPLAY("display"),
    SUGGESTION("suggestion"),
    OTHER("other"),
}

enum class ReportSource(val id: String) { FORM("form"), MARKER("marker"), TRIP("trip") }

/**
 * A tester's report. [context] is exactly what the preview showed before sending; nothing is added afterwards. To be
 * made only once its author agreed to send this very report, picture included, on a text of version [CONSENT_TEXT].
 */
data class TesterReport(
    val id: String,
    val timeMs: Long,
    val category: ReportCategory,
    val source: ReportSource,
    val comment: String,
    val context: Map<String, Any?>,
    val versionCode: Int,
) {
    fun json(screenshotBase64: String? = null): String = Json.write(
        linkedMapOf<String, Any?>(
            "id" to id,
            "t" to timeMs,
            "category" to category.id,
            "source" to source.id,
            "comment" to comment.take(MAX_COMMENT),
            "context" to context,
            "version_code" to versionCode,
            "consent" to CONSENT_TEXT,
        ).apply { screenshotBase64?.let { put("screenshot_b64", it) } },
    )

    companion object {
        const val MAX_COMMENT = 2_000

        /** Raised when what the agreement says changes; the server keeps it with the report. */
        const val CONSENT_TEXT = 1
    }
}

/** A report already received, and what became of it. */
data class SentReport(
    val id: String,
    val timeMs: Long,
    val category: ReportCategory,
    val comment: String,
    val status: String,
    val answer: String?,
    val fixedIn: Long?,
) {
    companion object {
        fun list(value: Any?): List<SentReport> = (value as? List<*>).orEmpty().mapNotNull { x ->
            val m = x as? Map<*, *> ?: return@mapNotNull null
            SentReport(
                m["id"] as? String ?: return@mapNotNull null,
                (m["t"] as? Number)?.toLong() ?: return@mapNotNull null,
                ReportCategory.entries.firstOrNull { it.id == m["category"] } ?: ReportCategory.OTHER,
                m["comment"] as? String ?: "",
                m["status"] as? String ?: "new",
                m["answer"] as? String,
                (m["fixed_in"] as? Number)?.toLong(),
            )
        }
    }
}

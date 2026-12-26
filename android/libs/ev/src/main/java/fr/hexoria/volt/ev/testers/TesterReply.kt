package fr.hexoria.volt.ev.testers

import fr.hexoria.volt.ev.voice.natural.MiniJson

/** What came back from the tester server. */
sealed interface TesterReply {
    /** [text] is the answer as received, for a person who asks for their data. */
    class Ok(val value: Any?, val text: String = "") : TesterReply

    /** The server said no: [error] is one of its short codes (`unknown_code`, `expired`, `no_access`...). */
    data class Refused(val status: Int, val error: String) : TesterReply

    /** No answer, or a server in trouble: try later, nothing is lost. */
    data object Unreachable : TesterReply

    companion object {
        private const val HTTP_OK = 200
        private const val HTTP_SERVER_ERROR = 500

        fun of(status: Int, text: String): TesterReply {
            val value = runCatching { MiniJson.parse(text) }.getOrNull()
            return when {
                status == HTTP_OK && value != null -> Ok(value, text)

                // A portal page, a proxy or a server in trouble is not a refusal: keep the access and what is waiting.
                status >= HTTP_SERVER_ERROR || value !is Map<*, *> || value["error"] !is String -> Unreachable

                else -> Refused(status, value["error"] as String)
            }
        }
    }
}

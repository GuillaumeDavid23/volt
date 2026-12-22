package fr.hexoria.volt.ev.testers

/** What came back from the tester server. */
sealed interface TesterReply {
    /** [text] is the answer as received, for a person who asks for their data. */
    class Ok(val value: Any?, val text: String = "") : TesterReply

    /** The server said no: [error] is one of its short codes (`unknown_code`, `expired`, `no_access`...). */
    data class Refused(val status: Int, val error: String) : TesterReply

    /** No answer, or a server in trouble: try later, nothing is lost. */
    data object Unreachable : TesterReply
}

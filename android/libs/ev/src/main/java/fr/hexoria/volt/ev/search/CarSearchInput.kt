package fr.hexoria.volt.ev.search

/**
 * The search text of the car screen, as the Android Auto host reports it (typed when parked, dictated while driving).
 * The host owns the field, and each template VoltNav sends carries a text for it: sending one while the driver is
 * still speaking or typing may end their input. This class decides which host text counts and when the screen may be
 * redrawn. Times come from a monotonic clock.
 */
class CarSearchInput @JvmOverloads constructor(
    initialText: String = "",
    private val quietMs: Long = DEFAULT_QUIET_MS,
    private val echoMs: Long = DEFAULT_ECHO_MS,
) {
    /** The text to search, and to send back to the host with every template. */
    var text: String = initialText
        private set

    private var typedAtMs: Long? = null
    private var submittedAtMs: Long? = null

    /** The host reports an unfinished text. @return whether [text] changed. */
    fun onTextChanged(newText: String, nowMs: Long): Boolean {
        if (newText == text) return false
        if (newText.isBlank() && isEchoOfSubmit(nowMs)) return false
        text = newText
        typedAtMs = nowMs
        submittedAtMs = null
        return true
    }

    /** The host reports the final text. A blank one keeps the text received just before. */
    fun onSubmitted(finalText: String, nowMs: Long) {
        if (finalText.isNotBlank()) text = finalText
        typedAtMs = null
        submittedAtMs = nowMs
    }

    /** How long to wait at [nowMs] before a new template may be sent: 0 unless the driver is still entering text. */
    fun refreshDelayMs(nowMs: Long): Long {
        val typed = typedAtMs ?: return 0
        return (quietMs - (nowMs - typed)).coerceIn(0, quietMs)
    }

    /** A host may empty its field right after a dictation: that is not the driver clearing the search. */
    private fun isEchoOfSubmit(nowMs: Long): Boolean = submittedAtMs?.let { nowMs - it < echoMs } ?: false

    companion object {
        const val DEFAULT_QUIET_MS = 1000L
        const val DEFAULT_ECHO_MS = 1500L
    }
}

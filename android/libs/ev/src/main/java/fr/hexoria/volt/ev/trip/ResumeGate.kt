package fr.hexoria.volt.ev.trip

/**
 * « Start » of a trip taken up: closed while its position, route and charges are still being worked out, so that no
 * planned charge is lost, but never for ever. Once the same wait has lasted [PATIENCE_MS], the driver may leave
 * anyway, told what is not checked.
 */
class ResumeGate {
    enum class Answer { OPEN, WAIT, ANYWAY }

    private var sinceMs: Long? = null

    /** [pending]: something of the trip is still being worked out at [nowMs] (a clock that never goes back). */
    fun look(pending: Boolean, nowMs: Long): Answer {
        if (!pending) {
            sinceMs = null
            return Answer.OPEN
        }
        val since = sinceMs ?: nowMs.also { sinceMs = it }
        return if (nowMs - since >= PATIENCE_MS) Answer.ANYWAY else Answer.WAIT
    }

    /** Another trip is taken up: its own wait. */
    fun reset() {
        sinceMs = null
    }

    companion object {
        /** Longer than a long trip takes to be prepared on a phone. */
        const val PATIENCE_MS = 60_000L
    }
}

package fr.hexoria.volt.ev.ask

/**
 * How long the waiting question may cover the map of a car screen (Android Auto, CarPlay). Each question gets one
 * alert: new figures, a new route or a car that connects again do not bring it back once it is closed or timed out.
 * It comes back when the driver answered and is asked again, when it becomes critical, after a long absence, or on
 * another trip.
 * Without an answer the question goes on waiting on the phone and on the car's vehicle screen. Main thread only.
 *
 * @param clock monotonic, in milliseconds.
 */
class QuestionAlert(private val board: DriverQuestionBoard, private val clock: () -> Long) {
    private class Shown(val critical: Boolean, val answers: Int, var endMs: Long) {
        var goneAtMs: Long? = null
    }

    private val shown = HashMap<String, Shown>()

    init {
        board.addListener(::noteGone)
    }

    /** Time left for the alert of [DriverQuestionBoard.current], 0 when it must not be shown. Starts its time. */
    fun timeLeftMs(): Long {
        val question = board.current ?: return 0
        val now = clock()
        val last = shown[question.id]
        val alert = if (last == null || isNew(question, last, now)) {
            Shown(question.critical, board.answers(question.id), now + DURATION_MS).also { shown[question.id] = it }
        } else {
            last
        }
        alert.goneAtMs = null
        return (alert.endMs - now).coerceAtLeast(0)
    }

    /** The driver closed the alert of the question [id], or its time is over. */
    fun closed(id: String) {
        shown[id]?.endMs = clock()
    }

    /** The trip the question [id] was about is over: the same question on the next one is a new one. */
    fun forget(id: String) {
        shown.remove(id)
    }

    private fun isNew(question: DriverQuestion, last: Shown, now: Long): Boolean =
        board.answers(question.id) != last.answers || (question.critical && !last.critical) ||
            last.goneAtMs?.let { now - it >= FORGOTTEN_MS } ?: false

    private fun noteGone() {
        val current = board.current?.id
        shown.forEach { (id, alert) ->
            if (id == current) return@forEach
            if (alert.goneAtMs == null) alert.goneAtMs = clock()
        }
    }

    companion object {
        const val DURATION_MS = 30_000L

        /** Withdrawn this long, the same question is about a new situation. */
        const val FORGOTTEN_MS = 600_000L
    }
}

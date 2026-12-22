package fr.hexoria.volt.ev.feedback

/**
 * When to ask « Comment s'est passé votre trajet ? »: not after every trip. The first guided trip, then every few days,
 * sooner after a trip that went visibly wrong, and less and less when the driver does not answer.
 */
object TripPromptPolicy {
    data class State(val lastAskedMs: Long = 0L, val ignored: Int = 0)

    /** [markers]: moments the driver flagged on the way, which deserve a question whatever the calendar says. */
    fun shouldAsk(state: State, nowMs: Long, guidedMs: Long, recalculations: Int, markers: Int): Boolean {
        if (markers > 0) return true
        if (!TripFeedbackFile.worthAsking(guidedMs)) return false
        if (state.lastAskedMs <= 0L || state.lastAskedMs > nowMs) return true
        val since = nowMs - state.lastAskedMs
        val rest = REST_DAYS.getOrElse(state.ignored) { REST_DAYS.last() } * DAY_MS
        val troubled = recalculations >= MANY_RECALCULATIONS && state.ignored == 0
        return since >= if (troubled) DAY_MS else rest
    }

    fun asked(state: State, nowMs: Long, answered: Boolean) =
        State(nowMs, if (answered) 0 else (state.ignored + 1).coerceAtMost(REST_DAYS.lastIndex))

    const val MANY_RECALCULATIONS = 4
    private const val DAY_MS = 24 * 60 * 60_000L
    private val REST_DAYS = listOf(4L, 10L, 30L)
}

package fr.hexoria.volt.ev.search

/** What the screen knows when a search starts, for the online search question. */
data class ConsentState(
    val asked: Boolean,
    val enabled: Boolean,
    val configured: Boolean,
    val online: Boolean,
    val guiding: Boolean,
)

/**
 * When the phone asks whether to search on the Internet too (docs/volt/ONLINE_SEARCH.md). Once only, at the first
 * search made with a network while the service is configured, never while guiding. Nothing is sent before the
 * answer: a question closed without a choice, like « Rester hors ligne », leaves the search offline for good.
 */
object OnlineSearchConsent {
    fun shouldAsk(query: String, state: ConsentState): Boolean {
        val due = !state.asked && !state.enabled && state.configured && !state.guiding
        return due && OnlineSearchPolicy.shouldAskAtStart(query, enabled = true, online = state.online)
    }
}

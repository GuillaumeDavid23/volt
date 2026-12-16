package fr.hexoria.volt.ev.voice

/**
 * Bookkeeping of the utterances sent to one TTS engine, single-threaded. Engines report on their own
 * threads and sometimes late (after a timeout, a stop or the end of the session); each method returns
 * true only when the event must be reported, so that:
 * - an utterance ends exactly once (done, error or timeout), whatever arrives afterwards;
 * - a start timeout only fails an utterance that has not started yet;
 * - nothing is reported for an unknown id, after [cancelAll] or after [close].
 */
class UtteranceTracker {
    private val started = HashMap<String, Boolean>()
    private val withAudio = HashSet<String>()
    private var closed = false

    val isEmpty: Boolean get() = started.isEmpty()

    fun isPending(id: String) = id in started

    /** False if closed or the id is already in use: the caller must not send the utterance. */
    fun begin(id: String): Boolean {
        if (closed || id in started) return false
        started[id] = false
        return true
    }

    fun onStart(id: String): Boolean {
        if (started[id] != false) return false
        started[id] = true
        return true
    }

    fun onAudio(id: String): Boolean = id in started && withAudio.add(id)

    fun onDone(id: String): Boolean = end(id)

    fun onError(id: String): Boolean = end(id)

    fun onStartTimeout(id: String): Boolean = started[id] == false && end(id)

    fun onTotalTimeout(id: String): Boolean = end(id)

    /** Forgets every pending utterance; returns them so their timers can be removed. */
    fun cancelAll(): Set<String> {
        val ids = started.keys.toSet()
        started.clear()
        withAudio.clear()
        return ids
    }

    fun close(): Set<String> {
        closed = true
        return cancelAll()
    }

    private fun end(id: String): Boolean {
        if (started.remove(id) == null) return false
        withAudio.remove(id)
        return true
    }
}

/** Whether a voice can speak with no connection. Only [OFFLINE] voices are used during navigation. */
enum class VoiceAvailability {
    OFFLINE,
    NETWORK,
    NOT_INSTALLED,
    ;

    companion object {
        // Values of TextToSpeech.Engine.KEY_FEATURE_*.
        const val FEATURE_NOT_INSTALLED = "notInstalled"
        const val FEATURE_NETWORK = "networkTts"
        const val FEATURE_EMBEDDED = "embeddedTts"

        /**
         * Engines report a voice's needs through [networkRequired] and its features; data not yet downloaded
         * is flagged by a feature. A voice that only advertises network synthesis is treated as network.
         */
        fun of(networkRequired: Boolean, features: Set<String>?): VoiceAvailability {
            val f = features.orEmpty()
            return when {
                FEATURE_NOT_INSTALLED in f -> NOT_INSTALLED
                networkRequired -> NETWORK
                FEATURE_NETWORK in f && FEATURE_EMBEDDED !in f -> NETWORK
                else -> OFFLINE
            }
        }
    }
}

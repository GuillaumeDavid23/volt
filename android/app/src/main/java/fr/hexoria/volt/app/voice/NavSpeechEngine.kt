package fr.hexoria.volt.app.voice

import fr.hexoria.volt.ev.voice.SynthesisOutcome

/**
 * What the navigation voice needs from a speech engine, whatever it is: an installed Android engine
 * ([TtsEngineSession], option E) today, the built-in VoltNav Natural engine later. [VoltNavVoice] only speaks
 * through this interface, so a new engine plugs in without touching the queue, the fallback or the focus.
 *
 * Contract: callbacks on the main thread; each accepted utterance ends exactly once ([Callbacks.onUtteranceDone]
 * or [Callbacks.onUtteranceFailed], including a timeout); nothing is reported after [cancelAll] or [close].
 * On failure the navigation voice falls back to the Android system voice.
 */
interface NavSpeechEngine {
    interface Callbacks {
        /** The engine reports it started speaking (software event, not an acoustic measurement). */
        fun onUtteranceStart(id: String) = Unit

        fun onFirstAudio(id: String) = Unit

        fun onUtteranceDone(id: String)

        fun onUtteranceFailed(id: String, outcome: SynthesisOutcome)
    }

    /** Engine identifier shown in the trip summary (package name, or "voltnav-natural"). */
    val engineId: String?

    val isReady: Boolean

    /** Time the engine took to become ready, -1 if unknown. */
    val coldStartMs: Long

    /** The last sentence was heard in pieces: the phone does not synthesize as fast as it speaks. */
    val tooSlow: Boolean get() = false

    /** Speaks [text] with the navigation audio attributes. False, reporting nothing, if refused. */
    fun speak(text: String, id: String, volume: Float, startTimeoutMs: Long, totalTimeoutMs: Long): Boolean

    /** Short silence that wakes a Bluetooth sink put to sleep by music. */
    fun playSilence(ms: Long, id: String): Boolean

    fun cancelAll()

    fun close()
}

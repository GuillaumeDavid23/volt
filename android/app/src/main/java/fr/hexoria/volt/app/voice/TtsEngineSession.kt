package fr.hexoria.volt.app.voice

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import fr.hexoria.volt.ev.voice.SynthesisOutcome
import fr.hexoria.volt.ev.voice.UtteranceTracker
import java.io.File

/**
 * One connection to an installed TTS engine (option E, docs/volt/VOICE.md), used by the voice lab and by
 * navigation. Guarantees, all callbacks being delivered on the main thread:
 * - init reports [Listener.onReady] or [Listener.onInitFailed] exactly once, failing after [initTimeoutMs];
 * - each utterance ends exactly once, by [Listener.onUtteranceDone] or [Listener.onUtteranceFailed]
 *   (engine error, no start in time, or too long); the engine is stopped on a timeout;
 * - nothing is reported after [close] or for an utterance already ended (late engine callbacks).
 */
class TtsEngineSession(
    context: Context,
    /** null = system default engine. */
    val enginePackage: String?,
    private val listener: Listener,
    private val initTimeoutMs: Long = INIT_TIMEOUT_MS,
) : NavSpeechEngine {
    interface Listener : NavSpeechEngine.Callbacks {
        fun onReady(session: TtsEngineSession)

        fun onInitFailed(session: TtsEngineSession)
    }

    enum class State { INITIALIZING, READY, FAILED, CLOSED }

    private val main = Handler(Looper.getMainLooper())
    private val createdAt = SystemClock.elapsedRealtime()
    private val tracker = UtteranceTracker()
    private val timers = HashMap<String, MutableList<Runnable>>()

    var state = State.INITIALIZING
        private set
    override var coldStartMs = -1L
        private set
    val tts: TextToSpeech

    init {
        val onInit = TextToSpeech.OnInitListener { status ->
            main.post { settleInit(status == TextToSpeech.SUCCESS) }
        }
        tts = if (enginePackage == null) {
            TextToSpeech(context.applicationContext, onInit)
        } else {
            TextToSpeech(context.applicationContext, onInit, enginePackage)
        }
        tts.setOnUtteranceProgressListener(Progress())
        main.postDelayed({ settleInit(false) }, initTimeoutMs)
    }

    override val isReady: Boolean get() = state == State.READY

    override val engineId: String? get() = enginePackage

    /** Package that really answered (the system may substitute the default engine). */
    val actualEngine: String? get() = if (isReady) runCatching { tts.defaultEngine }.getOrNull() else null

    private fun settleInit(success: Boolean) {
        if (state != State.INITIALIZING) return
        coldStartMs = SystemClock.elapsedRealtime() - createdAt
        if (success) {
            state = State.READY
            listener.onReady(this)
        } else {
            Log.w(TAG, "Engine $enginePackage failed to start")
            state = State.FAILED
            listener.onInitFailed(this)
        }
    }

    /**
     * Speaks [text]. Fails the utterance if it has not started after [startTimeoutMs] or not ended after
     * [totalTimeoutMs]. Returns false, reporting nothing, if the engine refused the request.
     */
    fun speak(text: String, id: String, params: Bundle, startTimeoutMs: Long, totalTimeoutMs: Long): Boolean {
        if (!isReady || !tracker.begin(id)) return false
        val ok = runCatching { tts.speak(text, TextToSpeech.QUEUE_ADD, params, id) }.getOrDefault(TextToSpeech.ERROR)
        if (ok != TextToSpeech.SUCCESS) {
            tracker.onError(id)
            return false
        }
        schedule(id, totalTimeoutMs) { tracker.onTotalTimeout(id) }
        schedule(id, startTimeoutMs) { tracker.onStartTimeout(id) }
        return true
    }

    override fun speak(text: String, id: String, volume: Float, startTimeoutMs: Long, totalTimeoutMs: Long): Boolean {
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume) }
        return speak(text, id, params, startTimeoutMs, totalTimeoutMs)
    }

    override fun playSilence(ms: Long, id: String): Boolean = isReady &&
        runCatching { tts.playSilentUtterance(ms, TextToSpeech.QUEUE_ADD, id) }.getOrNull() == TextToSpeech.SUCCESS

    /** Synthesizes [text] into [file] without playing it, failing after [timeoutMs]. */
    fun synthesizeToFile(text: String, file: File, id: String, timeoutMs: Long): Boolean {
        if (!isReady || !tracker.begin(id)) return false
        val ok = runCatching { tts.synthesizeToFile(text, Bundle(), file, id) }.getOrDefault(TextToSpeech.ERROR)
        if (ok != TextToSpeech.SUCCESS) {
            tracker.onError(id)
            return false
        }
        schedule(id, timeoutMs) { tracker.onTotalTimeout(id) }
        return true
    }

    /** Stops every utterance; none of them reports anything afterwards. */
    override fun cancelAll() {
        tracker.cancelAll().forEach { clearTimers(it) }
        if (isReady) runCatching { tts.stop() }
    }

    override fun close() {
        if (state == State.CLOSED) return
        cancelAll()
        tracker.close()
        state = State.CLOSED
        main.removeCallbacksAndMessages(null)
        runCatching { tts.shutdown() }
    }

    private fun schedule(id: String, delayMs: Long, expire: () -> Boolean) {
        val r = Runnable {
            if (expire()) {
                clearTimers(id)
                Log.w(TAG, "Utterance $id timed out on $enginePackage")
                // Stop the engine so it cannot start this text after the system voice took over (no double
                // instruction); utterances are sent one at a time, so nothing else is cut.
                runCatching { tts.stop() }
                listener.onUtteranceFailed(id, SynthesisOutcome.TIMEOUT)
            }
        }
        timers.getOrPut(id) { mutableListOf() } += r
        main.postDelayed(r, delayMs)
    }

    private fun clearTimers(id: String) {
        timers.remove(id)?.forEach { main.removeCallbacks(it) }
    }

    private inner class Progress : UtteranceProgressListener() {
        override fun onStart(id: String) = post(id) {
            if (tracker.onStart(id)) listener.onUtteranceStart(id)
        }

        override fun onAudioAvailable(id: String, audio: ByteArray) = post(id) {
            if (tracker.onAudio(id)) listener.onFirstAudio(id)
        }

        override fun onDone(id: String) = post(id) {
            if (tracker.onDone(id)) {
                clearTimers(id)
                listener.onUtteranceDone(id)
            }
        }

        @Deprecated("Required override")
        override fun onError(id: String) = post(id) { failed(id) }

        override fun onError(id: String, errorCode: Int) = post(id) { failed(id) }

        override fun onStop(id: String, interrupted: Boolean) = post(id) { failed(id) }

        private fun failed(id: String) {
            if (tracker.onError(id)) {
                clearTimers(id)
                listener.onUtteranceFailed(id, SynthesisOutcome.ERROR)
            }
        }

        private inline fun post(id: String?, crossinline block: () -> Unit) {
            if (id == null) return
            main.post { if (state == State.READY) block() }
        }
    }

    companion object {
        private const val TAG = "VoltTts"
        const val INIT_TIMEOUT_MS = 10_000L
    }
}

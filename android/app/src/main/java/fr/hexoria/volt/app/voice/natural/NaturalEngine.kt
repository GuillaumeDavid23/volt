package fr.hexoria.volt.app.voice.natural

import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import fr.hexoria.volt.app.voice.NavAudioFocus
import fr.hexoria.volt.app.voice.NavSpeechEngine
import fr.hexoria.volt.ev.voice.PlaybackWatch
import fr.hexoria.volt.ev.voice.SynthesisOutcome
import fr.hexoria.volt.ev.voice.UtteranceTracker
import fr.hexoria.volt.ev.voice.natural.FrenchNumbers
import fr.hexoria.volt.ev.voice.natural.GenerationEnd
import fr.hexoria.volt.ev.voice.natural.GenerationStats
import fr.hexoria.volt.ev.voice.natural.NaturalConfig
import fr.hexoria.volt.ev.voice.natural.NaturalGenerator
import fr.hexoria.volt.ev.voice.natural.NaturalPack
import fr.hexoria.volt.ev.voice.natural.NaturalPacks
import fr.hexoria.volt.ev.voice.natural.NaturalText
import fr.hexoria.volt.ev.voice.natural.UnigramTokenizer
import fr.hexoria.volt.ev.voice.natural.VoiceState
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * VoltNav Natural, the built-in neural voice (Pocket TTS on ONNX Runtime), as a [NavSpeechEngine]. Experimental,
 * off by default; the navigation voice falls back to the system voice on any failure reported here.
 *
 * Threads: callbacks on the main thread; loading and synthesis on one background thread; audio through an
 * [AudioTrack] in streaming mode with the navigation attributes, so playback starts after the first 80 ms frame.
 * Events are real, not estimated: start = the track's playback head has moved; end = the head has reached the
 * last written frame; a head that stops in between = [SynthesisOutcome.STUCK].
 * [cancelAll] stops the synthesis at the next frame and flushes what is buffered.
 */
class NaturalEngine(
    private val dir: File,
    private val pack: NaturalPack,
    private val listener: Listener,
    private val threads: Int = OrtNaturalBackend.DEFAULT_THREADS,
    /** Refuses to start on a phone slower than this, measured on a silent sentence. Null: no measure (lab). */
    private val maxRealTimeFactor: Double? = null,
) : NavSpeechEngine {
    interface Listener : NavSpeechEngine.Callbacks {
        fun onReady(engine: NavSpeechEngine)

        fun onInitFailed(engine: NavSpeechEngine, reason: String)
    }

    private class Loaded(
        val config: NaturalConfig,
        val tokenizer: UnigramTokenizer,
        val text: NaturalText,
        val backend: OrtNaturalBackend,
        val generator: NaturalGenerator,
        val track: AudioTrack,
    )

    private val main = Handler(Looper.getMainLooper())

    // Ahead of the background work of the application. The threads of the ONNX sessions, created here, inherit it.
    private val thread = HandlerThread("voltnav-natural", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val worker = Handler(thread.looper)
    private val tracker = UtteranceTracker()
    private val timers = HashMap<String, MutableList<Runnable>>()

    // Bumped by cancelAll(): a synthesis whose generation number is stale stops at the next frame.
    private val generation = AtomicInteger()
    private val createdAt = SystemClock.elapsedRealtime()

    @Volatile private var loaded: Loaded? = null

    @Volatile private var closed = false

    // Worker thread only: what load() built, released by close() on the same thread. The main thread may never see
    // it (close() drops the pending callbacks), so releasing from there could leak the ONNX sessions (~110 MB).
    private var built: Loaded? = null

    // Main thread: the utterance being played and what is known of it.
    private var playing: String? = null
    private var progress = Progress(0)
    private var watch = PlaybackWatch(0)

    /** Written by the synthesis thread, read by [poll]: a busy main thread must not see it late. */
    private class Progress(@Volatile var written: Long) {
        @Volatile var complete = false
    }

    // Silence asked by playSilence() before the next utterance, played at its head (wakes a Bluetooth sink).
    private var pendingSilenceFrames = 0
    private var playingSilence = 0L

    override val tooSlow: Boolean get() = watch.tooSlow

    override var coldStartMs = -1L
        private set
    override val engineId: String get() = ENGINE_ID
    override val isReady: Boolean get() = loaded != null && !closed

    /** Duration of the last synthesis, first chunk and total, for the trip summary and the lab. */
    var lastFirstChunkMs = -1L
        private set
    var lastSynthesisMs = -1L
        private set
    var lastAudioSeconds = -1.0
        private set

    init {
        worker.post { load() }
    }

    private fun load() {
        val result = runCatching {
            require(Build.VERSION.SDK_INT >= MIN_SDK) { "Android 7 or later required" }
            val config = NaturalConfig.parse(File(dir, "model.json").readText())
            val tokenizer = UnigramTokenizer.fromTokenizerJson(File(dir, "tokenizer.json").readText())
            val voice = VoiceState.read(File(dir, VOICE_FILE).readBytes(), config)
            val files = GRAPHS.associateWith { NaturalPacks.graphFile(pack, it) }
            val backend = OrtNaturalBackend(dir, files, config, threads)
            Loaded(
                config,
                tokenizer,
                NaturalText(config.replaceCharacters, config.removeSemicolons),
                backend,
                NaturalGenerator(config, backend, voice),
                newTrack(config.sampleRate),
            ).also { built = it }
        }.mapCatching {
            maxRealTimeFactor?.let { max -> rehearse(it, max) }
            it
        }
        main.post {
            coldStartMs = SystemClock.elapsedRealtime() - createdAt
            result.onSuccess {
                // Closed meanwhile: close() releases it on the worker thread.
                if (!closed) {
                    loaded = it
                    listener.onReady(this)
                }
            }.onFailure {
                Log.w(TAG, "VoltNav Natural failed to load", it)
                if (!closed) listener.onInitFailed(this, it.message ?: it.javaClass.simpleName)
            }
        }
    }

    /** Synthesizes a sentence without playing it: the first real one starts warm, and a slow phone is known before. */
    private fun rehearse(l: Loaded, max: Double) {
        val prepared = l.text.prepare(REHEARSAL)
        val ids = l.tokenizer.encode(prepared.text)
        var best = Double.MAX_VALUE
        // The start of a trip (route, first images of the map) slows the first ones: the system voice speaks meanwhile.
        for (waitMs in REHEARSAL_WAITS_MS) {
            var left = waitMs
            while (left > 0 && !closed) {
                SystemClock.sleep(POLL_MS)
                left -= POLL_MS
            }
            if (closed) return
            var samples = 0L
            val stats = l.generator.generate(ids, prepared.framesAfterEos, { closed }) {
                samples += it.size
            }
            if (samples > 0) best = minOf(best, stats.totalMs * l.config.sampleRate / (samples * MS_PER_S.toDouble()))
            Log.i(TAG, "Rehearsal: real-time factor %.2f".format(Locale.ROOT, best))
            if (best <= max) return
        }
        check(closed) { "téléphone trop lent" }
    }

    private fun newTrack(sampleRate: Int): AudioTrack {
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val min = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        return AudioTrack.Builder()
            .setAudioAttributes(NavAudioFocus.ATTRIBUTES)
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(min, sampleRate * Float.SIZE_BYTES / 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    override fun speak(text: String, id: String, volume: Float, startTimeoutMs: Long, totalTimeoutMs: Long): Boolean {
        val l = loaded ?: return false
        if (closed || playing != null || !tracker.begin(id)) return false
        val silence = pendingSilenceFrames
        pendingSilenceFrames = 0
        val job = Job(text, id, volume, generation.get(), silence)
        startPlaying(id, job)
        schedule(id, totalTimeoutMs) { tracker.onTotalTimeout(id) }
        schedule(id, startTimeoutMs) { tracker.onStartTimeout(id) }
        worker.post { synthesize(l, job) }
        return true
    }

    /**
     * Synthesis alone, without playing (voice lab bench): playback writes block on the audio buffer, so only
     * this run gives the real synthesis time and real-time factor. [done] runs on the main thread with the
     * statistics and the audio length in seconds, or null if the synthesis failed.
     */
    fun measure(text: String, done: (GenerationStats?, Double) -> Unit) {
        val l = loaded ?: return done(null, -1.0)
        val gen = generation.get()
        worker.post {
            val result = runCatching {
                val prepared = l.text.prepare(FrenchNumbers.spell(text))
                var samples = 0L
                val stats = l.generator.generate(l.tokenizer.encode(prepared.text), prepared.framesAfterEos, {
                    gen != generation.get()
                }) { samples += it.size }
                stats to samples.toDouble() / l.config.sampleRate
            }
            result.exceptionOrNull()?.let { Log.e(TAG, "Measure failed", it) }
            main.post { result.fold({ done(it.first, it.second) }, { done(null, -1.0) }) }
        }
    }

    /** Queues [ms] of silence at the head of the next utterance; reports nothing for [id]. */
    override fun playSilence(ms: Long, id: String): Boolean {
        val l = loaded ?: return false
        if (closed || playing != null) return false
        pendingSilenceFrames = (l.config.sampleRate * ms / MS_PER_S).toInt()
        return true
    }

    private class Job(val text: String, val id: String, val volume: Float, val generation: Int, val silence: Int) {
        val progress = Progress(silence.toLong())
    }

    private fun synthesize(l: Loaded, job: Job) {
        val id = job.id
        val silence = job.silence
        val stale = { job.generation != generation.get() }
        if (stale()) return
        // Any ORT or audio failure ends the utterance in error: the navigation voice falls back to the system voice.
        runCatching {
            val prepared = l.text.prepare(FrenchNumbers.spell(job.text))
            val ids = l.tokenizer.encode(prepared.text)
            l.track.flush() // a frame of the previous sentence may have been written after its cancellation
            l.track.setVolume(job.volume.coerceIn(0f, 1f))
            l.track.play()
            if (silence > 0) l.track.write(FloatArray(silence), 0, silence, AudioTrack.WRITE_BLOCKING)
            var written = silence.toLong()
            val stats = l.generator.generate(ids, prepared.framesAfterEos, stale) { chunk ->
                l.track.write(chunk, 0, chunk.size, AudioTrack.WRITE_BLOCKING)
                written += chunk.size
                job.progress.written = written
            }
            job.progress.complete = true
            stats to written
        }.onSuccess { (stats, total) ->
            main.post {
                lastFirstChunkMs = stats.firstChunkMs
                lastSynthesisMs = stats.totalMs
                lastAudioSeconds = (total - silence).toDouble() / l.config.sampleRate
                if (playing != id) return@post
                if (stats.end == GenerationEnd.MAX_LENGTH) Log.w(TAG, "No end of speech for $id")
                if (stats.end == GenerationEnd.CANCELLED) finish(id, SynthesisOutcome.ERROR)
            }
        }.onFailure {
            Log.e(TAG, "Synthesis failed", it)
            main.post { finish(id, SynthesisOutcome.ERROR) }
        }
    }

    private fun startPlaying(id: String, job: Job) {
        playing = id
        playingSilence = job.silence.toLong()
        progress = job.progress
        watch = PlaybackWatch((loaded?.config?.sampleRate ?: 0) * END_MARGIN_MS / MS_PER_S)
        main.postDelayed(poll, POLL_MS)
    }

    /** Main-thread watch of the playback head: real start and real end of the audio. */
    private val poll = object : Runnable {
        override fun run() {
            val id = playing ?: return
            val track = loaded?.track ?: return
            val head = track.playbackHeadPosition.toLong() and UINT_MASK
            if (head > playingSilence && tracker.onStart(id)) listener.onUtteranceStart(id)
            val p = progress
            val complete = p.complete // read first: what is written is final once it is true
            val written = p.written
            if (written > playingSilence && tracker.onAudio(id)) listener.onFirstAudio(id)
            val now = SystemClock.elapsedRealtime()
            when (watch.onPoll(now, head - playingSilence, written - playingSilence, complete)) {
                PlaybackWatch.Verdict.FINISHED -> return finish(id, null)

                PlaybackWatch.Verdict.STUCK -> {
                    Log.w(TAG, "Utterance $id stuck at $head of $written frames")
                    generation.incrementAndGet()
                    return finish(id, SynthesisOutcome.STUCK)
                }

                PlaybackWatch.Verdict.PLAYING -> Unit
            }
            main.postDelayed(this, POLL_MS)
        }
    }

    /** Ends the current utterance: [outcome] null = done, otherwise failed. */
    private fun finish(id: String, outcome: SynthesisOutcome?) {
        if (playing != id) return
        stopTrack()
        val report = if (outcome == null) tracker.onDone(id) else tracker.onError(id)
        clearTimers(id)
        if (!report) return
        if (outcome == null) listener.onUtteranceDone(id) else listener.onUtteranceFailed(id, outcome)
    }

    private fun stopTrack() {
        playing = null
        main.removeCallbacks(poll)
        loaded?.track?.let {
            runCatching {
                it.pause()
                it.flush()
                it.stop()
            }
        }
    }

    override fun cancelAll() {
        generation.incrementAndGet()
        tracker.cancelAll().forEach { clearTimers(it) }
        stopTrack()
    }

    override fun close() {
        if (closed) return
        cancelAll()
        tracker.close()
        closed = true
        main.removeCallbacksAndMessages(null)
        loaded = null
        // After load() if it is still running: what it built is released whether or not the main thread saw it.
        worker.post {
            built?.let { release(it) }
            built = null
            thread.quitSafely()
        }
    }

    private fun release(l: Loaded) {
        runCatching { l.track.release() }
        runCatching { l.backend.close() }
    }

    private fun schedule(id: String, delayMs: Long, expire: () -> Boolean) {
        val r = Runnable {
            if (expire()) {
                Log.w(TAG, "Utterance $id timed out")
                // Stop the synthesis and the audio: the system voice takes over, never both at once.
                generation.incrementAndGet()
                clearTimers(id)
                if (playing == id) stopTrack()
                listener.onUtteranceFailed(id, SynthesisOutcome.TIMEOUT)
            }
        }
        timers.getOrPut(id) { mutableListOf() } += r
        main.postDelayed(r, delayMs)
    }

    private fun clearTimers(id: String) {
        timers.remove(id)?.forEach { main.removeCallbacks(it) }
    }

    companion object {
        private const val TAG = "VoltNatural"

        /** Reserved engine id of [fr.hexoria.volt.ev.voice.NavVoiceMode.NATURAL] for the built-in voice. */
        const val ENGINE_ID = "voltnav-natural"
        const val VOICE_FILE = "estelle.safetensors"
        val GRAPHS = listOf("text_embed", "lm_step", "flow", "mimi_decoder")
        const val MIN_SDK = 24
        private const val POLL_MS = 20L
        private const val MS_PER_S = 1000L
        private const val END_MARGIN_MS = 200L
        private const val REHEARSAL = "Dans trois cents mètres, tournez à droite."
        private val REHEARSAL_WAITS_MS = longArrayOf(0, 5_000, 10_000, 20_000, 30_000, 60_000)
        private const val UINT_MASK = 0xFFFFFFFFL
    }
}

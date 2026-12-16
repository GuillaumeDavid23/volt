package fr.hexoria.volt.ev.voice.natural

import java.util.Random
import kotlin.math.sqrt

/** The four ONNX graphs of a VoltNav Natural model. The app implements it with ONNX Runtime. */
interface NaturalBackend : AutoCloseable {
    class LmOutput(
        val hidden: FloatArray,
        val eosLogit: Float,
        val newKeys: List<FloatArray>,
        val newValues: List<FloatArray>,
    )

    class MimiOutput(
        val audio: FloatArray,
        val newKeys: List<FloatArray>,
        val newValues: List<FloatArray>,
        val convStates: List<FloatArray>,
    )

    /** `text_embed.onnx`: token ids to `[ids.size * dModel]` embeddings. */
    fun embedText(ids: IntArray): FloatArray

    /**
     * `lm_step.onnx` on [condRows] conditioning rows and [latent] (one latent frame, NaN for BOS) or none, over
     * the first `cache.length` positions of [cache]. Returns the keys and values of the new positions.
     */
    fun lmStep(cond: FloatArray, condRows: Int, latent: FloatArray?, cache: KvCache): LmOutput

    /** `flow.onnx`: one LSD step from time [s] to [t]. */
    fun flow(hidden: FloatArray, s: Float, t: Float, x: FloatArray): FloatArray

    /** `mimi_decoder.onnx` on one latent frame; [offset] is the absolute position of its first decoder step. */
    fun decode(latent: FloatArray, offset: Long, cache: KvCache, convStates: List<FloatArray>): MimiOutput
}

/** Why a generation ended. */
enum class GenerationEnd { END_OF_SPEECH, MAX_LENGTH, CANCELLED }

data class GenerationStats(val frames: Int, val end: GenerationEnd, val firstChunkMs: Long, val totalMs: Long)

/**
 * The Pocket TTS sampling loop (pocket-tts 4.0.1, MIT, © Kyutai: `_autoregressive_generation` and
 * `_decode_audio_worker`) over
 * [NaturalBackend], streamed frame by frame: one 80 ms chunk is handed to [NaturalGenerator.generate]'s sink as
 * soon as it is decoded, so playback can start after the first frame. Not thread-safe: one generation at a time.
 */
class NaturalGenerator(
    private val config: NaturalConfig,
    private val backend: NaturalBackend,
    private val voice: VoiceState,
    private val random: Random = Random(),
    private val clock: () -> Long = System::nanoTime,
) {
    private val lmCache = voice.newCache(config, voice.length + INITIAL_ROOM)

    fun generate(
        ids: IntArray,
        framesAfterEos: Int,
        isCancelled: () -> Boolean,
        sink: (FloatArray) -> Unit,
    ): GenerationStats {
        val start = clock()
        var firstChunk = -1L
        lmCache.truncate(voice.length)
        val emb = backend.embedText(ids)
        lmCache.append(backend.lmStep(emb, ids.size, null, lmCache))
        val mimiCache = KvCache(config.mimiLayers, config.mimiRow, config.mimiContext + config.mimiStepsPerLatent)
        var convStates = config.convStateShapes.map { FloatArray(it.fold(1) { a, b -> a * b }) }
        var latent = FloatArray(config.latentDim) { Float.NaN }
        val std = sqrt(config.temperature)
        var eosStep = -1
        var frames = 0
        val maxFrames = config.maxFrames(ids.size)

        // One latent frame: null to go on, or why the generation ends.
        fun frame(step: Int): GenerationEnd? {
            val out = backend.lmStep(FloatArray(0), 0, latent, lmCache)
            lmCache.append(out)
            if (eosStep < 0 && out.eosLogit > config.eosThreshold && step >= config.minFramesBeforeEos) eosStep = step
            if (eosStep >= 0 && step >= eosStep + framesAfterEos) return GenerationEnd.END_OF_SPEECH
            latent = sample(out.hidden, std)
            val decoded = backend.decode(latent, frames.toLong() * config.mimiStepsPerLatent, mimiCache, convStates)
            mimiCache.append(decoded.newKeys, decoded.newValues, config.mimiStepsPerLatent)
            mimiCache.keepLast(config.mimiContext)
            convStates = decoded.convStates
            if (frames == 0) fadeIn(decoded.audio)
            frames++
            if (isCancelled()) return GenerationEnd.CANCELLED
            sink(decoded.audio)
            if (firstChunk < 0) firstChunk = (clock() - start) / NANOS_PER_MS
            return null
        }

        var end: GenerationEnd? = null
        var step = 0
        while (end == null && step < maxFrames) {
            end = if (isCancelled()) GenerationEnd.CANCELLED else frame(step)
            step++
        }
        return GenerationStats(frames, end ?: GenerationEnd.MAX_LENGTH, firstChunk, (clock() - start) / NANOS_PER_MS)
    }

    private fun sample(hidden: FloatArray, std: Double): FloatArray {
        var x = FloatArray(config.latentDim) { (random.nextGaussian() * std).toFloat() }
        val n = config.lsdSteps
        for (i in 0 until n) {
            val v = backend.flow(hidden, i.toFloat() / n, (i + 1).toFloat() / n, x)
            x = FloatArray(x.size) { x[it] + v[it] / n }
        }
        return x
    }

    /** A fresh decoder state clicks in its first samples: Pocket TTS fades the first 5 ms in. */
    private fun fadeIn(audio: FloatArray) {
        val n = minOf(config.sampleRate / FADE_DIVISOR, audio.size)
        for (i in 0 until n) audio[i] *= i.toFloat() / (n - 1).coerceAtLeast(1)
    }

    private fun KvCache.append(out: NaturalBackend.LmOutput) {
        append(out.newKeys, out.newValues, out.newKeys[0].size / config.lmRow)
    }

    private companion object {
        const val INITIAL_ROOM = 512
        const val FADE_DIVISOR = 200
        const val NANOS_PER_MS = 1_000_000L
    }
}

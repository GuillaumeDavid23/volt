package fr.hexoria.volt.ev.voice

import java.util.Locale

/** Where an utterance's audio comes from. One utterance never mixes two sources. */
enum class SpeechSource { CACHE, NEURAL, SYSTEM, NONE }

/**
 * Learns how long the neural engine takes per character on this phone and predicts the next
 * synthesis with a safety factor. Starts pessimistic so the first instructions fall back to the
 * system voice instead of arriving late. Invalid samples are ignored.
 */
class SynthesisLatencyModel(initialMsPerChar: Double = 25.0, private val alpha: Double = 0.2) {
    var msPerChar: Double = initialMsPerChar
        private set

    fun record(chars: Int, elapsedMs: Long) {
        if (chars <= 0 || elapsedMs < 0) return
        msPerChar = (1 - alpha) * msPerChar + alpha * (elapsedMs.toDouble() / chars)
    }

    fun predictMs(chars: Int): Long = (msPerChar * chars.coerceAtLeast(0) * SAFETY_FACTOR + FIXED_OVERHEAD_MS).toLong()

    fun fits(chars: Int, msUntilDeadline: Long): Boolean = predictMs(chars) <= msUntilDeadline

    companion object {
        const val SAFETY_FACTOR = 1.5
        const val FIXED_OVERHEAD_MS = 40
    }
}

/**
 * Chooses the audio source for one utterance. Timing wins over timbre: if the neural voice
 * cannot be ready before the deadline, the whole phrase goes to the system voice.
 */
object SpeechRouter {
    fun choose(
        settings: VoiceSettings,
        speak: Boolean,
        neuralReady: Boolean,
        cached: Boolean,
        synthFitsDeadline: Boolean,
    ): SpeechSource = when {
        !speak -> SpeechSource.NONE
        !settings.profile.needsDownload -> SpeechSource.SYSTEM
        cached -> SpeechSource.CACHE
        neuralReady && synthFitsDeadline -> SpeechSource.NEURAL
        else -> SpeechSource.SYSTEM
    }

    /** Same model version, speaker, rate, normaliser version and text give the same audio. */
    fun cacheKey(settings: VoiceSettings, normalizedText: String): String {
        val a = settings.profile.acoustic
        val pack = a.pack?.let { "${it.id}@${it.version}" } ?: "system"
        val rate = "%.2f".format(Locale.ROOT, settings.effectiveRate)
        return "$pack|${a.speakerId}|$rate|n${SpeechNormalizer.VERSION}|$normalizedText"
    }
}

/** Least-recently-used audio cache bounded by total bytes. Not thread-safe: guard it from one thread. */
class UtteranceCache<V : Any>(private val maxBytes: Long, private val sizeOf: (V) -> Long) {
    private val map = LinkedHashMap<String, V>(16, 0.75f, true)
    var bytes: Long = 0
        private set

    operator fun get(key: String): V? = map[key]

    fun put(key: String, value: V) {
        val size = sizeOf(value)
        if (size > maxBytes) return
        map.remove(key)?.let { bytes -= sizeOf(it) }
        map[key] = value
        bytes += size
        val it = map.entries.iterator()
        while (bytes > maxBytes && it.hasNext()) {
            val e = it.next()
            bytes -= sizeOf(e.value)
            it.remove()
        }
    }

    val size: Int get() = map.size
}

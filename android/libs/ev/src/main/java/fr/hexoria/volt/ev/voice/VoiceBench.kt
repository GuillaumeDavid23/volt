package fr.hexoria.volt.ev.voice

import kotlin.math.ceil

/** Phrases used by the on-phone voice bench, same set as tools/volt/voice/corpus.py (navigation, names, EV). */
object VoiceBenchCorpus {
    val PHRASES = listOf(
        "Dans trois cents mètres, tournez à droite.",
        "Au rond-point, prenez la deuxième sortie.",
        "Dans un kilomètre et demi, prenez la sortie.",
        "Dans deux cents mètres, tournez à droite sur la rue du Faubourg-Saint-Antoine.",
        "Tournez à droite sur la rue Paul-Vaillant-Couturier.",
        "Restez à gauche, direction Metz et Bruxelles.",
        "Prenez la nationale N118 en direction de Rueil-Malmaison.",
        "Prenez la sortie vers Villeneuve-d'Ascq, puis Hellemmes.",
        "Restez à droite vers Tourcoing, Roubaix et Wattrelos.",
        "Direction Hénin-Beaumont et Lens.",
        "Au rond-point, prenez la troisième sortie vers Wambrechies.",
        "Continuez vers Saint-Omer puis Hondschoote.",
        "Arrêt recharge dans douze kilomètres, à l'aire de Beaune-Tailly.",
        "Batterie estimée à l'arrivée : environ quinze pour cent.",
    )

    const val PREVIEW = "Dans trois cents mètres, au rond-point, prenez la deuxième sortie vers Villeneuve-d'Ascq."
}

/** Percentiles by the nearest-rank method; empty input gives nulls. */
data class LatencyStats(val count: Int, val p50: Long?, val p95: Long?, val p99: Long?, val max: Long?) {
    companion object {
        fun of(samplesMs: List<Long>): LatencyStats {
            val s = samplesMs.filter { it >= 0 }.sorted()
            fun rank(p: Double) = if (s.isEmpty()) null else s[(ceil(p * s.size).toInt() - 1).coerceIn(0, s.size - 1)]
            return LatencyStats(s.size, rank(0.50), rank(0.95), rank(0.99), s.lastOrNull())
        }
    }
}

/**
 * Android TTS engines VoltNav can drive through the TextToSpeech API (option E in docs/volt/VOICE.md).
 * They are separate apps: their licence does not extend to VoltNav. [frenchVoice] (null = not confirmed)
 * and [distribution] are as documented by each project on 16/12/2026, to be checked again before
 * recommending one. The bench lists whatever is installed, known here or not.
 */
data class ExternalTtsEngine(
    val packageName: String,
    val label: String,
    val license: String,
    val frenchVoice: Boolean?,
    val distribution: String,
    val installUrl: String? = null,
)

object ExternalTtsEngines {
    val GOOGLE =
        ExternalTtsEngine(
            "com.google.android.tts",
            "Google Speech Services",
            "propriétaire",
            true,
            "Play Store",
            "https://play.google.com/store/apps/details?id=com.google.android.tts",
        )
    val SAMSUNG = ExternalTtsEngine("com.samsung.SMT", "Samsung TTS", "propriétaire", true, "préinstallé")

    // Package inferred from the source tree, French voices not confirmed by the README.
    val HAYAI = ExternalTtsEngine(
        "dev.ahmedmohamed.hayaitts",
        "HayaiTTS",
        "GPL-3.0",
        null,
        "GitHub",
        "https://github.com/HayaiApp/HayaiTTS/releases",
    )
    val MARMALADE = ExternalTtsEngine(
        "app.marmalade.tts",
        "Marmalade TTS",
        "GPL-3.0+ (code MIT)",
        true,
        "F-Droid",
        "https://f-droid.org/packages/app.marmalade.tts/",
    )
    val SHERPA_TTS = ExternalTtsEngine(
        "org.woheller69.ttsengine",
        "SherpaTTS",
        "GPL-3.0",
        null,
        "F-Droid",
        "https://f-droid.org/packages/org.woheller69.ttsengine/",
    )
    val SC_KOKORO = ExternalTtsEngine("com.labsii.voices", "SC Kokoro", "GPL-3.0+", false, "Play Store")

    val KNOWN = listOf(GOOGLE, SAMSUNG, HAYAI, MARMALADE, SHERPA_TTS, SC_KOKORO)

    fun byPackage(packageName: String): ExternalTtsEngine? = KNOWN.firstOrNull { it.packageName == packageName }

    /**
     * Engines to try in order: the driver's choice if installed, then the system default, then any
     * installed engine known to speak French. Never empty when something is installed.
     */
    fun fallbackChain(preferred: String?, systemDefault: String?, installed: List<String>): List<String> {
        val chain = LinkedHashSet<String>()
        if (preferred != null && preferred in installed) chain += preferred
        if (systemDefault != null && systemDefault in installed) chain += systemDefault
        KNOWN.filter { it.frenchVoice == true && it.packageName in installed }.forEach { chain += it.packageName }
        installed.forEach { chain += it }
        return chain.toList()
    }
}

/**
 * How one synthesis ended. Only [OK] samples enter the latency statistics. [STUCK]: the voice stopped in the middle
 * of the sentence.
 */
enum class SynthesisOutcome { OK, ERROR, TIMEOUT, REJECTED, STUCK }

/** @param totalMs and [firstAudioMs] are -1 when unknown; [audioSeconds] is -1 when the file is unreadable. */
data class SynthesisSample(
    val index: Int,
    val outcome: SynthesisOutcome,
    val totalMs: Long = -1,
    val firstAudioMs: Long = -1,
    val audioSeconds: Double = -1.0,
)

/**
 * Bench result. The first successful synthesis is reported apart ([warmUpMs]): it pays the model loading
 * and would distort the percentiles. Errors, timeouts and rejected requests are only counted.
 */
data class BenchSummary(
    val ok: Int,
    val errors: Int,
    val timeouts: Int,
    val rejected: Int,
    val warmUpMs: Long?,
    val latency: LatencyStats,
    val firstAudio: LatencyStats,
    val medianRtf: Double?,
) {
    val failed: Int get() = errors + timeouts + rejected

    companion object {
        fun of(samples: List<SynthesisSample>): BenchSummary {
            val ok = samples.filter { it.outcome == SynthesisOutcome.OK && it.totalMs >= 0 }.sortedBy { it.index }
            val warm = ok.drop(1)
            val rtf = ok.filter { it.audioSeconds > 0 }.map { it.totalMs / 1000.0 / it.audioSeconds }.sorted()
            return BenchSummary(
                ok = ok.size,
                errors = samples.count { it.outcome == SynthesisOutcome.ERROR },
                timeouts = samples.count { it.outcome == SynthesisOutcome.TIMEOUT },
                rejected = samples.count { it.outcome == SynthesisOutcome.REJECTED },
                warmUpMs = ok.firstOrNull()?.totalMs,
                latency = LatencyStats.of(warm.map { it.totalMs }),
                firstAudio = LatencyStats.of(warm.map { it.firstAudioMs }),
                medianRtf = if (rtf.isEmpty()) null else rtf[(rtf.size - 1) / 2],
            )
        }

        const val CSV_HEADER = "engine,voice,rate,cold_start_ms,phrase,outcome,synth_ms,first_audio_ms,audio_s"

        fun csv(engine: String?, voice: String?, rate: Float, coldStartMs: Long, samples: List<SynthesisSample>) =
            buildString {
                appendLine(CSV_HEADER)
                for (s in samples.sortedBy { it.index }) {
                    appendLine(
                        "$engine,$voice,$rate,$coldStartMs,${s.index},${s.outcome},${s.totalMs}," +
                            "${s.firstAudioMs},${s.audioSeconds}",
                    )
                }
            }
    }
}

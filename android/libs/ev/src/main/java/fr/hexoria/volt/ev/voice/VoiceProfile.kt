package fr.hexoria.volt.ev.voice

/** Speech engine family. SYSTEM is the Android TextToSpeech already used by Organic Maps. */
enum class VoiceEngine { SYSTEM, PIPER, KOKORO }

/**
 * A downloadable voice model. Nothing here is bundled in the APK: packs are fetched on demand,
 * then everything runs offline. [license] and [attribution] must be shown in the voice picker.
 */
data class VoicePack(
    val id: String,
    val engine: VoiceEngine,
    val language: String,
    val downloadBytes: Long,
    val sampleRateHz: Int,
    val license: String,
    val attribution: String,
)

/**
 * Voice personas offered to the driver. [speakerId] selects a speaker in multi-speaker packs.
 * [concise] asks the phrase builder for short forms (no "then" chains, no street prefix).
 */
enum class VoiceProfile(
    val id: String,
    val label: String,
    val pack: VoicePack?,
    val speakerId: Int,
    val defaultRate: Float,
    val concise: Boolean,
) {
    NOVA("nova", "Nova", VoicePacks.PIPER_FR_SIWIS_MEDIUM, 0, 1.0f, false),
    ATLAS("atlas", "Atlas", VoicePacks.PIPER_FR_UPMC_MEDIUM, 1, 0.95f, false),
    PULSE("pulse", "Pulse", VoicePacks.PIPER_FR_SIWIS_MEDIUM, 0, 1.12f, true),
    SYSTEM("system", "Voix système Android", null, 0, 1.0f, false),
    ;

    val needsDownload: Boolean get() = pack != null

    companion object {
        fun byId(id: String?): VoiceProfile = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

/** Candidate packs measured in docs/volt/VOICE.md. Sizes are the sherpa-onnx archives, unpacked. */
object VoicePacks {
    val PIPER_FR_SIWIS_MEDIUM = VoicePack(
        id = "piper-fr_FR-siwis-medium",
        engine = VoiceEngine.PIPER,
        language = "fr-FR",
        downloadBytes = 63_149_190,
        sampleRateHz = 22_050,
        license = "CC BY 4.0 (SIWIS, Hi-Fi TTS)",
        attribution = "SIWIS French Speech Synthesis Database, University of Edinburgh; Piper voice by rhasspy",
    )

    val PIPER_FR_UPMC_MEDIUM = VoicePack(
        id = "piper-fr_FR-upmc-medium",
        engine = VoiceEngine.PIPER,
        language = "fr-FR",
        downloadBytes = 77_000_000,
        sampleRateHz = 22_050,
        license = "CC BY-SA 4.0 (UPMC Jessica/Pierre, MaryTTS)",
        attribution = "UPMC Pierre and Jessica corpora, MaryTTS project; Piper voice by rhasspy",
    )
}

/** Driver settings. [rate] and [volume] are clamped to ranges that stay intelligible in a car. */
data class VoiceSettings(
    val profile: VoiceProfile = VoiceProfile.SYSTEM,
    val level: AssistanceLevel = AssistanceLevel.FULL,
    val rate: Float = profile.defaultRate,
    val volume: Float = 1.0f,
) {
    init {
        require(rate in MIN_RATE..MAX_RATE) { "rate out of range: $rate" }
        require(volume in 0f..1f) { "volume out of range: $volume" }
    }

    companion object {
        const val MIN_RATE = 0.8f
        const val MAX_RATE = 1.3f
    }
}

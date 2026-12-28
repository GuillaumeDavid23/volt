package fr.hexoria.volt.ev.voice

/** Speech engine family. SYSTEM is any Android TextToSpeech engine (Google, Samsung, or one installed apart). */
enum class VoiceEngine { SYSTEM, PIPER, KOKORO }

/** Grapheme-to-phoneme front end: pronunciation fixes only apply to the one they were written for. */
enum class Phonemizer { ESPEAK_NG, SYSTEM_ENGINE, POCKET_TTS }

/**
 * A downloadable voice model. Nothing here is bundled in the APK: packs are fetched on demand, then
 * everything runs offline. Sizes measured on the sherpa-onnx release archives (docs/volt/VOICE.md).
 * [license] and [attribution] must be shown in the voice picker.
 */
data class VoicePack(
    val id: String,
    val version: String,
    val engine: VoiceEngine,
    val phonemizer: Phonemizer,
    val language: String,
    val archiveBytes: Long,
    val installedBytes: Long,
    val sampleRateHz: Int,
    val license: String,
    val attribution: String,
)

object VoicePacks {
    val PIPER_FR_SIWIS_MEDIUM = VoicePack(
        id = "piper-fr_FR-siwis-medium",
        version = "sherpa-onnx tts-models 2025",
        engine = VoiceEngine.PIPER,
        phonemizer = Phonemizer.ESPEAK_NG,
        language = "fr-FR",
        archiveBytes = 67_207_459,
        installedBytes = 81_146_921,
        sampleRateHz = 22_050,
        license = "CC BY 4.0",
        attribution = "SIWIS French Speech Synthesis Database (University of Edinburgh), " +
            "fine-tuned from Hi-Fi TTS reader 92; Piper voice (rhasspy/piper-voices)",
    )

    /** Two speakers: 0 = Jessica, 1 = Pierre. */
    val PIPER_FR_UPMC_MEDIUM = VoicePack(
        id = "piper-fr_FR-upmc-medium",
        version = "sherpa-onnx tts-models 2025",
        engine = VoiceEngine.PIPER,
        phonemizer = Phonemizer.ESPEAK_NG,
        language = "fr-FR",
        archiveBytes = 80_422_639,
        installedBytes = 94_680_432,
        sampleRateHz = 22_050,
        license = "CC BY-SA 4.0",
        attribution = "UPMC Jessica and Pierre corpora (MaryTTS), fine-tuned from Hi-Fi TTS reader 92; " +
            "Piper voice (rhasspy/piper-voices)",
    )

    /** Speaker 30 = ff_siwis. Optional premium voice, to be measured on the phone first. */
    val KOKORO_V1_0 = VoicePack(
        id = "kokoro-multi-lang-v1_0",
        version = "Kokoro-82M v1.0",
        engine = VoiceEngine.KOKORO,
        phonemizer = Phonemizer.ESPEAK_NG,
        language = "fr-FR",
        archiveBytes = 349_886_476,
        installedBytes = 401_239_297,
        sampleRateHz = 24_000,
        license = "Apache-2.0 (weights), CC BY 4.0 (SIWIS data)",
        attribution = "Kokoro-82M by hexgrad; ff_siwis voice trained on the SIWIS database",
    )
}

/** The sound of a voice: which model, which speaker, and its base tempo and pitch. */
data class AcousticVoice(
    val pack: VoicePack?,
    val speakerId: Int = 0,
    val baseRate: Float = 1.0f,
    val basePitch: Float = 1.0f,
    /** True until a blind listening test confirms the choice. */
    val candidate: Boolean = true,
)

/** How a voice words things, independent of the sound and of the assistance level. */
enum class Persona {
    /** Warm, complete sentences. */
    NOVA,

    /** Calm, reassuring, announces the subject first. */
    ATLAS,

    /** Short and rhythmic, keeps only what the driver needs. */
    PULSE,

    /** Organic Maps wording, untouched. */
    NEUTRAL,
}

/**
 * A VoltNav voice identity: wording ([persona]), sound ([acoustic]) and a short earcon played
 * before urgent manoeuvres. Earcons are to be composed for VoltNav (no third-party sound).
 */
enum class VoiceProfile(
    val id: String,
    val label: String,
    val persona: Persona,
    val acoustic: AcousticVoice,
    val earcon: String?,
) {
    NOVA("nova", "Nova", Persona.NOVA, AcousticVoice(VoicePacks.PIPER_FR_SIWIS_MEDIUM), "earcon_nova"),
    ATLAS(
        "atlas",
        "Atlas",
        Persona.ATLAS,
        AcousticVoice(VoicePacks.PIPER_FR_UPMC_MEDIUM, speakerId = 1, baseRate = 0.95f, basePitch = 0.95f),
        "earcon_atlas",
    ),
    PULSE(
        "pulse",
        "Pulse",
        Persona.PULSE,
        AcousticVoice(VoicePacks.PIPER_FR_UPMC_MEDIUM, speakerId = 0, baseRate = 1.08f, basePitch = 1.05f),
        "earcon_pulse",
    ),
    SYSTEM("system", "Voix système Android", Persona.NEUTRAL, AcousticVoice(null, candidate = false), null),
    ;

    val needsDownload: Boolean get() = acoustic.pack != null

    companion object {
        fun byId(id: String?): VoiceProfile = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

/** Driver settings. The three axes (voice, wording, verbosity) can be changed independently. */
data class VoiceSettings(
    val profile: VoiceProfile = VoiceProfile.SYSTEM,
    val persona: Persona = profile.persona,
    val level: AssistanceLevel = AssistanceLevel.FULL,
    /** Multiplier on the voice's own base rate. */
    val rate: Float = 1.0f,
    val volume: Float = 1.0f,
) {
    init {
        require(rate in MIN_RATE..MAX_RATE) { "rate out of range: $rate" }
        require(volume in 0f..1f) { "volume out of range: $volume" }
    }

    val effectiveRate: Float get() = rate * profile.acoustic.baseRate

    companion object {
        const val MIN_RATE = 0.8f
        const val MAX_RATE = 1.3f
    }
}

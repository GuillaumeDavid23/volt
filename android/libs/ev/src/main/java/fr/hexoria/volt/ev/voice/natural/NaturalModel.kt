package fr.hexoria.volt.ev.voice.natural

/** Shapes and generation settings written by `tools/volt/voice/natural/export_onnx.py` in `model.json`. */
data class NaturalConfig(
    val language: String,
    val dModel: Int,
    val kvHeads: Int,
    val headDim: Int,
    val lmLayers: Int,
    val latentDim: Int,
    val mimiLayers: Int,
    val mimiKvHeads: Int,
    val mimiHeadDim: Int,
    val mimiContext: Int,
    val samplesPerFrame: Int,
    val mimiStepsPerLatent: Int,
    val sampleRate: Int,
    val convStateShapes: List<List<Int>>,
    val temperature: Double,
    val lsdSteps: Int,
    val eosThreshold: Double,
    val minFramesBeforeEos: Int,
    val tokensPerSecond: Double,
    val genSecondsPadding: Double,
    val replaceCharacters: Map<String, String>,
    val removeSemicolons: Boolean,
) {
    val lmRow: Int get() = kvHeads * headDim
    val mimiRow: Int get() = mimiKvHeads * mimiHeadDim

    /** Pocket TTS `_estimate_max_gen_len`: a hard cap on frames, reached only if the model never signals the end. */
    fun maxFrames(tokenCount: Int): Int {
        val seconds = tokenCount / tokensPerSecond + genSecondsPadding
        return kotlin.math.ceil(seconds * sampleRate / samplesPerFrame).toInt()
    }

    companion object {
        fun parse(json: String): NaturalConfig {
            val m = MiniJson.parse(json).asMap()
            fun i(k: String) = m[k].asInt()
            fun d(k: String) = m[k].asDouble()
            return NaturalConfig(
                language = m["language"] as String,
                dModel = i("d_model"),
                kvHeads = i("kv_heads"),
                headDim = i("head_dim"),
                lmLayers = i("lm_layers"),
                latentDim = i("latent_dim"),
                mimiLayers = i("mimi_layers"),
                mimiKvHeads = i("mimi_kv_heads"),
                mimiHeadDim = i("mimi_head_dim"),
                mimiContext = i("mimi_context"),
                samplesPerFrame = i("samples_per_frame"),
                mimiStepsPerLatent = i("mimi_steps_per_latent"),
                sampleRate = i("sample_rate"),
                convStateShapes = m["conv_states"].asList().map { s -> s.asMap()["shape"].asList().map { it.asInt() } },
                temperature = d("temperature"),
                lsdSteps = i("lsd_steps"),
                eosThreshold = d("eos_threshold"),
                minFramesBeforeEos = i("min_frames_before_eos"),
                tokensPerSecond = d("tokens_per_second"),
                genSecondsPadding = d("gen_seconds_padding"),
                replaceCharacters = m["replace_characters"].asMap().mapValues { it.value as String },
                removeSemicolons = m["remove_semicolons"] == true,
            )
        }
    }
}

/**
 * A voice as Kyutai publishes it for the models without voice cloning: the language model's keys and values
 * after the voice prompt (`languages/<lang>/embeddings/<name>.safetensors`). VoltNav never computes one from
 * a recording: no voice cloning in this version.
 */
class VoiceState(val length: Int, val keys: List<FloatArray>, val values: List<FloatArray>) {
    fun newCache(config: NaturalConfig, capacity: Int): KvCache {
        val cache = KvCache(config.lmLayers, config.lmRow, maxOf(capacity, length))
        cache.append(keys, values, length)
        return cache
    }

    companion object {
        fun read(bytes: ByteArray, config: NaturalConfig): VoiceState {
            val st = SafeTensors(bytes)
            val keys = ArrayList<FloatArray>()
            val values = ArrayList<FloatArray>()
            var length = -1
            for (l in 0 until config.lmLayers) {
                val prefix = "transformer.layers.$l.self_attn/"
                val shape = st.entries.getValue(prefix + "cache").shape
                require(shape.size == 5 && shape[0] == 2 && shape[1] == 1) { "unexpected cache shape $shape" }
                require(shape[3] * shape[4] == config.lmRow) { "voice does not match the model: $shape" }
                val end = st.longs(prefix + "offset")[0].toInt()
                require(end in 1..shape[2]) { "bad voice offset $end" }
                require(length == -1 || length == end) { "layers disagree on the voice length" }
                length = end
                val cache = st.floats(prefix + "cache")
                val half = shape[2] * config.lmRow
                keys.add(cache.copyOfRange(0, end * config.lmRow))
                values.add(cache.copyOfRange(half, half + end * config.lmRow))
            }
            return VoiceState(length, keys, values)
        }
    }
}

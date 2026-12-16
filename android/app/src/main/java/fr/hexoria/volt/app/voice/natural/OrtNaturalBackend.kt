package fr.hexoria.volt.app.voice.natural

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import fr.hexoria.volt.ev.voice.natural.KvCache
import fr.hexoria.volt.ev.voice.natural.NaturalBackend
import fr.hexoria.volt.ev.voice.natural.NaturalConfig
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * [NaturalBackend] on ONNX Runtime (CPU). Plain Java API only, no Android class: the same code runs in the
 * JVM check of `tools/volt/voice/natural/`. Not thread-safe: one synthesis thread owns it.
 *
 * @param files graph file names by role (`text_embed`, `lm_step`, `flow`, `mimi_decoder`) in [dir].
 */
class OrtNaturalBackend(
    dir: File,
    files: Map<String, String>,
    private val config: NaturalConfig,
    threads: Int = DEFAULT_THREADS,
) : NaturalBackend {
    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
        setInterOpNumThreads(1)
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
    }
    private val sessions = ArrayList<OrtSession>()
    private val text = open(dir, files, "text_embed")
    private val lm = open(dir, files, "lm_step")
    private val flowNet = open(dir, files, "flow")
    private val mimi = open(dir, files, "mimi_decoder")
    private val emptyCond = FloatArray(0)

    private fun open(dir: File, files: Map<String, String>, role: String): OrtSession {
        val name = requireNotNull(files[role]) { "no $role graph" }
        return env.createSession(File(dir, name).path, options).also { sessions += it }
    }

    override fun embedText(ids: IntArray): FloatArray {
        val buf = LongBuffer.wrap(LongArray(ids.size) { ids[it].toLong() })
        OnnxTensor.createTensor(env, buf, longArrayOf(1, ids.size.toLong())).use { t ->
            text.run(mapOf("token_ids" to t)).use { r -> return floats(r, "emb") }
        }
    }

    override fun lmStep(cond: FloatArray, condRows: Int, latent: FloatArray?, cache: KvCache): NaturalBackend.LmOutput {
        val inputs = HashMap<String, OnnxTensor>()
        try {
            inputs["cond"] = tensor(if (condRows == 0) emptyCond else cond, 1, condRows, config.dModel)
            inputs["latent"] = if (latent == null) {
                tensor(FloatArray(0), 1, 0, config.latentDim)
            } else {
                tensor(latent, 1, 1, config.latentDim)
            }
            addPast(inputs, cache, config.lmLayers, config.kvHeads, config.headDim)
            lm.run(inputs).use { r ->
                return NaturalBackend.LmOutput(
                    hidden = floats(r, "hidden"),
                    eosLogit = floats(r, "eos_logit")[0],
                    newKeys = List(config.lmLayers) { floats(r, "new_k$it") },
                    newValues = List(config.lmLayers) { floats(r, "new_v$it") },
                )
            }
        } finally {
            inputs.values.forEach { it.close() }
        }
    }

    override fun flow(hidden: FloatArray, s: Float, t: Float, x: FloatArray): FloatArray {
        val inputs = mapOf(
            "hidden" to tensor(hidden, 1, config.dModel),
            "s" to tensor(floatArrayOf(s), 1, 1),
            "t" to tensor(floatArrayOf(t), 1, 1),
            "x" to tensor(x, 1, config.latentDim),
        )
        try {
            flowNet.run(inputs).use { r -> return floats(r, "v") }
        } finally {
            inputs.values.forEach { it.close() }
        }
    }

    override fun decode(
        latent: FloatArray,
        offset: Long,
        cache: KvCache,
        convStates: List<FloatArray>,
    ): NaturalBackend.MimiOutput {
        val inputs = HashMap<String, OnnxTensor>()
        try {
            inputs["latent"] = tensor(latent, 1, 1, config.latentDim)
            inputs["offset"] = OnnxTensor.createTensor(env, offset)
            addPast(inputs, cache, config.mimiLayers, config.mimiKvHeads, config.mimiHeadDim)
            convStates.forEachIndexed { i, s ->
                inputs["state$i"] = OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(s),
                    config.convStateShapes[i].map { it.toLong() }.toLongArray(),
                )
            }
            mimi.run(inputs).use { r ->
                return NaturalBackend.MimiOutput(
                    audio = floats(r, "audio"),
                    newKeys = List(config.mimiLayers) { floats(r, "new_k$it") },
                    newValues = List(config.mimiLayers) { floats(r, "new_v$it") },
                    convStates = List(convStates.size) { floats(r, "new_state$it") },
                )
            }
        } finally {
            inputs.values.forEach { it.close() }
        }
    }

    private fun addPast(inputs: MutableMap<String, OnnxTensor>, cache: KvCache, layers: Int, heads: Int, dim: Int) {
        val n = cache.length * heads * dim
        val shape = longArrayOf(1, cache.length.toLong(), heads.toLong(), dim.toLong())
        for (l in 0 until layers) {
            inputs["past_k$l"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(cache.keys(l), 0, n).slice(), shape)
            inputs["past_v$l"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(cache.values(l), 0, n).slice(), shape)
        }
    }

    private fun tensor(data: FloatArray, vararg shape: Int): OnnxTensor =
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape.map { it.toLong() }.toLongArray())

    private fun floats(r: OrtSession.Result, name: String): FloatArray {
        val buf = (r.get(name).get() as OnnxTensor).floatBuffer
        return FloatArray(buf.remaining()).also { buf.get(it) }
    }

    override fun close() {
        sessions.forEach { runCatching { it.close() } }
        options.close()
    }

    companion object {
        const val DEFAULT_THREADS = 2
    }
}

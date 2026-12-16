package fr.hexoria.volt.ev.voice.natural

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NaturalGeneratorTest {
    private val config = NaturalConfig(
        language = "french", dModel = 4, kvHeads = 1, headDim = 2, lmLayers = 2, latentDim = 3,
        mimiLayers = 1, mimiKvHeads = 1, mimiHeadDim = 2, mimiContext = 8, samplesPerFrame = 1920,
        mimiStepsPerLatent = 4, sampleRate = 24_000, convStateShapes = listOf(listOf(1, 2, 3)),
        temperature = 0.3, lsdSteps = 1, eosThreshold = -4.0, minFramesBeforeEos = 6, tokensPerSecond = 3.0,
        genSecondsPadding = 2.0, replaceCharacters = emptyMap(), removeSemicolons = true,
    )
    private val voice = VoiceState(5, List(2) { FloatArray(10) { 1f } }, List(2) { FloatArray(10) { 2f } })

    /** Signals the end of speech from LM step [eosAt] (counted over generation steps only). */
    private inner class FakeBackend(private val eosAt: Int) : NaturalBackend {
        var lmCalls = 0
        val pastLengths = ArrayList<Int>()
        val mimiPast = ArrayList<Int>()
        val offsets = ArrayList<Long>()
        var bosSeen = false

        override fun embedText(ids: IntArray) = FloatArray(ids.size * config.dModel)

        override fun lmStep(
            cond: FloatArray,
            condRows: Int,
            latent: FloatArray?,
            cache: KvCache,
        ): NaturalBackend.LmOutput {
            pastLengths.add(cache.length)
            val rows = condRows + if (latent == null) 0 else 1
            if (latent != null && latent.all { it.isNaN() }) bosSeen = true
            val generationStep = if (latent == null) -1 else lmCalls - 1
            lmCalls++
            val eos = if (generationStep >= eosAt) 0f else -10f
            return NaturalBackend.LmOutput(
                FloatArray(4),
                eos,
                List(2) {
                    FloatArray(rows * 2)
                },
                List(2) { FloatArray(rows * 2) },
            )
        }

        override fun flow(hidden: FloatArray, s: Float, t: Float, x: FloatArray) = FloatArray(x.size) { 1f }

        override fun decode(
            latent: FloatArray,
            offset: Long,
            cache: KvCache,
            convStates: List<FloatArray>,
        ): NaturalBackend.MimiOutput {
            mimiPast.add(cache.length)
            offsets.add(offset)
            return NaturalBackend.MimiOutput(
                FloatArray(1920) {
                    1f
                },
                listOf(FloatArray(8)),
                listOf(FloatArray(8)),
                convStates,
            )
        }

        override fun close() = Unit
    }

    private fun run(backend: FakeBackend, cancelAfter: Int = Int.MAX_VALUE): Pair<GenerationStats, List<FloatArray>> {
        val chunks = ArrayList<FloatArray>()
        val gen = NaturalGenerator(config, backend, voice, Random(1))
        val stats = gen.generate(IntArray(6), framesAfterEos = 3, isCancelled = {
            chunks.size >= cancelAfter
        }) { chunks.add(it) }
        return stats to chunks
    }

    @Test
    fun stopsAfterEndOfSpeechPlusExtraFrames() {
        val b = FakeBackend(eosAt = 2)
        val (stats, chunks) = run(b)
        // EOS is ignored before minFramesBeforeEos (6), then 3 more frames are spoken.
        assertEquals(GenerationEnd.END_OF_SPEECH, stats.end)
        assertEquals(9, chunks.size)
        assertTrue(b.bosSeen)
    }

    @Test
    fun cacheStartsFromTheVoiceAndGrowsOnePositionPerStep() {
        val b = FakeBackend(eosAt = 0)
        run(b)
        // Text step sees the voice (5), then each step one more position (text added 6 rows).
        assertEquals(listOf(5, 11, 12, 13), b.pastLengths.take(4))
        // A second utterance starts again from the voice alone.
        b.pastLengths.clear()
        NaturalGenerator(config, b, voice, Random(1)).generate(IntArray(2), 1, { false }) {}
        assertEquals(5, b.pastLengths.first())
    }

    @Test
    fun decoderWindowAndOffsets() {
        val b = FakeBackend(eosAt = 0)
        run(b)
        assertEquals(listOf(0L, 4L, 8L, 12L), b.offsets.take(4))
        // Sliding attention window of 8 positions, 4 per frame.
        assertEquals(listOf(0, 4, 8, 8, 8), b.mimiPast.take(5))
    }

    @Test
    fun firstChunkIsFadedIn() {
        val (_, chunks) = run(FakeBackend(eosAt = 0))
        assertEquals(0f, chunks[0][0], 0f)
        assertTrue(chunks[0][60] in 0.4f..0.6f)
        assertEquals(1f, chunks[0][500], 0f)
        assertEquals(1f, chunks[1][0], 0f)
    }

    @Test
    fun cancellationStopsWithoutAnotherChunk() {
        val (stats, chunks) = run(FakeBackend(eosAt = 100), cancelAfter = 2)
        assertEquals(GenerationEnd.CANCELLED, stats.end)
        assertEquals(2, chunks.size)
    }

    @Test
    fun maxLengthCapsAModelThatNeverEnds() {
        val (stats, chunks) = run(FakeBackend(eosAt = Int.MAX_VALUE))
        assertEquals(GenerationEnd.MAX_LENGTH, stats.end)
        assertEquals(config.maxFrames(6), chunks.size)
        assertEquals(50, config.maxFrames(6)) // (6 / 3 + 2) s at 12.5 frames per second
    }

    @Test
    fun kvCacheKeepsContiguousPrefix() {
        val c = KvCache(1, 2, 1)
        c.append(listOf(floatArrayOf(1f, 2f, 3f, 4f)), listOf(floatArrayOf(5f, 6f, 7f, 8f)), 2)
        c.append(listOf(floatArrayOf(9f, 10f)), listOf(floatArrayOf(11f, 12f)), 1)
        assertArrayEquals(floatArrayOf(1f, 2f, 3f, 4f, 9f, 10f), c.keys(0).copyOf(6), 0f)
        c.keepLast(2)
        assertArrayEquals(floatArrayOf(3f, 4f, 9f, 10f), c.keys(0).copyOf(4), 0f)
        assertArrayEquals(floatArrayOf(7f, 8f, 11f, 12f), c.values(0).copyOf(4), 0f)
        c.truncate(1)
        assertEquals(1, c.length)
    }

    @Test
    fun voiceStateReadFromSafeTensors() {
        val conf = config.copy(lmLayers = 1)
        // cache [2, 1, 3, 1, 2] with offset 2: keys are rows 0-1 of half 0, values rows 0-1 of half 1.
        val cache = FloatArray(12) { it.toFloat() }
        val bytes = safetensors(cache, 2)
        val v = VoiceState.read(bytes, conf)
        assertEquals(2, v.length)
        assertArrayEquals(floatArrayOf(0f, 1f, 2f, 3f), v.keys[0], 0f)
        assertArrayEquals(floatArrayOf(6f, 7f, 8f, 9f), v.values[0], 0f)
    }

    private fun safetensors(cache: FloatArray, offset: Long): ByteArray {
        val p = "transformer.layers.0.self_attn/"
        val header = "{\"${p}cache\":{\"dtype\":\"F32\",\"shape\":[2,1,3,1,2],\"data_offsets\":[0,48]}," +
            "\"${p}offset\":{\"dtype\":\"I64\",\"shape\":[1],\"data_offsets\":[48,56]}}"
        val h = header.toByteArray()
        val buf = ByteBuffer.allocate(8 + h.size + 56).order(ByteOrder.LITTLE_ENDIAN)
        buf.putLong(h.size.toLong()).put(h)
        cache.forEach { buf.putFloat(it) }
        buf.putLong(offset)
        return buf.array()
    }

    @Test
    fun installerChecksIntegrityBeforeUse() {
        val root = File.createTempFile("natural", "").apply {
            delete()
            mkdirs()
        }
        val content = "bonjour".toByteArray()
        val good = PackFile("a.bin", "u/a", sha(content), content.size.toLong())
        val pack = NaturalPack("p", "1", NaturalVariant.INT8, listOf(good), "CC0", "x")
        var served = content
        val installer = NaturalInstaller(root) { _, dest, progress, _ ->
            dest.writeBytes(served)
            progress(served.size.toLong())
        }
        assertEquals(InstallState.NotInstalled, installer.state(pack))
        served = "bonsoir".toByteArray()
        assertTrue(installer.install(pack, {}, { false }) is InstallState.Failed)
        assertEquals(InstallState.NotInstalled, installer.state(pack))
        assertTrue(!File(installer.dir(pack), "a.bin.part").exists())
        served = content
        assertEquals(InstallState.Ready, installer.install(pack, {}, { false }))
        assertEquals(InstallState.Ready, installer.state(pack))
        val failing = NaturalInstaller(File(root, "other")) { _, _, _, _ -> throw IOException("offline") }
        assertEquals(InstallState.Failed("offline"), failing.install(pack, {}, { false }))
        root.deleteRecursively()
    }

    @Test
    fun installerFindsOlderVersionsForUpdateAndCleanUp() {
        val root = File.createTempFile("natural", "").apply {
            delete()
            mkdirs()
        }
        val content = "bonjour".toByteArray()
        val file = PackFile("a.bin", "u/a", sha(content), content.size.toLong())
        val v1 = NaturalPack("voice", "1", NaturalVariant.INT8, listOf(file), "CC0", "x")
        val v2 = v1.copy(version = "2")
        val installer = NaturalInstaller(root) { _, dest, progress, _ ->
            dest.writeBytes(content)
            progress(content.size.toLong())
        }
        File(root, "other-1-int8").mkdirs() // another voice is never touched
        assertEquals(InstallState.Ready, installer.install(v1, {}, { false }))
        assertEquals(listOf(installer.dir(v1)), installer.others(v2)) // update available
        assertTrue(installer.bytesOnDisk(v2) >= content.size) // the older install counts until it is removed
        assertEquals(InstallState.Ready, installer.install(v2, {}, { false }))
        installer.deleteOthers(v2)
        assertTrue(installer.others(v2).isEmpty())
        assertEquals(InstallState.Ready, installer.state(v2))
        assertTrue(File(root, "other-1-int8").isDirectory)
        root.deleteRecursively()
    }

    private fun sha(b: ByteArray) =
        java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
}

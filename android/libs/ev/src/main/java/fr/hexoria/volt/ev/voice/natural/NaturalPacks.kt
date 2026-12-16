package fr.hexoria.volt.ev.voice.natural

/**
 * The French VoltNav Natural pack: Pocket TTS 6-layer French model (Kyutai, CC BY 4.0) exported to ONNX by
 * `tools/volt/voice/natural/export_onnx.py`, and the Estelle voice (Kyutai recording, CC0).
 *
 * Sources: the voice and the tokenizer come straight from Kyutai's repository at a pinned revision; the ONNX
 * graphs are VoltNav's export of the same weights, to be attached to a GitHub release of the VoltNav
 * repository (not published yet: downloading fails cleanly until then). Hashes are those of the export
 * described in docs/volt/reviews/GLOBAL_REVIEW_NATURAL.md, reproducible with the pinned tool versions.
 */
object NaturalPacks {
    private const val KYUTAI =
        "https://huggingface.co/kyutai/pocket-tts-without-voice-cloning/resolve/"
    private const val VOICE_REV = "0fc18535ef60b43603130f82832a2b6dbbe6b04b"
    private const val TOKENIZER_REV = "8843db76457a91db32077edf8dfcd1c0e3e755fd"
    const val RELEASE = "https://github.com/GuillaumeDavid23/volt/releases/download/voltnav-natural-fr6-1/"

    const val LICENSE = "CC BY 4.0 (Pocket TTS weights, Kyutai), CC0 (Estelle voice)"
    const val ATTRIBUTION = "Voix VoltNav Natural : modèle Pocket TTS de Kyutai (kyutai.org), licence CC BY 4.0, " +
        "converti au format ONNX par VoltNav ; voix « Estelle », enregistrement Kyutai publié en CC0."

    private val shared = listOf(
        PackFile(
            "tokenizer.json",
            "${KYUTAI}$TOKENIZER_REV/languages/french/tokenizer.json",
            "6211acffe9cb95172f71f0051f18e26ea305b2b32ea00b331ee976551c70887f",
            246_403,
        ),
        PackFile(
            "estelle.safetensors",
            "${KYUTAI}$VOICE_REV/languages/french/embeddings/estelle.safetensors",
            "d9efd55657f74ba9483caec23f9fd1d155e121b058feef86af3760d54ea8aa15",
            7_571_256,
        ),
        PackFile(
            "model.json",
            "${RELEASE}model.json",
            "0b9f237f25593fa89789fc81e8ab0d39dc5a4da4c5e542fd067eb64b794f850e",
            2_008,
        ),
    )

    val FRENCH_INT8 = NaturalPack(
        id = "pocket-tts-fr6",
        version = "1",
        variant = NaturalVariant.INT8,
        files = shared + listOf(
            graph(
                "text_embed.int8.onnx",
                "9e1700f44762bd91990dcaf44bab50f4d709e8b61f0b25078cbcbd9aa6fccd31",
                4_097_483,
            ),
            graph("lm_step.int8.onnx", "ad95ab699a7442d35b0e560d628205cad8b2663434c52a117684ba2226822c04", 75_855_051),
            graph("flow.int8.onnx", "e448fb600bc4e03f56bf3d1008dcc145b1037cfd90387675d3056c0d36ab995c", 9_956_455),
            graph(
                "mimi_decoder.int8.onnx",
                "a063cedc1519178a46ceb5ab221e91fb846b0d265c785b0cd771340faa01eb77",
                22_443_166,
            ),
        ),
        license = LICENSE,
        attribution = ATTRIBUTION,
    )

    val FRENCH_FP32 = NaturalPack(
        id = "pocket-tts-fr6",
        version = "1",
        variant = NaturalVariant.FP32,
        files = shared + listOf(
            graph("text_embed.onnx", "d0b6889f200343083185f0601ca5924051a2b78aaacdc5e430ff90afa6986946", 16_388_297),
            graph("lm_step.onnx", "a7385502fb93316cc33cd45e719ba3e8ec0ffb5e34f54a458c7dc52fcbda97cf", 302_357_792),
            graph("flow.onnx", "4782a65dcbd4635153808d9ab97df4ac353cf0ae9b92b61a46856541a38504df", 39_093_295),
            graph("mimi_decoder.onnx", "cfff66b566e23706966e561631e5fb765a208596cb66ec33424dfebb2042ce6b", 41_282_457),
        ),
        license = LICENSE,
        attribution = ATTRIBUTION,
    )

    private fun graph(name: String, sha256: String, bytes: Long) = PackFile(name, RELEASE + name, sha256, bytes)

    /** File of each graph in a pack, by role. */
    fun graphFile(pack: NaturalPack, role: String): String =
        pack.files.first { it.name.startsWith("$role.") && it.name.endsWith(".onnx") }.name
}

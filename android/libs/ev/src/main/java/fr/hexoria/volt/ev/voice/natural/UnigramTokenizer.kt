package fr.hexoria.volt.ev.voice.natural

/**
 * The Pocket TTS text tokenizer: a SentencePiece Unigram model with the Metaspace pre-tokenizer and byte
 * fallback, read from the official `tokenizer.json`. Reproduces the ids of the HuggingFace `tokenizers` library
 * (checked against it on the voice corpus in the unit tests), with no native library.
 */
class UnigramTokenizer(pieces: List<Pair<String, Double>>, private val unkId: Int) {
    private val ids = HashMap<String, Int>(pieces.size * 2)
    private val scores = DoubleArray(pieces.size)
    private val maxPieceCodePoints: Int
    private val unkScore: Double

    init {
        var maxLen = 1
        pieces.forEachIndexed { id, (piece, score) ->
            ids.putIfAbsent(piece, id)
            scores[id] = score
            maxLen = maxOf(maxLen, piece.codePointCount(0, piece.length))
        }
        maxPieceCodePoints = maxLen
        unkScore = (scores.minOrNull() ?: 0.0) - UNK_PENALTY
    }

    val vocabSize: Int get() = scores.size

    fun encode(text: String): IntArray {
        val out = ArrayList<Int>()
        for (word in preTokenize(text)) encodeWord(word, out)
        return out.toIntArray()
    }

    /** Prepend normalizer + Metaspace(replacement '▁', prepend always, split). */
    internal fun preTokenize(text: String): List<String> {
        var s = SPACE + text.replace(' ', SPACE)
        if (!s.startsWith(SPACE)) s = SPACE + s
        val words = ArrayList<String>()
        var start = 0
        for (i in 1 until s.length) {
            if (s[i] == SPACE) {
                words.add(s.substring(start, i))
                start = i
            }
        }
        words.add(s.substring(start))
        return words
    }

    private fun encodeWord(word: String, out: MutableList<Int>) {
        val cps = word.codePoints().toArray()
        val lattice = Lattice(cps.size)
        for (i in 0 until cps.size) {
            if (lattice.best[i] == Double.NEGATIVE_INFINITY) continue
            var single = false
            for (len in 1..minOf(maxPieceCodePoints, cps.size - i)) {
                val id = ids[String(cps, i, len)] ?: continue
                if (len == 1) single = true
                lattice.relax(i, i + len, lattice.best[i] + scores[id], id)
            }
            if (!single) lattice.relax(i, i + 1, lattice.best[i] + unkScore, UNK)
        }
        emit(cps, lattice.path(), out)
    }

    /** Writes the token ids of a Viterbi [path] of (start, end, token) spans. */
    private fun emit(cps: IntArray, path: List<IntArray>, out: MutableList<Int>) {
        var k = 0
        while (k < path.size) {
            if (path[k][2] != UNK) {
                out.add(path[k][2])
                k++
            } else {
                // Consecutive unknown characters are fused, then spelled as UTF-8 byte tokens.
                val start = path[k][0]
                while (k < path.size && path[k][2] == UNK) k++
                val bytes = String(cps, start, path[k - 1][1] - start).toByteArray(Charsets.UTF_8)
                for (b in bytes) out.add(ids[byteToken(b)] ?: unkId)
            }
        }
    }

    /** Best score, back pointer and token of each code point boundary. */
    private class Lattice(private val n: Int) {
        val best = DoubleArray(n + 1) { Double.NEGATIVE_INFINITY }.also { it[0] = 0.0 }
        private val from = IntArray(n + 1) { -1 }
        private val token = IntArray(n + 1) { -1 }

        fun relax(i: Int, j: Int, score: Double, id: Int) {
            if (from[j] == -1 || score > best[j]) {
                best[j] = score
                from[j] = i
                token[j] = id
            }
        }

        fun path(): List<IntArray> {
            val path = ArrayList<IntArray>()
            var end = n
            while (end > 0) {
                path.add(intArrayOf(from[end], end, token[end]))
                end = from[end]
            }
            path.reverse()
            return path
        }
    }

    companion object {
        private const val SPACE = '▁'
        private const val UNK = -2
        private const val UNK_PENALTY = 10.0

        private fun byteToken(b: Byte) = "<0x%02X>".format(b.toInt() and 0xFF)

        /** Reads the `model` section of a HuggingFace `tokenizer.json` (Unigram only). */
        fun fromTokenizerJson(json: String): UnigramTokenizer {
            val model = MiniJson.parse(json).asMap()["model"].asMap()
            require(model["type"] == "Unigram") { "Unigram tokenizer expected, got ${model["type"]}" }
            require(model["byte_fallback"] == true) { "byte fallback expected" }
            val pieces = model["vocab"].asList().map {
                val p = it.asList()
                (p[0] as String) to p[1].asDouble()
            }
            return UnigramTokenizer(pieces, model["unk_id"].asInt())
        }
    }
}

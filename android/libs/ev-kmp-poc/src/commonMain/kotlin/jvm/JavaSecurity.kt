@file:Suppress("PackageDirectoryMismatch", "unused")

package java.security

/** SHA-256 only (FIPS 180-4). */
class MessageDigest private constructor() {
    private val h = INITIAL.copyOf()
    private val w = IntArray(64)
    private val block = ByteArray(BLOCK)
    private var pending = 0
    private var total = 0L

    fun update(bytes: ByteArray) = update(bytes, 0, bytes.size)

    fun update(bytes: ByteArray, offset: Int, length: Int) {
        var at = offset
        val end = offset + length
        total += length
        while (at < end) {
            if (pending == 0 && end - at >= BLOCK) {
                compress(bytes, at)
                at += BLOCK
                continue
            }
            val n = minOf(BLOCK - pending, end - at)
            bytes.copyInto(block, pending, at, at + n)
            pending += n
            at += n
            if (pending == BLOCK) {
                compress(block, 0)
                pending = 0
            }
        }
    }

    fun digest(bytes: ByteArray): ByteArray {
        update(bytes)
        return digest()
    }

    fun digest(): ByteArray {
        val bits = total * 8
        val padding = ByteArray((if (pending < BLOCK - 8) BLOCK else 2 * BLOCK) - pending)
        padding[0] = 0x80.toByte()
        for (i in 0..7) padding[padding.size - 1 - i] = (bits ushr (8 * i)).toByte()
        update(padding)
        val result = ByteArray(32) { (h[it / 4] ushr (24 - 8 * (it % 4))).toByte() }
        INITIAL.copyInto(h)
        total = 0
        return result
    }

    private fun compress(p: ByteArray, from: Int) {
        for (i in 0..15) {
            w[i] = (0..3).fold(0) { acc, j -> (acc shl 8) or (p[from + 4 * i + j].toInt() and 0xFF) }
        }
        for (i in 16..63) {
            val s0 = w[i - 15].rotateRight(7) xor w[i - 15].rotateRight(18) xor (w[i - 15] ushr 3)
            val s1 = w[i - 2].rotateRight(17) xor w[i - 2].rotateRight(19) xor (w[i - 2] ushr 10)
            w[i] = w[i - 16] + s0 + w[i - 7] + s1
        }
        val v = h.copyOf()
        for (i in 0..63) {
            val s1 = v[4].rotateRight(6) xor v[4].rotateRight(11) xor v[4].rotateRight(25)
            val t1 = v[7] + s1 + ((v[4] and v[5]) xor (v[4].inv() and v[6])) + K[i] + w[i]
            val s0 = v[0].rotateRight(2) xor v[0].rotateRight(13) xor v[0].rotateRight(22)
            val t2 = s0 + ((v[0] and v[1]) xor (v[0] and v[2]) xor (v[1] and v[2]))
            v.copyInto(v, 1, 0, 7)
            v[4] += t1
            v[0] = t1 + t2
        }
        for (i in 0..7) h[i] += v[i]
    }

    companion object {
        private const val BLOCK = 64

        fun getInstance(algorithm: String): MessageDigest {
            require(algorithm == "SHA-256") { "Unsupported digest $algorithm" }
            return MessageDigest()
        }

        private fun words(text: String) = IntArray(text.length / 8) { text.substring(8 * it, 8 * it + 8).toUInt(16).toInt() }

        private val INITIAL = words("6a09e667bb67ae853c6ef372a54ff53a510e527f9b05688c1f83d9ab5be0cd19")
        private val K = words(
            "428a2f9871374491b5c0fbcfe9b5dba53956c25b59f111f1923f82a4ab1c5ed5d807aa9812835b01243185be550c7dc3" +
                "72be5d7480deb1fe9bdc06a7c19bf174e49b69c1efbe47860fc19dc6240ca1cc2de92c6f4a7484aa5cb0a9dc76f988da" +
                "983e5152a831c66db00327c8bf597fc7c6e00bf3d5a7914706ca63511429296727b70a852e1b21384d2c6dfc53380d13" +
                "650a7354766a0abb81c2c92e92722c85a2bfe8a1a81a664bc24b8b70c76c51a3d192e819d6990624f40e3585106aa070" +
                "19a4c1161e376c082748774c34b0bcb5391c0cb34ed8aa4a5b9cca4f682e6ff3748f82ee78a5636f84c878148cc70208" +
                "90befffaa4506cebbef9a3f7c67178f2",
        )
    }
}

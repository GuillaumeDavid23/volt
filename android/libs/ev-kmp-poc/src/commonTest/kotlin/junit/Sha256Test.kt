import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals

class Sha256Test {
    private fun sha(text: String, cut: Int): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = text.encodeToByteArray()
        for (from in bytes.indices step cut) digest.update(bytes, from, minOf(cut, bytes.size - from))
        return digest.digest().joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
    }

    /** FIPS 180-4 examples, and one million letters fed in pieces that never match the 64-byte blocks. */
    @Test
    fun knownDigests() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", sha("", 1))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha("abc", 1))
        val twoBlocks = "abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"
        val expected = "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1"
        for (cut in listOf(1, 7, 55, 56, 64)) assertEquals(expected, sha(twoBlocks, cut))
        val million = "cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0"
        for (cut in listOf(63, 1000, 65536)) assertEquals(million, sha("a".repeat(1_000_000), cut))
    }
}

package fr.hexoria.volt.ev.packs

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Ed25519Test {
    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    /** RFC 8032 §7.1, tests 1 and 2. */
    @Test
    fun rfc8032Vectors() {
        val pk1 = hex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")
        val sig1 = hex(
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155" +
                "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b",
        )
        assertTrue(Ed25519.verify(pk1, ByteArray(0), sig1))
        assertFalse(Ed25519.verify(pk1, byteArrayOf(0), sig1))
        val pk2 = hex("3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c")
        val sig2 = hex(
            "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da" +
                "085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00",
        )
        assertTrue(Ed25519.verify(pk2, byteArrayOf(0x72), sig2))
        assertFalse(Ed25519.verify(pk1, byteArrayOf(0x72), sig2))
    }

    /** A manifest signed by `openssl pkeyutl -sign -rawin`, the command of the PC (docs/volt/DATA_KEYS.md). */
    @Test
    fun opensslSignatureAndPem() {
        val pem = """
            -----BEGIN PUBLIC KEY-----
            MCowBQYDK2VwAyEA6dWj31uQWgyHZJAZqKnZ3m4m1exWnZ0QTtheg8wnPpE=
            -----END PUBLIC KEY-----
        """.trimIndent()
        val key = Ed25519.publicKeyFromPem(pem)
        val message = "{\"schema\": 2, \"x\": \"é\"}".toByteArray(Charsets.UTF_8)
        val sig = hex(
            "69e5fc2d69fb1889888e51aa49ca8b19703eba9bcad177ad614900be32357354" +
                "c28cb437b81ff53e215db30a6d7bcba0453887d3e28e650ff8c7c5f8180ac50a",
        )
        assertTrue(Ed25519.verify(key, message, sig))
        val tampered = message.copyOf().also { it[2] = 'S'.code.toByte() }
        assertFalse(Ed25519.verify(key, tampered, sig))
        assertFalse(Ed25519.verify(key, message, sig.copyOf(63)))
    }

    @Test
    fun theShippedDataKeysAreEd25519PublicKeys() {
        val dir = File("../../app/src/main/assets/volt/data-keys").takeIf { it.isDirectory } ?: return
        val keys = dir.listFiles { f -> f.name.endsWith(".pub.pem") }.orEmpty()
        assertTrue("at most two keys (current and next)", keys.size <= 2)
        for (k in keys) assertEquals(k.name, 32, Ed25519.publicKeyFromPem(k.readText()).size)
    }
}

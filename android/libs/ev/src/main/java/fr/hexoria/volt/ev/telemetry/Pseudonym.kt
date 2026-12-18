package fr.hexoria.volt.ev.telemetry

import java.security.MessageDigest

/**
 * Pseudonymous ids: SHA-256 of a per-install random salt and the raw id, truncated. The server never sees the raw id
 * (garage entry, Android id…) and two installs give unrelated pseudonyms. A new salt (reset in the telemetry screen)
 * unlinks future data from past data.
 */
object Pseudonym {
    private const val HEX_CHARS = 16

    fun of(salt: String, raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("$salt\u0000$raw".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(HEX_CHARS)
    }
}

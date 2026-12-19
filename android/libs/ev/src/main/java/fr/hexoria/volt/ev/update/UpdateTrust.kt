package fr.hexoria.volt.ev.update

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.time.Instant

/** ISO-8601 instants of the manifests ("2026-12-20T09:00:00Z"). */
internal object IsoTime {
    fun parseMs(s: String): Long = try {
        Instant.parse(s).toEpochMilli()
    } catch (e: java.time.format.DateTimeParseException) {
        throw IllegalArgumentException("bad instant $s", e)
    }
}

/**
 * Manifest signing keys: M1 signs, M1-secours only replaces it if it is lost or leaked (docs/volt/UPDATES_KEYS.md).
 * Certificates are public; they are compiled in so a tampered server cannot change them.
 */
object UpdateKeys {
    /** CN=VoltNav Manifest M1, SHA-256 b9bd6f93…e521 (android/app/update-keys/m1.crt). */
    const val M1_PEM = """-----BEGIN CERTIFICATE-----
MIIBlTCCATqgAwIBAgIJANEpYHWUcVBqMAoGCCqGSM49BAMCMD0xCzAJBgNVBAYT
AkZSMRAwDgYDVQQKEwdIZXhvcmlhMRwwGgYDVQQDExNWb2x0TmF2IE1hbmlmZXN0
IE0xMCAXDTI2MTIxOTE0MDQwMVoYDzIwNTYxMjExMTQwNDAxWjA9MQswCQYDVQQG
EwJGUjEQMA4GA1UEChMHSGV4b3JpYTEcMBoGA1UEAxMTVm9sdE5hdiBNYW5pZmVz
dCBNMTBZMBMGByqGSM49AgEGCCqGSM49AwEHA0IABAmXHbN4hOad/fmlsF06TQph
IRtnQ55fk8PZNC9C1tzkbirgYfIING5a1W2VCxtM/USlc8ByT4edPwBolZPT+Dqj
ITAfMB0GA1UdDgQWBBSMG132z91eV87rH2497kje0nlTDDAKBggqhkjOPQQDAgNJ
ADBGAiEAx36vGS4e8CgI2x/EnPToZc2XRmZBr9URmCjkk+sb0KgCIQDTWn0KbZ7d
266t2NorcyWXAqQ5dF4ALcXaRMedDVbjig==
-----END CERTIFICATE-----"""

    /** CN=VoltNav Manifest M1 secours, SHA-256 8e29c9f6…3189 (android/app/update-keys/m1-secours.crt). */
    const val M1_SECOURS_PEM = """-----BEGIN CERTIFICATE-----
MIIBozCCAUqgAwIBAgIJAM3zQtspAq9mMAoGCCqGSM49BAMCMEUxCzAJBgNVBAYT
AkZSMRAwDgYDVQQKEwdIZXhvcmlhMSQwIgYDVQQDExtWb2x0TmF2IE1hbmlmZXN0
IE0xIHNlY291cnMwIBcNMjYxMjE5MTQwNDAxWhgPMjA1NjEyMTExNDA0MDFaMEUx
CzAJBgNVBAYTAkZSMRAwDgYDVQQKEwdIZXhvcmlhMSQwIgYDVQQDExtWb2x0TmF2
IE1hbmlmZXN0IE0xIHNlY291cnMwWTATBgcqhkjOPQIBBggqhkjOPQMBBwNCAAQQ
M7StepI+wCzpsdEKu0E4HMgppf5PNZCMH0fCLSUOaxGU20XlynkUN8QftSEswtKG
2l3Q064ONGiAXkkzBXK6oyEwHzAdBgNVHQ4EFgQUAM1oMAXm6KmxaIuzR6pYf3xe
5R8wCgYIKoZIzj0EAwIDRwAwRAIgMRZJg+AsUsxgP2Qyz3/OLhxdqvWEVIJ9tMGB
cWMsXRACIHpw5hUKK6h5df1JykApBq6ncOq1jLv0Vlh2E6ZkHqDm
-----END CERTIFICATE-----"""

    /** K1, the private APK signing key (android/app/update-keys/k1.sha256). Updates must be signed by it. */
    const val K1_SHA256 = "83a854f45e940b4c60275b2a2c1fffdb494a00aea72c62a1383855e284ac6b5f"

    fun publicKey(pem: String): PublicKey = certificate(pem).publicKey

    fun certificate(pem: String): X509Certificate = CertificateFactory.getInstance(
        "X.509",
    ).generateCertificate(ByteArrayInputStream(pem.toByteArray())) as X509Certificate

    /** The production verifier: M1 first, then M1-secours. */
    fun production(): ManifestVerifier = ManifestVerifier(
        listOf(
            "M1" to publicKey(M1_PEM),
            "M1-secours" to publicKey(M1_SECOURS_PEM),
        ),
    )
}

/** Checks the detached ECDSA P-256 / SHA-256 signature (DER) of the exact manifest bytes. */
class ManifestVerifier(private val keys: List<Pair<String, PublicKey>>) {
    /** Returns the id of the key that signed [manifest], or null when no trusted key did. */
    fun signer(manifest: ByteArray, signature: ByteArray): String? = keys.firstOrNull { (_, key) ->
        try {
            Signature.getInstance("SHA256withECDSA").run {
                initVerify(key)
                update(manifest)
                verify(signature)
            }
        } catch (@Suppress("SwallowedException") e: java.security.SignatureException) {
            false // a malformed DER signature is just an invalid one
        }
    }?.first
}

/** Streams the SHA-256 of a download, so the file is checked while it arrives. */
class Sha256Stream {
    private val digest = MessageDigest.getInstance("SHA-256")
    var bytes = 0L
        private set

    fun update(buffer: ByteArray, offset: Int = 0, length: Int = buffer.size) {
        digest.update(buffer, offset, length)
        bytes += length
    }

    fun hex(): String = digest.digest().joinToString("") { "%02x".format(it) }

    companion object {
        fun of(data: ByteArray): String = Sha256Stream().apply { update(data) }.hex()
    }
}

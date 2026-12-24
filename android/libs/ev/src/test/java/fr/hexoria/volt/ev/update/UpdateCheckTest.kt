package fr.hexoria.volt.ev.update

import java.io.File
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {
    private val pair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()
    private val stranger = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()
    private val check = UpdateCheck(ManifestVerifier(listOf("M1" to pair.public)))
    private val now = Instant.parse("2026-12-20T10:00:00Z").toEpochMilli()
    private val app = InstalledApp("fr.hexoria.volt.debug", 30507718, 36, listOf("arm64-v8a"), UpdateChannel.BETA)
    private val sha = "a".repeat(64)

    private fun release(vc: Long, minInstalled: Long = 0, abis: String = "\"arm64-v8a\"", minSdk: Int = 23) = """
        {"version_code": $vc, "version_name": "v$vc", "commit": "abc", "size": 1000, "sha256": "$sha",
         "url": "https://volt.hexoria.fr/updates/v1/apk/$vc.apk", "min_sdk": $minSdk, "abis": [$abis],
         "min_installed_version_code": $minInstalled, "published_at": "2026-12-20T09:00:00Z",
         "notes": {"fr": {"title": "Version $vc", "highlights": ["Un", "Deux"]}}, "critical": false}
    """.trimIndent()

    @Suppress("LongParameterList")
    private fun manifest(
        channel: String = "beta",
        sequence: Long = 5,
        releases: List<String> = listOf(release(30507800)),
        revoked: String = "[]",
        expires: String = "2027-01-19T09:00:00Z",
        appId: String = "fr.hexoria.volt.debug",
        cert: String = UpdateKeys.K1_SHA256,
    ) = """
        {"schema": 1, "channel": "$channel", "sequence": $sequence, "issued_at": "2026-12-20T09:00:00Z",
         "expires_at": "$expires", "key_id": "M1", "app_id": "$appId", "signing_cert_sha256": ["$cert"],
         "releases": [${releases.joinToString(",")}], "revoked": $revoked}
    """.trimIndent()

    private fun signed(
        json: String,
        channel: UpdateChannel = UpdateChannel.BETA,
        key: PrivateKey = pair.private,
    ): SignedManifest {
        val bytes = json.toByteArray()
        val sig = Signature.getInstance("SHA256withECDSA").run {
            initSign(key)
            update(bytes)
            sign()
        }
        return SignedManifest(channel, bytes, sig)
    }

    private fun decide(vararg m: SignedManifest, last: Map<UpdateChannel, Long> = emptyMap(), a: InstalledApp = app) =
        check.decide(a, m.toList(), last, now)

    @Test
    fun offersTheNewestFittingRelease() {
        val d = decide(signed(manifest(releases = listOf(release(30507800), release(30507900), release(30507700)))))
        assertEquals(30507900L, (d as UpdateDecision.Available).release.versionCode)
        assertEquals("Version 30507900", d.release.notesFor("en")?.title)
    }

    @Test
    fun aHeldVersionLeavesTheOneBefore() {
        val m = signed(manifest(releases = listOf(release(30507800), release(30507900))))
        val held = check.decide(app, listOf(m), emptyMap(), now, setOf(30507900L)) as UpdateDecision.Available
        assertEquals(30507800L, held.release.versionCode)
        assertEquals(
            UpdateDecision.UpToDate,
            check.decide(app, listOf(m), emptyMap(), now, setOf(30507800L, 30507900L)),
        )
    }

    @Test
    fun onlyTheDevelopmentChannelReadsDevelopmentVersions() {
        val dev = signed(manifest(channel = "dev"), UpdateChannel.DEV)
        assertEquals(UpdateDecision.UpToDate, decide(dev, a = app.copy(channel = UpdateChannel.ALPHA)))
        assertTrue(decide(dev, a = app.copy(channel = UpdateChannel.DEV)) is UpdateDecision.Available)
    }

    @Test
    fun nothingNewerIsUpToDate() {
        assertEquals(UpdateDecision.UpToDate, decide(signed(manifest(releases = listOf(release(30507718))))))
    }

    @Test
    fun aForgedOrAlteredManifestIsIgnored() {
        assertEquals(
            UpdateDecision.NoTrustedManifest(mapOf(UpdateChannel.BETA to ManifestProblem.BAD_SIGNATURE)),
            decide(signed(manifest(), key = stranger.private)),
        )
        val good = signed(manifest())
        val altered =
            SignedManifest(
                good.channel,
                good.bytes.copyOf().also {
                    it[it.size - 3] = 'x'.code.toByte()
                },
                good.signature,
            )
        assertTrue(decide(altered) is UpdateDecision.NoTrustedManifest)
    }

    @Test
    fun replayExpiryAppAndCertificateAreChecked() {
        fun problem(m: SignedManifest, last: Map<UpdateChannel, Long> = emptyMap()) =
            (decide(m, last = last) as UpdateDecision.NoTrustedManifest).problems[UpdateChannel.BETA]
        assertEquals(ManifestProblem.REPLAYED, problem(signed(manifest(sequence = 4)), mapOf(UpdateChannel.BETA to 5L)))
        assertTrue(
            decide(signed(manifest(sequence = 5)), last = mapOf(UpdateChannel.BETA to 5L)) is UpdateDecision.Available,
        )
        assertEquals(ManifestProblem.EXPIRED, problem(signed(manifest(expires = "2026-12-20T09:59:00Z"))))
        assertEquals(ManifestProblem.WRONG_APP, problem(signed(manifest(appId = "fr.hexoria.volt"))))
        assertEquals(ManifestProblem.WRONG_SIGNING_CERT, problem(signed(manifest(cert = "b".repeat(64)))))
        assertEquals(ManifestProblem.WRONG_CHANNEL, problem(signed(manifest(channel = "alpha"))))
        assertEquals(ManifestProblem.MALFORMED, problem(signed("{\"schema\": 2}")))
    }

    @Test
    fun channelsIncludeSaferOnesOnly() {
        val alpha = signed(manifest(channel = "alpha", releases = listOf(release(30508000))), UpdateChannel.ALPHA)
        val stable = signed(manifest(channel = "stable", releases = listOf(release(30507750))), UpdateChannel.STABLE)
        val d = decide(alpha, stable)
        assertEquals(30507750L, (d as UpdateDecision.Available).release.versionCode)
        assertEquals(UpdateChannel.STABLE, d.channel)
        val onAlpha = decide(alpha, stable, a = app.copy(channel = UpdateChannel.ALPHA)) as UpdateDecision.Available
        assertEquals(30508000L, onAlpha.release.versionCode)
    }

    @Test
    fun deviceLimitsAndTheBridgeVersionAreRespected() {
        val m = signed(manifest(releases = listOf(release(30509000, minInstalled = 30508000), release(30508000))))
        assertEquals(30508000L, (decide(m) as UpdateDecision.Available).release.versionCode)
        assertEquals(
            UpdateDecision.UpToDate,
            decide(signed(manifest(releases = listOf(release(30509000, abis = "\"x86_64\""))))),
        )
        assertEquals(
            UpdateDecision.UpToDate,
            decide(signed(manifest(releases = listOf(release(30509000, minSdk = 37))))),
        )
    }

    @Test
    fun revokedVersionsAreNeverOfferedAndTheInstalledOneIsFlagged() {
        val revoked = """[{"version_code": 30507800, "reason": "plantage"},
            {"version_code": 30507718, "reason": "OBD2", "replaced_by": 30507900}]"""
        val d = decide(signed(manifest(releases = listOf(release(30507800), release(30507900)), revoked = revoked)))
        d as UpdateDecision.Available
        assertEquals(30507900L, d.release.versionCode)
        assertEquals("OBD2", d.revokedInstalled?.reason)
        val alone = decide(signed(manifest(releases = listOf(release(30507800)), revoked = revoked)))
        assertEquals(30507900L, (alone as UpdateDecision.InstalledRevoked).revoked.replacedBy)
    }

    @Test
    fun theManifestRefusesPlainHttpDownloads() {
        val json = manifest(releases = listOf(release(30507800).replace("https://", "http://")))
        assertEquals(
            ManifestProblem.MALFORMED,
            (decide(signed(json)) as UpdateDecision.NoTrustedManifest).problems[UpdateChannel.BETA],
        )
    }

    @Test
    fun downloadedApkChecks() {
        val r = UpdateManifest.parse(manifest()).releases.single()
        val ok = ApkFacts("fr.hexoria.volt.debug", 30507800, listOf(UpdateKeys.K1_SHA256), sha, 1000)
        assertNull(DownloadedApkCheck.problem(ok, r, "fr.hexoria.volt.debug", 30507718))
        fun p(f: ApkFacts) = DownloadedApkCheck.problem(f, r, "fr.hexoria.volt.debug", 30507718)
        assertEquals(ApkProblem.SIZE, p(ok.copy(fileSize = 999)))
        assertEquals(ApkProblem.CHECKSUM, p(ok.copy(fileSha256 = "b".repeat(64))))
        assertEquals(ApkProblem.OTHER_PACKAGE, p(ok.copy(packageName = "com.evil")))
        assertEquals(ApkProblem.NOT_AN_APK, p(ok.copy(packageName = null)))
        assertEquals(ApkProblem.VERSION, p(ok.copy(versionCode = 30507801)))
        assertEquals(
            ApkProblem.SIGNER,
            p(ok.copy(signerSha256 = listOf("96d6288178b01b869bd3ffbf95b33beede230168df882a1d7a4bb28b853459f4"))),
        )
        assertEquals(ApkProblem.NOT_NEWER, DownloadedApkCheck.problem(ok, r, "fr.hexoria.volt.debug", 30507800))
        assertTrue(DownloadedApkCheck.hasRoomFor(r, 2000 + DownloadedApkCheck.SPACE_MARGIN_BYTES))
        assertFalse(DownloadedApkCheck.hasRoomFor(r, 1999 + DownloadedApkCheck.SPACE_MARGIN_BYTES))
    }

    @Test
    fun compiledKeysMatchThePublicFilesOfTheRepository() {
        val dir = File("../../app/update-keys").takeIf { it.isDirectory } ?: return
        fun fp(pem: String) = MessageDigest.getInstance("SHA-256").digest(UpdateKeys.certificate(pem).encoded)
            .joinToString("") { "%02x".format(it) }
        assertEquals(fp(File(dir, "m1.crt").readText()), fp(UpdateKeys.M1_PEM))
        assertEquals(fp(File(dir, "m1-secours.crt").readText()), fp(UpdateKeys.M1_SECOURS_PEM))
        assertEquals("b9bd6f93732ebdac23bfdf2c6ac8004c0991ddbb6687e343d19b96d1d5b3e521", fp(UpdateKeys.M1_PEM))
        assertEquals(File(dir, "k1.sha256").readText().trim(), UpdateKeys.K1_SHA256)
        UpdateKeys.production() // both certificates load
    }

    @Test
    fun aManifestSignedByTheServerToolsIsAccepted() {
        // Written by tools/volt/update_manifest.py and signed by sign_manifest.sh (openssl, DER), with throwaway keys.
        val dir = File("src/test/resources/update")
        val verifier = ManifestVerifier(listOf("M1" to UpdateKeys.publicKey(File(dir, "m1-test.crt").readText())))
        val k1 = "55f880eae819de2a7d9d8d70e15cba31f59ea7f9c3483d34f0f309d20e6e47d9"
        val m = SignedManifest(
            UpdateChannel.BETA,
            File(dir, "beta.json").readBytes(),
            File(dir, "beta.json.sig").readBytes(),
        )
        val old = app.copy(versionCode = 30507600)
        val d = UpdateCheck(verifier, k1).decide(old, listOf(m), emptyMap(), now)
        assertEquals(30507718L, (d as UpdateDecision.Available).release.versionCode)
        val altered = m.bytes.copyOf().also { it[it.size / 2] = 'x'.code.toByte() }
        val tampered = SignedManifest(UpdateChannel.BETA, altered, m.signature)
        val refused = UpdateCheck(verifier, k1).decide(old, listOf(tampered), emptyMap(), now)
        assertTrue(refused is UpdateDecision.NoTrustedManifest)
    }

    @Test
    fun streamedChecksumMatchesTheWholeOne() {
        val data = ByteArray(10_000) { (it % 251).toByte() }
        val s = Sha256Stream()
        s.update(data, 0, 4000)
        s.update(data, 4000, 6000)
        assertEquals(Sha256Stream.of(data), s.hex())
        assertEquals(10_000L, s.bytes)
    }
}

package fr.hexoria.volt.ev.update

/** What the installed app is, for choosing an update. */
data class InstalledApp(
    val appId: String,
    val versionCode: Long,
    val sdkInt: Int,
    val abis: List<String>,
    /** Channel chosen in Réglages → Mises à jour. */
    val channel: UpdateChannel,
)

/** A manifest as downloaded: exact bytes and detached signature. */
class SignedManifest(val channel: UpdateChannel, val bytes: ByteArray, val signature: ByteArray)

/** Why a downloaded manifest was set aside. Shown in plain words in the settings screen. */
enum class ManifestProblem {
    BAD_SIGNATURE,
    MALFORMED,
    WRONG_CHANNEL,
    WRONG_APP,
    WRONG_SIGNING_CERT,
    REPLAYED,
    EXPIRED,
}

/** Result of a check. */
sealed interface UpdateDecision {
    /** Nothing newer for this device. */
    data object UpToDate : UpdateDecision

    /** A newer version to offer. [revokedInstalled] = the installed one was taken back (offer it first). */
    data class Available(
        val release: UpdateRelease,
        val channel: UpdateChannel,
        val revokedInstalled: RevokedRelease?,
    ) : UpdateDecision

    /** The installed version was taken back but no replacement is offered to this device yet. */
    data class InstalledRevoked(val revoked: RevokedRelease) : UpdateDecision

    /** No usable manifest: every one was set aside for a reason. */
    data class NoTrustedManifest(val problems: Map<UpdateChannel, ManifestProblem>) : UpdateDecision
}

/**
 * Chooses the update for this device from the channel manifests (docs/volt/UPDATES.md §4 and §6). Pure logic: the
 * caller downloads the manifests and keeps [lastSequences] between checks so an old manifest cannot be replayed.
 */
class UpdateCheck(
    private val verifier: ManifestVerifier,
    private val trustedApkCertSha256: String = UpdateKeys.K1_SHA256,
    private val clockSkewMs: Long = CLOCK_SKEW_MS,
) {
    /** Manifests accepted by the last [decide], with the sequence to remember for each channel. */
    var accepted: Map<UpdateChannel, UpdateManifest> = emptyMap()
        private set

    var problems: Map<UpdateChannel, ManifestProblem> = emptyMap()
        private set

    fun decide(
        app: InstalledApp,
        manifests: List<SignedManifest>,
        lastSequences: Map<UpdateChannel, Long>,
        nowMs: Long,
        /** Versions the tester server holds back for this phone (staged rollout): it can withhold, never impose. */
        held: Set<Long> = emptySet(),
    ): UpdateDecision {
        val readable = app.channel.readable()
        val ok = mutableMapOf<UpdateChannel, UpdateManifest>()
        val bad = mutableMapOf<UpdateChannel, ManifestProblem>()
        for (m in manifests.filter { it.channel in readable }) {
            when (val r = accept(app, m, lastSequences[m.channel], nowMs)) {
                is UpdateManifest -> ok[m.channel] = r
                is ManifestProblem -> bad[m.channel] = r
            }
        }
        accepted = ok
        problems = bad
        if (ok.isEmpty()) return if (bad.isEmpty()) UpdateDecision.UpToDate else UpdateDecision.NoTrustedManifest(bad)

        val revoked = ok.values.flatMap { it.revoked }
        val revokedCodes = revoked.map { it.versionCode }.toSet()
        val installedRevoked = revoked.firstOrNull { it.versionCode == app.versionCode }
        val best = ok.entries
            .flatMap { (channel, m) -> m.releases.map { it to channel } }
            .filter { (r, _) -> r.versionCode !in revokedCodes && r.versionCode !in held && fits(app, r) }
            .maxByOrNull { (r, _) -> r.versionCode }
        return when {
            best != null -> UpdateDecision.Available(best.first, best.second, installedRevoked)
            installedRevoked != null -> UpdateDecision.InstalledRevoked(installedRevoked)
            else -> UpdateDecision.UpToDate
        }
    }

    private fun accept(app: InstalledApp, m: SignedManifest, lastSequence: Long?, nowMs: Long): Any {
        if (verifier.signer(m.bytes, m.signature) == null) return ManifestProblem.BAD_SIGNATURE
        val manifest = try {
            UpdateManifest.parse(m.bytes.toString(Charsets.UTF_8))
        } catch (@Suppress("SwallowedException") e: IllegalArgumentException) {
            return ManifestProblem.MALFORMED // the reason is the problem itself
        }
        return when {
            manifest.channel != m.channel -> ManifestProblem.WRONG_CHANNEL
            manifest.appId != app.appId -> ManifestProblem.WRONG_APP
            trustedApkCertSha256 !in manifest.signingCertSha256 -> ManifestProblem.WRONG_SIGNING_CERT
            lastSequence != null && manifest.sequence < lastSequence -> ManifestProblem.REPLAYED
            nowMs > manifest.expiresAtMs || manifest.issuedAtMs > nowMs + clockSkewMs -> ManifestProblem.EXPIRED
            else -> manifest
        }
    }

    private fun fits(app: InstalledApp, r: UpdateRelease): Boolean = r.versionCode > app.versionCode &&
        r.minSdk <= app.sdkInt &&
        (r.abis.isEmpty() || r.abis.any { it in app.abis }) &&
        // A device still on the old key must take the bridge version first (UPDATES_KEYS.md §2).
        app.versionCode >= r.minInstalledVersionCode

    companion object {
        /** A phone clock a little ahead or behind must not hide a fresh manifest. */
        const val CLOCK_SKEW_MS = 10 * 60 * 1000L
    }
}

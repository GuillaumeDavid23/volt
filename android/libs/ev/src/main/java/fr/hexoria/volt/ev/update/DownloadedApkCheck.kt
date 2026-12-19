package fr.hexoria.volt.ev.update

/** What Android reads from a downloaded APK (PackageManager.getPackageArchiveInfo with its signing certificates). */
data class ApkFacts(
    val packageName: String?,
    val versionCode: Long,
    /** SHA-256 of the current signer certificate(s), lowercase hex. With a rotation, the newest signer. */
    val signerSha256: List<String>,
    val fileSha256: String,
    val fileSize: Long,
)

/** Why a downloaded APK is refused. Any refusal deletes the file and installs nothing (UPDATES.md §6). */
enum class ApkProblem {
    SIZE,
    CHECKSUM,
    NOT_AN_APK,
    OTHER_PACKAGE,
    VERSION,
    NOT_NEWER,
    SIGNER,
}

object DownloadedApkCheck {
    /** Free space needed before a download starts: twice the APK (download + install copy) plus a margin. */
    const val SPACE_MARGIN_BYTES = 200L * 1024 * 1024

    fun hasRoomFor(release: UpdateRelease, freeBytes: Long): Boolean =
        freeBytes >= 2 * release.size + SPACE_MARGIN_BYTES

    /** Every check before installing; null = the APK may be installed. */
    fun problem(
        facts: ApkFacts,
        release: UpdateRelease,
        appId: String,
        installedVersionCode: Long,
        trustedCertSha256: String = UpdateKeys.K1_SHA256,
    ): ApkProblem? = when {
        facts.fileSize != release.size -> ApkProblem.SIZE
        !facts.fileSha256.equals(release.sha256, ignoreCase = true) -> ApkProblem.CHECKSUM
        facts.packageName == null -> ApkProblem.NOT_AN_APK
        facts.packageName != appId -> ApkProblem.OTHER_PACKAGE
        facts.versionCode != release.versionCode -> ApkProblem.VERSION
        facts.versionCode <= installedVersionCode -> ApkProblem.NOT_NEWER
        facts.signerSha256.none { it.equals(trustedCertSha256, ignoreCase = true) } -> ApkProblem.SIGNER
        else -> null
    }
}

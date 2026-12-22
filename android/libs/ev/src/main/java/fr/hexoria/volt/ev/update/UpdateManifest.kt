package fr.hexoria.volt.ev.update

import fr.hexoria.volt.ev.voice.natural.MiniJson

/** Update channels, from the most to the least adventurous. A device on a channel also reads the safer ones. */
enum class UpdateChannel(val id: String) {
    DEV("dev"),
    ALPHA("alpha"),
    BETA("beta"),
    STABLE("stable"),
    ;

    /** The channels a device subscribed to this one reads: itself and every safer one. */
    fun readable(): List<UpdateChannel> = entries.filter { it.ordinal >= ordinal }

    companion object {
        fun of(id: String?): UpdateChannel? = entries.firstOrNull { it.id == id }
    }
}

/** Release notes in one language. */
data class ReleaseNotes(val title: String, val highlights: List<String>)

/** One downloadable version, as published in a signed manifest (docs/volt/UPDATES.md §4). */
data class UpdateRelease(
    val versionCode: Long,
    val versionName: String,
    val commit: String,
    val size: Long,
    val sha256: String,
    val url: String,
    val minSdk: Int,
    val abis: List<String>,
    /** Devices below this version must first install the version that bridges to it (signing key rotation). */
    val minInstalledVersionCode: Long,
    val publishedAt: String,
    val notes: Map<String, ReleaseNotes>,
    val critical: Boolean,
) {
    fun notesFor(language: String): ReleaseNotes? = notes[language] ?: notes["fr"] ?: notes.values.firstOrNull()
}

/** A version taken back: never offered again, and a device running it is told to update. */
data class RevokedRelease(val versionCode: Long, val reason: String, val replacedBy: Long?)

/** A channel manifest: what the private update server offers, signed by M1 or M1-secours. */
data class UpdateManifest(
    val channel: UpdateChannel,
    val sequence: Long,
    val issuedAtMs: Long,
    val expiresAtMs: Long,
    val keyId: String,
    val appId: String,
    val signingCertSha256: List<String>,
    val releases: List<UpdateRelease>,
    val revoked: List<RevokedRelease>,
) {
    companion object {
        const val SCHEMA = 1L
        private val SHA256 = Regex("^[0-9a-f]{64}$")

        /** Parses a manifest. Throws [IllegalArgumentException] for anything malformed or of another schema. */
        fun parse(json: String): UpdateManifest {
            val root = MiniJson.parse(json) as? Map<*, *>
            requireNotNull(root) { "manifest is not an object" }
            require(root.long("schema") == SCHEMA) { "unknown manifest schema ${root["schema"]}" }
            val channel = requireNotNull(UpdateChannel.of(root.string("channel"))) { "unknown channel" }
            return UpdateManifest(
                channel = channel,
                sequence = root.long("sequence"),
                issuedAtMs = IsoTime.parseMs(root.string("issued_at")),
                expiresAtMs = IsoTime.parseMs(root.string("expires_at")),
                keyId = root.string("key_id"),
                appId = root.string("app_id"),
                signingCertSha256 = root.list("signing_cert_sha256").map { sha(it as? String) },
                releases = root.list("releases").map {
                    release(requireNotNull(it as? Map<*, *>) { "release is not an object" })
                },
                revoked = (root["revoked"] as? List<*>).orEmpty().map { r ->
                    val m = requireNotNull(r as? Map<*, *>) { "revoked entry is not an object" }
                    RevokedRelease(
                        m.long("version_code"),
                        m["reason"] as? String ?: "",
                        (m["replaced_by"] as? Number)?.toLong(),
                    )
                },
            )
        }

        private fun release(m: Map<*, *>): UpdateRelease {
            val url = m.string("url")
            require(url.startsWith("https://")) { "release url must be https" }
            val size = m.long("size")
            require(size > 0) { "release size must be positive" }
            return UpdateRelease(
                versionCode = m.long("version_code"),
                versionName = m.string("version_name"),
                commit = m["commit"] as? String ?: "",
                size = size,
                sha256 = sha(m["sha256"] as? String),
                url = url,
                minSdk = (m["min_sdk"] as? Number)?.toInt() ?: 0,
                abis = (m["abis"] as? List<*>).orEmpty().filterIsInstance<String>(),
                minInstalledVersionCode = (m["min_installed_version_code"] as? Number)?.toLong() ?: 0L,
                publishedAt = m["published_at"] as? String ?: "",
                notes = (m["notes"] as? Map<*, *>).orEmpty().mapNotNull { (lang, v) ->
                    val n = v as? Map<*, *> ?: return@mapNotNull null
                    val title = n["title"] as? String ?: return@mapNotNull null
                    (lang as String) to
                        ReleaseNotes(title, (n["highlights"] as? List<*>).orEmpty().filterIsInstance<String>())
                }.toMap(),
                critical = m["critical"] == true,
            )
        }

        private fun sha(v: String?): String {
            val s = requireNotNull(v?.lowercase()) { "missing sha256" }
            require(SHA256.matches(s)) { "bad sha256 $v" }
            return s
        }

        private fun Map<*, *>.string(key: String): String = requireNotNull(this[key] as? String) { "missing $key" }

        private fun Map<*, *>.long(key: String): Long =
            requireNotNull((this[key] as? Number)?.toLong()) { "missing $key" }

        private fun Map<*, *>.list(key: String): List<*> = requireNotNull(this[key] as? List<*>) { "missing $key" }
    }
}

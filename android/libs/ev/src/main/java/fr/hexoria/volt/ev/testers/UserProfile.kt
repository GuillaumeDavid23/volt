package fr.hexoria.volt.ev.testers

import fr.hexoria.volt.ev.telemetry.Json
import fr.hexoria.volt.ev.voice.natural.MiniJson

/**
 * What the server says about the user of this phone (docs/volt/IDENTITY.md). The profile, the telemetry and the tester
 * programme are three separate things: none opens another.
 */
data class UserProfile(
    /** UUID, the only key of a profile; never shown. */
    val userId: String,
    /** Null for a volunteer without a profile, or a tester who never chose one. */
    val username: String?,
    val email: String?,
    val tester: Boolean,
    /** This phone may send measurements. What it sends stays decided by the levels chosen on it. */
    val telemetry: Boolean,
) {
    fun encode(): String = Json.write(
        mapOf(
            "user_id" to userId,
            "username" to username,
            "email" to email,
            "tester" to tester,
            "telemetry" to telemetry,
        ),
    )

    companion object {
        fun decode(s: String?): UserProfile? = runCatching { of(MiniJson.parse(s.orEmpty())) }.getOrNull()

        /** Null when the answer is not a profile. */
        fun of(value: Any?): UserProfile? {
            val m = value as? Map<*, *> ?: return null
            return UserProfile(
                m["user_id"] as? String ?: return null,
                m["username"] as? String,
                m["email"] as? String,
                m["tester"] == true,
                m["telemetry"] == true,
            )
        }
    }
}

/**
 * The access of this phone. [key] must be stored encrypted; [recoveryCode] is shown once and never stored: whoever
 * holds it opens the profile. Null for a volunteer, who has nothing to recover.
 */
class UserAccess(val device: String, val key: String, val recoveryCode: String?, val profile: UserProfile) {
    /** Never the secrets, even in a log. */
    override fun toString(): String = "UserAccess(device=$device)"

    companion object {
        fun of(value: Any?): UserAccess? {
            val m = value as? Map<*, *> ?: return null
            return UserAccess(
                m["device"] as? String ?: return null,
                m["key"] as? String ?: return null,
                m["recovery_code"] as? String,
                UserProfile.of(m) ?: return null,
            )
        }
    }
}

/** What can be said of a user name while it is typed, without the network. The server alone says whether it is free. */
object UsernameRules {
    const val MIN = 3
    const val MAX = 20
    private const val LATIN_END = '\u024F'

    fun wellFormed(name: String): Boolean = name.length in MIN..MAX &&
        name.all { it in "._-" || (it <= LATIN_END && (it.isLetter() || it in '0'..'9')) } &&
        name.count { it !in "._-" } >= MIN
}

/** The recovery code: twenty characters of the invitation alphabet, read and typed the same way. */
object RecoveryCode {
    private const val LENGTH = 20

    fun normalize(typed: String?): String? = TesterCode.normalize(typed, LENGTH)

    fun show(code: String): String = TesterCode.show(code)
}

package fr.hexoria.volt.ev.testers

import fr.hexoria.volt.ev.telemetry.Json

/** Carries one call to the tester server; access is the login and the key of this phone. */
fun interface TesterTransport {
    fun call(method: String, path: String, access: Pair<String, String>?, body: String?): TesterReply
}

/** Calls to the tester server (tools/volt/testers). As blocking as its [transport]. */
class TesterClient(private val transport: TesterTransport) {
    /**
     * [age15]: the person ticked that they are at least fifteen. Without it a new user is refused, `age_required`; and
     * without a [username] nobody has, `username_required` or `taken`. A code for changing phones needs neither.
     */
    fun enroll(code: String, username: String, email: String?, age15: Boolean, phone: Installation) = call(
        "POST",
        "enroll",
        null,
        phone.json(
            "code" to code,
            "username" to username.ifBlank { null },
            "email" to email?.ifBlank { null },
            "age_15" to age15,
        ),
    )

    /** Says which version runs and reads the profile. */
    fun sync(login: String, key: String, versionCode: Int) =
        call("POST", "me", login to key, Json.write(mapOf("version_code" to versionCode)))

    fun report(login: String, key: String, body: String) = call("POST", "reports", login to key, body)

    fun reports(login: String, key: String) = call("GET", "reports", login to key)

    /** Takes back the agreement given for one report: it is erased with its picture. */
    fun eraseReport(login: String, key: String, id: String) = call("DELETE", "reports/$id", login to key)

    fun transfer(login: String, key: String) = call("POST", "transfer", login to key, "{}")

    fun answer(login: String, key: String, mission: String, result: String, comment: String) = call(
        "POST",
        "missions/$mission/answer",
        login to key,
        Json.write(mapOf("result" to result, "comment" to comment)),
    )

    fun export(login: String, key: String) = call("GET", "me/export", login to key)

    fun erase(login: String, key: String) = call("DELETE", "me", login to key)

    // Profile (docs/volt/IDENTITY.md §4). None of these sends a measurement or turns the telemetry on.

    /** Ok with `available`, and `reason` when it is false: `taken`, `reserved` or `bad_username`. */
    fun username(name: String) = call("POST", "username", null, Json.write(mapOf("username" to name)))

    /** Ok holds a [UserAccess]. Refused `taken`: someone was faster than the check. */
    fun register(username: String, email: String?, age15: Boolean, phone: Installation) = call(
        "POST",
        "profile",
        null,
        phone.json("username" to username, "email" to email?.ifBlank { null }, "age_15" to age15),
    )

    /** For a volunteer's telemetry, without a name: only once a level is chosen. Ok holds a [UserAccess]. */
    fun volunteer(age15: Boolean, phone: Installation) = call("POST", "volunteer", null, phone.json("age_15" to age15))

    /** Ok holds a [UserAccess] with a **new** code: the one just used is worth nothing any more. */
    fun recover(recoveryCode: String, phone: Installation) =
        call("POST", "recover", null, phone.json("recovery_code" to recoveryCode))

    /** Null leaves a field as it is; an empty [email] erases it. */
    fun updateProfile(login: String, key: String, username: String? = null, email: String? = null) = call(
        "POST",
        "me/profile",
        login to key,
        Json.write(mapOf("username" to username, "email" to email).filterValues { it != null }),
    )

    fun newRecoveryCode(login: String, key: String) = call("POST", "me/recovery", login to key, "{}")

    /** Contests a [Suspension]; Ok holds the profile. Refused `appeal_waiting` until the last one is answered. */
    fun appeal(login: String, key: String, message: String) =
        call("POST", "me/appeal", login to key, Json.write(mapOf("message" to message)))

    fun join(login: String, key: String, code: String) =
        call("POST", "me/join", login to key, Json.write(mapOf("code" to code)))

    /** Leaves the programme and keeps the profile; without a user name everything is erased (`erased`). */
    fun leaveProgramme(login: String, key: String) = call("DELETE", "me/programme", login to key)

    /** Ok holds `telemetry_token`. To be called after the consent, never before. */
    fun openTelemetry(login: String, key: String) = call("POST", "me/telemetry", login to key, "{}")

    /** Everything measured on all the phones of this user, and the right to send more. */
    fun eraseTelemetry(login: String, key: String) = call("DELETE", "me/telemetry", login to key)

    /** This installation, as the server must know it. [id] is a random UUID made on the phone. */
    data class Installation(val id: String, val versionCode: Int, val platform: String) {
        internal fun json(vararg more: Pair<String, Any?>): String = Json.write(
            mapOf("install_id" to id, "version_code" to versionCode, "platform" to platform) + more,
        )
    }

    private fun call(method: String, path: String, access: Pair<String, String>?, body: String? = null): TesterReply =
        transport.call(method, path, access, body)

    companion object {
        const val BASE = "https://volt.hexoria.fr/testeurs/api/v1"

        /** The access given by an enrolment, or null if the answer is not complete. */
        fun access(value: Any?): TesterAccess? {
            val m = value as? Map<*, *> ?: return null
            return TesterAccess(
                m["device"] as? String ?: return null,
                m["key"] as? String ?: return null,
                TesterProfile.of(m),
                UserProfile.of(m),
            )
        }
    }
}

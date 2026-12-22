package fr.hexoria.volt.ev.testers

import fr.hexoria.volt.ev.telemetry.Json
import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** What came back from the tester server. */
sealed interface TesterReply {
    /** [text] is the answer as received, for a person who asks for their data. */
    class Ok(val value: Any?, val text: String = "") : TesterReply

    /** The server said no: [error] is one of its short codes (`unknown_code`, `expired`, `no_access`...). */
    data class Refused(val status: Int, val error: String) : TesterReply

    /** No answer, or a server in trouble: try later, nothing is lost. */
    data object Unreachable : TesterReply
}

/** Calls to the tester server (tools/volt/testers). Blocking: background thread only. */
class TesterClient(private val base: String = BASE, private val basic: (String) -> String) {
    fun enroll(code: String, installId: String, name: String, email: String?, versionCode: Int): TesterReply = call(
        "POST",
        "enroll",
        null,
        Json.write(
            mapOf(
                "code" to code,
                "install_id" to installId,
                "name" to name,
                "email" to email?.ifBlank { null },
                "version_code" to versionCode,
            ),
        ),
    )

    /** Says which version runs and reads the profile. */
    fun sync(login: String, key: String, versionCode: Int) =
        call("POST", "me", login to key, Json.write(mapOf("version_code" to versionCode)))

    fun report(login: String, key: String, body: String) = call("POST", "reports", login to key, body)

    fun reports(login: String, key: String) = call("GET", "reports", login to key)

    fun transfer(login: String, key: String) = call("POST", "transfer", login to key, "{}")

    fun answer(login: String, key: String, mission: String, result: String, comment: String) = call(
        "POST",
        "missions/$mission/answer",
        login to key,
        Json.write(mapOf("result" to result, "comment" to comment)),
    )

    fun export(login: String, key: String) = call("GET", "me/export", login to key)

    fun erase(login: String, key: String) = call("DELETE", "me", login to key)

    private fun call(method: String, path: String, access: Pair<String, String>?, body: String? = null): TesterReply =
        try {
            val c = URL("$base/$path").openConnection() as HttpURLConnection
            try {
                c.requestMethod = method
                c.connectTimeout = TIMEOUT_MS
                c.readTimeout = TIMEOUT_MS
                c.instanceFollowRedirects = false
                c.useCaches = false
                // The default agent names the phone: the server must not learn it without the technical level.
                c.setRequestProperty("User-Agent", "VoltNav-testers/1")
                access?.let { c.setRequestProperty("Authorization", "Basic " + basic("${it.first}:${it.second}")) }
                if (body != null) {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(body.toByteArray()) }
                }
                read(c)
            } finally {
                c.disconnect()
            }
        } catch (@Suppress("SwallowedException") e: IOException) {
            TesterReply.Unreachable
        }

    private fun read(c: HttpURLConnection): TesterReply {
        val status = c.responseCode
        val text = (
            if (status <
                HTTP_ERROR
            ) {
                c.inputStream
            } else {
                c.errorStream
            }
            )?.use { it.readBytes().toString(Charsets.UTF_8) }
        val value = runCatching { MiniJson.parse(text.orEmpty()) }.getOrNull()
        return when {
            status == HttpURLConnection.HTTP_OK && value != null -> TesterReply.Ok(value, text.orEmpty())

            // A portal page, a proxy or a server in trouble is not a refusal: keep the access and what is waiting.
            status >= HTTP_SERVER_ERROR || value !is Map<*, *> || value["error"] !is String -> TesterReply.Unreachable

            else -> TesterReply.Refused(status, value["error"] as String)
        }
    }

    companion object {
        const val BASE = "https://volt.hexoria.fr/testeurs/api/v1"
        private const val TIMEOUT_MS = 15_000
        private const val HTTP_ERROR = 400
        private const val HTTP_SERVER_ERROR = 500

        /** The access given by an enrolment, or null if the answer is not complete. */
        fun access(value: Any?): TesterAccess? {
            val m = value as? Map<*, *> ?: return null
            return TesterAccess(
                m["device"] as? String ?: return null,
                m["key"] as? String ?: return null,
                m["telemetry_token"] as? String,
                TesterProfile.of(m),
            )
        }
    }
}

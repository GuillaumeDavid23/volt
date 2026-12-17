package fr.hexoria.volt.app.telemetry

import fr.hexoria.volt.ev.telemetry.TelemetryUploader.SendResult
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPOutputStream

/** HTTPS calls to the telemetry server. Runs on the telemetry thread only, never on the main thread. */
@Suppress("SwallowedException") // no network = retry later; nothing to report
object TelemetryHttp {
    private const val TIMEOUT_MS = 15_000

    /** Only HTTPS servers are accepted: the token and the records never travel in clear. */
    fun validUrl(url: String): Boolean = url.startsWith("https://") && url.length > "https://".length

    fun post(baseUrl: String, token: String, body: String): SendResult {
        if (!validUrl(baseUrl) || token.isEmpty()) return SendResult.AUTH_FAILED
        return try {
            val gz = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(body.toByteArray()) } }
            val c = open("$baseUrl/v1/ingest", "POST", token)
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Content-Encoding", "gzip")
            c.setFixedLengthStreamingMode(gz.size())
            c.outputStream.use { gz.writeTo(it) }
            classify(c.responseCode).also { c.disconnect() }
        } catch (e: IOException) {
            SendResult.RETRY
        }
    }

    /** Deletes everything this device sent. Returns the HTTP status, or -1 without network. */
    fun deleteMyData(baseUrl: String, token: String): Int {
        if (!validUrl(baseUrl) || token.isEmpty()) return -1
        return try {
            val c = open("$baseUrl/v1/me/data", "DELETE", token)
            c.responseCode.also { c.disconnect() }
        } catch (e: IOException) {
            -1
        }
    }

    /** Checks the token: GET /v1/me. Returns the HTTP status, or -1 without network. */
    fun check(baseUrl: String, token: String): Int {
        if (!validUrl(baseUrl) || token.isEmpty()) return -1
        return try {
            val c = open("$baseUrl/v1/me", "GET", token)
            c.responseCode.also { c.disconnect() }
        } catch (e: IOException) {
            -1
        }
    }

    private fun open(url: String, method: String, token: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $token")
        }

    @Suppress("MagicNumber")
    fun classify(code: Int): SendResult = when (code) {
        in 200..299 -> SendResult.OK
        401, 403 -> SendResult.AUTH_FAILED
        400, 413, 422 -> SendResult.REJECTED
        else -> SendResult.RETRY
    }
}

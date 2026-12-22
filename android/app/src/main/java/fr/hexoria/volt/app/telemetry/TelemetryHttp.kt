package fr.hexoria.volt.app.telemetry

import fr.hexoria.volt.ev.telemetry.TelemetryUploader.SendResult
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPOutputStream

/** HTTPS calls to the telemetry server. Runs on the telemetry thread only, never on the main thread. */
@Suppress("SwallowedException") // no network = retry later; nothing to report
object TelemetryHttp {
    private const val TIMEOUT_MS = 15_000
    const val NO_NETWORK = -1

    /** Status of the last request (HTTP code, or [NO_NETWORK]): shown on the settings screen. */
    @Volatile
    var lastCode: Int = 0
        private set

    /** Bytes and requests sent since the process started: what the telemetry costs in data. */
    val bytesSent = AtomicLong(0)
    val requests = AtomicLong(0)

    /** Only HTTPS servers are accepted: the token and the records never travel in clear. */
    fun validUrl(url: String): Boolean = url.startsWith("https://") && url.length > "https://".length

    fun post(baseUrl: String, token: String, body: String): SendResult {
        if (!validUrl(baseUrl) || token.isEmpty()) return SendResult.AUTH_FAILED
        val code = postJson("$baseUrl/v1/ingest", token, body)
        return if (code == NO_NETWORK) SendResult.RETRY else classify(code)
    }

    /** One crash report (POST /v1/crash-reports). Returns the HTTP status, or [NO_NETWORK]. */
    fun postCrashReport(baseUrl: String, token: String, body: String): Int {
        if (!validUrl(baseUrl) || token.isEmpty()) return NO_NETWORK
        return postJson("$baseUrl/v1/crash-reports", token, body)
    }

    private fun postJson(url: String, token: String, body: String): Int = try {
        val gz = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(body.toByteArray()) } }
        val c = open(url, "POST", token)
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("Content-Encoding", "gzip")
        c.setFixedLengthStreamingMode(gz.size())
        requests.incrementAndGet()
        bytesSent.addAndGet(gz.size().toLong())
        c.outputStream.use { gz.writeTo(it) }
        c.responseCode.also { c.disconnect() }
    } catch (e: IOException) {
        NO_NETWORK
    }.also { lastCode = it }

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

    /** Records the tester's choice of what is shared. Returns the HTTP status, or -1 without network. */
    fun postChoice(baseUrl: String, token: String, body: String): Int =
        if (validUrl(baseUrl) && token.isNotEmpty()) postJson("$baseUrl/v1/me/consents", token, body) else NO_NETWORK

    /** Everything the server holds from this phone, copied to [out]; false when it is not complete. */
    fun export(baseUrl: String, token: String, out: OutputStream): Boolean = try {
        val c = open("$baseUrl/v1/me/export", "GET", token)
        try {
            (c.responseCode == HttpURLConnection.HTTP_OK).also { ok -> if (ok) c.inputStream.use { it.copyTo(out) } }
        } finally {
            c.disconnect()
        }
    } catch (@Suppress("SwallowedException") e: IOException) {
        false
    }

    /** Checks the token: GET /v1/me. Returns the HTTP status, or -1 without network. */
    fun check(baseUrl: String, token: String): Int {
        if (!validUrl(baseUrl) || token.isEmpty()) return -1
        return try {
            val c = open("$baseUrl/v1/me", "GET", token)
            c.responseCode.also { c.disconnect() }
        } catch (e: IOException) {
            NO_NETWORK
        }.also { lastCode = it }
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

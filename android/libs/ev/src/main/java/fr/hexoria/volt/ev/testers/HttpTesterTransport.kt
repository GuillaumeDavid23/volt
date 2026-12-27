package fr.hexoria.volt.ev.testers

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private const val TIMEOUT_MS = 15_000
private const val HTTP_ERROR = 400

/** The tester server at [base], reached with the JVM. Blocking: background thread only. */
fun TesterClient(base: String = TesterClient.BASE, basic: (String) -> String): TesterClient =
    TesterClient(HttpTesterTransport(base, basic))

private class HttpTesterTransport(private val base: String, private val basic: (String) -> String) : TesterTransport {
    override fun call(method: String, path: String, access: Pair<String, String>?, body: String?): TesterReply = try {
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
        val answer = if (status < HTTP_ERROR) c.inputStream else c.errorStream
        return TesterReply.of(status, answer?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty())
    }
}

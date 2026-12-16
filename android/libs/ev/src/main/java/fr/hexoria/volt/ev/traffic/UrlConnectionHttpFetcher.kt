package fr.hexoria.volt.ev.traffic

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * Plain [HttpURLConnection] implementation of [HttpFetcher]: HTTPS only, gzip, conditional GET,
 * timeouts, and a size cap applied to the decompressed body. No identifying header beyond a generic
 * user agent; no credentials (a future restricted feed goes through a relay server, never the APK).
 */
class UrlConnectionHttpFetcher(private val connectTimeoutMs: Int = 10_000, private val readTimeoutMs: Int = 30_000) :
    HttpFetcher {
    override fun get(url: String, etag: String?, maxBytes: Int): HttpResponse {
        require(url.startsWith("https://")) { "HTTPS only: $url" }
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept-Encoding", "gzip")
            connection.setRequestProperty("User-Agent", "VoltNav-traffic")
            etag?.let { connection.setRequestProperty("If-None-Match", it) }
            val status = connection.responseCode
            val newEtag = connection.getHeaderField("ETag")
            if (status != HttpResponse.OK) return HttpResponse(status, null, newEtag)
            val declared = connection.contentLengthLong
            if (declared > maxBytes) throw IOException("Declared size $declared exceeds $maxBytes")
            val raw = connection.inputStream
            val body = if ("gzip".equals(connection.contentEncoding, ignoreCase = true)) GZIPInputStream(raw) else raw
            return HttpResponse(status, readCapped(body, maxBytes), newEtag)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        /** Reads at most [maxBytes]; one byte more means the body is too large (gzip bombs included). */
        fun readCapped(input: InputStream, maxBytes: Int): ByteArray = input.use {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(BUFFER_SIZE)
            var total = 0
            while (true) {
                val n = it.read(buffer)
                if (n < 0) break
                total += n
                if (total > maxBytes) throw IOException("Body exceeds $maxBytes bytes")
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }

        private const val BUFFER_SIZE = 16 * 1024
    }
}

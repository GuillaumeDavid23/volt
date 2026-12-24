package fr.hexoria.volt.ev.fuel

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * The last good fuel prices file of each country, kept on the device for offline use. A new download replaces it
 * only once complete, matching its index's SHA-256, readable and not older; otherwise the previous file stays.
 */
class FuelPricesCache(private val dir: File) {
    private fun file(country: String) = File(dir, "fuel-prices-$country.tsv.gz")

    private fun brandsFile(country: String) = File(dir, "fuel-brands-osm-$country.tsv.gz")

    /** The cached prices of [country] with its OpenStreetMap brands when installed, or null when none. */
    fun load(country: String): FuelPrices? {
        val f = file(country)
        if (!f.exists()) return null
        // An unreadable cached file is no prices at all: the next download replaces it.
        val prices = runCatching { read(f) }.getOrElse {
            if (it is IOException || it is IllegalArgumentException) null else throw it
        } ?: return null
        return loadBrands(country)?.let { prices.withBrands(it) } ?: prices
    }

    /** The cached OpenStreetMap brands of [country]; null when none or unreadable (prices still work without). */
    fun loadBrands(country: String): FuelBrands? {
        val f = brandsFile(country)
        if (!f.exists()) return null
        return runCatching { readBrands(f) }.getOrElse {
            if (it is IOException || it is IllegalArgumentException) null else throw it
        }
    }

    /** Installs a downloaded brands file (daily at most); a refused one leaves the previous file in place. */
    @Throws(IOException::class)
    fun installBrands(country: String, download: InputStream, sha256: String): FuelBrands {
        dir.mkdirs()
        val tmp = File(dir, "fuel-brands-osm-$country.tsv.gz.tmp")
        try {
            copyChecked(download, tmp, sha256)
            val fresh = runCatching { readBrands(tmp) }.getOrElse {
                if (it is IllegalArgumentException) refuse("Not a fuel brands file: ${it.message}") else throw it
            }
            if (fresh.country != country || fresh.byId.isEmpty()) refuse("Fuel brands of another zone")
            val current = loadBrands(country)
            if (current != null && fresh.sourceDate < current.sourceDate) return current
            if (!tmp.renameTo(brandsFile(country))) refuse("Cannot install the fuel brands")
            return fresh
        } finally {
            tmp.delete()
        }
    }

    private fun copyChecked(download: InputStream, to: File, sha256: String) {
        val digest = MessageDigest.getInstance("SHA-256")
        to.outputStream().use { out ->
            val buf = ByteArray(BUFFER)
            while (true) {
                val n = download.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
                out.write(buf, 0, n)
            }
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        if (!hex.equals(sha256, ignoreCase = true)) refuse("File corrupted in transit")
    }

    /** Installs a downloaded file; returns the prices now in use (the previous ones when this one is refused). */
    @Throws(IOException::class)
    fun install(country: String, download: InputStream, sha256: String): FuelPrices {
        dir.mkdirs()
        val tmp = File(dir, "fuel-prices-$country.tsv.gz.tmp")
        try {
            copyChecked(download, tmp, sha256)
            val fresh = runCatching { read(tmp) }.getOrElse {
                if (it is IllegalArgumentException) refuse("Not a fuel prices file: ${it.message}") else throw it
            }
            if (fresh.country != country || fresh.stations.isEmpty()) refuse("Fuel prices of another zone")
            val current = load(country)
            if (current != null && fresh.latestPriceEpochS < current.latestPriceEpochS) {
                // current already carries the brands (load).
                return current
            }
            if (!tmp.renameTo(file(country))) refuse("Cannot install the fuel prices")
            return loadBrands(country)?.let { fresh.withBrands(it) } ?: fresh
        } finally {
            tmp.delete()
        }
    }

    private fun refuse(message: String): Nothing = throw IOException(message)

    private fun read(f: File): FuelPrices =
        GZIPInputStream(f.inputStream()).bufferedReader(Charsets.UTF_8).use { FuelPrices.parse(it) }

    private fun readBrands(f: File): FuelBrands =
        GZIPInputStream(f.inputStream()).bufferedReader(Charsets.UTF_8).use { FuelBrands.parse(it) }

    private companion object {
        const val BUFFER = 64 * 1024
    }
}

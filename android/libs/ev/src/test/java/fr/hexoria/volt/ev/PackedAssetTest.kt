package fr.hexoria.volt.ev

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PackedAssetTest {
    private fun gz(text: String): ByteArray =
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()

    private fun opener(files: Map<String, ByteArray>): (String) -> ByteArrayInputStream =
        { name -> ByteArrayInputStream(files[name] ?: throw FileNotFoundException(name)) }

    @Test
    fun readsWhatTheApkHoldsOrTheSourceFile() {
        // APK: AGP gunzipped the asset and dropped « .gz ».
        val apk = opener(mapOf("volt/charge_tariffs.tsv" to "a\tb".toByteArray()))
        assertEquals("a\tb", PackedAsset.reader("volt/charge_tariffs.tsv.gz", apk).readText())
        // Sources and other packagings: the gzipped file.
        val sources = opener(mapOf("volt/charge_tariffs.tsv.gz" to gz("c\td")))
        assertEquals("c\td", PackedAsset.reader("volt/charge_tariffs.tsv", sources).readText())
    }

    @Test
    fun streamsBinaryFilesEitherWay() {
        val bytes = byteArrayOf(0x53, 0x51, 0x00, -1)
        val apk = opener(mapOf("volt/places-index-FR.sqlite" to bytes))
        assertArrayEquals(bytes, PackedAsset.stream("volt/places-index-FR.sqlite.gz", apk).readBytes())
        val raw = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()
        val sources = opener(mapOf("volt/places-index-FR.sqlite.gz" to raw))
        assertArrayEquals(bytes, PackedAsset.stream("volt/places-index-FR.sqlite.gz", sources).readBytes())
    }

    @Test
    fun neitherIsThere() {
        assertThrows(FileNotFoundException::class.java) { PackedAsset.reader("volt/missing.tsv", opener(emptyMap())) }
    }

    @Test
    fun theShippedGzippedAssetsAreRealGzip() {
        val dir = File("../../app/src/main/assets/volt").takeIf { it.isDirectory } ?: return
        val gzipped = dir.listFiles { f -> f.name.endsWith(".gz") }.orEmpty()
        assertTrue(gzipped.isNotEmpty())
        for (f in gzipped) {
            val lines = PackedAsset.reader(f.name) { File(dir, it).inputStream() }.useLines { it.take(3).toList() }
            assertTrue(f.name, lines.isNotEmpty())
        }
    }
}

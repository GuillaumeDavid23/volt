package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.packs.DataPackInstaller
import fr.hexoria.volt.ev.packs.SearchPart
import java.io.File
import java.util.zip.GZIPOutputStream
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val SERVER = "https://maps.test/"
private const val SOMME = "France_Picardie_Somme"
private const val AISNE = "France_Picardie_Aisne"
private const val OISE = "France_Picardie_Oise"

class PhonePacksTest {
    private val folder = File("/tmp/volt-packs-${Random.nextLong().toULong()}").apply { mkdirs() }

    /** A server, a core that reads "region|date|build" files, and works done at once or when [hold] ends. */
    private inner class Host : PhonePackHost {
        val served = mutableMapOf<String, ByteArray>()
        val asked = mutableListOf<Pair<String, Long>>()
        val values = mutableMapOf<String, String>()
        val reloads = mutableListOf<Boolean>()
        var status = 0
        var signed = true
        var metered = false
        var free = 10_000_000_000L

        /** Bytes sent before the connection is cut. */
        var cutAt: Int? = null
        var works: MutableList<() -> Unit>? = null

        override fun background(work: () -> Unit) {
            works?.add(work) ?: work()
        }

        override fun main(work: () -> Unit) = work()

        override fun download(
            url: String,
            path: String,
            from: Long,
            limit: Long,
            wifiOnly: Boolean,
            received: () -> Unit,
        ): Int {
            asked += url.removePrefix(SERVER) to from
            if (status != 0) return status
            if (wifiOnly && metered) return PhonePacks.OFF_WIFI
            if (url.endsWith(".sig")) return 200.also { File(path).writeText("signature") }
            val all = served[url.removePrefix(SERVER)] ?: return 404
            val cut = cutAt?.takeIf { url.endsWith(".gz") }
            val old = if (from > 0) File(path).readBytes() else ByteArray(0)
            File(path).writeBytes(old + all.copyOfRange(from.toInt(), cut ?: all.size))
            received()
            return if (cut != null) PhonePacks.UNREACHABLE else if (from > 0) 206 else 200
        }

        override fun stop() = Unit

        override fun isSigned(path: String, signaturePath: String) = signed && File(signaturePath).exists()

        private fun fields(path: String) = File(path).readText().trim().split('|').takeIf { it.size == 4 }

        override fun describe(path: String): String? = fields(path)?.let { (kind, region, date) ->
            listOf(region, "12", date, "source", path, kind).joinToString("\u001f")
        }

        override fun meta(path: String, key: String): String? = when (key) {
            "build" -> fields(path)?.get(3)
            "schema" -> File(path).readText().substringAfter("schema=", "").ifEmpty { null }
            else -> null
        }

        override fun freeBytes() = free

        override fun isMetered() = metered

        override fun reload(all: Boolean) {
            reloads += all
        }

        override fun read(name: String) = values[name]

        override fun keep(name: String, value: String) {
            values[name] = value
        }
    }

    private val host = Host()
    private val maps = mutableListOf(SOMME)

    private fun packs() = PhonePacks(folder.path, SERVER, 7, host) { maps }.apply { load(null, "") }

    private fun sha(bytes: ByteArray): String {
        val file = File(folder, "sha.tmp").apply { writeBytes(bytes) }
        return DataPackInstaller.sha256(file).also { file.delete() }
    }

    private fun gzip(bytes: ByteArray): ByteArray {
        val file = File(folder, "gzip.tmp")
        GZIPOutputStream(file.outputStream()).use { it.write(bytes) }
        return file.readBytes().also { file.delete() }
    }

    private fun file(kind: String, zone: String, region: String, date: String, build: String, requires: String = "") =
        "$kind|$zone|$date|$build".encodeToByteArray().let { plain ->
            val sent = gzip(plain)
            val name = "$kind-$zone-$date.gz"
            host.served[name] = sent
            """{"id":"$kind/$zone","kind":"$kind","zones":["$zone"],"mwm":["$region"],
                "format_schema":${if (kind == "addresses") 1 else 2},"version":"${date.take(10)}",
                "source_date":"2026-12-01","generated":"$date","url":"$SERVER$name","size":${sent.size},
                "sha256":"${sha(sent)}","installed_size":${plain.size},"installed_sha256":"${sha(plain)}",
                "license":"L","attribution":"A","requires":[$requires]}"""
        }

    private fun publish(vararg files: String) {
        val manifest = """{"schema":2,"country":"FR","issued_at":"2026-12-24","files":[${files.joinToString(",")}]}"""
            .encodeToByteArray()
        host.served["FR.json"] = manifest
        host.served["catalog.json"] = """{"schema":2,"issued_at":"2026-12-24","packs":[{"country":"FR",
            "mwm_roots":["France"],"url":"${SERVER}FR.json","sha256":"${sha(manifest)}","size":${manifest.size}}]}"""
            .encodeToByteArray()
    }

    private fun publishAll(date: String = "2026-12-20T10:00:00", build: String = "b1") = publish(
        file("places", "FR-80", SOMME, date, build),
        file("places-osm", "FR-80", SOMME, date, build, "\"places/FR-80\""),
        file("addresses", "FR-80", SOMME, "2026-12-20", ""),
        file("places", "FR-02", AISNE, date, build),
    )

    private fun names() = folder.listFiles().orEmpty().map { it.name }.sorted()

    private val somme = listOf("addresses-FR-80.sqlite", "places-FR-80.sqlite", "places-osm-FR-80.sqlite")

    @AfterTest
    fun clean() {
        folder.deleteRecursively()
    }

    @Test
    fun the_packs_of_the_maps_on_the_phone_come_and_only_them() {
        publishAll()
        val packs = packs()
        assertEquals(PhoneSearchPart.CHECKING, packs.state.search(SOMME))
        packs.keepUpToDate()
        assertNull(packs.state.problem)
        assertFalse(packs.state.isRunning)
        assertEquals(somme, names())
        assertEquals(PhoneSearchPart.READY, packs.state.search(SOMME))
        assertEquals(listOf("Somme", "Somme", "Somme"), packs.state.packs.map { it.name })
        assertEquals(1, packs.state.packs.count { it.isOsmLayer })
        assertEquals(listOf(true, true), host.reloads)
        assertEquals(packs.state.totalBytes, packs.state.doneBytes)
        // Nothing more the next time but the documents.
        host.asked.clear()
        packs.keepUpToDate()
        assertEquals(listOf("catalog.json", "catalog.json.sig", "FR.json", "FR.json.sig"), host.asked.map { it.first })
        assertEquals(2, host.reloads.size)
    }

    @Test
    fun a_phone_without_a_map_asks_nothing() {
        maps.clear()
        val packs = packs()
        packs.keepUpToDate()
        assertEquals(emptyList(), host.asked)
        assertFalse(packs.state.isRunning)
    }

    @Test
    fun a_map_on_its_way_brings_its_packs() {
        publishAll()
        val packs = packs()
        packs.bring(listOf(AISNE), onMobile = false)
        assertTrue("places-FR-02.sqlite" in names())
        assertEquals(PhoneSearchPart.READY, packs.state.together(listOf(SOMME, AISNE)))
    }

    @Test
    fun the_screen_knows_the_size_before_the_download() {
        publishAll()
        val packs = packs()
        assertEquals(-1, packs.state.missingBytes(listOf(AISNE)))
        assertNull(packs.state.withoutSearch(listOf(AISNE)))
        packs.check(listOf(AISNE, OISE))
        assertEquals(emptyList(), names())
        val size = host.served.getValue("places-FR-02-2026-12-20T10:00:00.gz").size.toLong()
        assertEquals(size, packs.state.missingBytes(listOf(AISNE)))
        assertEquals(listOf(OISE), packs.state.withoutSearch(listOf(AISNE, OISE)))
        host.asked.clear()
        packs.check(listOf(AISNE))
        assertEquals(emptyList(), host.asked)
    }

    @Test
    fun a_newer_release_replaces_the_packs_together() {
        publishAll()
        packs().keepUpToDate()
        publishAll("2026-12-25T10:00:00", "b2")
        val packs = packs()
        packs.keepUpToDate()
        assertEquals(somme, names())
        assertEquals(listOf("2026-12-20", "2026-12-25", "2026-12-25"), packs.state.packs.map { it.date }.sorted())
    }

    @Test
    fun nothing_unsigned_or_changed_is_used() {
        publishAll()
        host.signed = false
        val packs = packs()
        packs.keepUpToDate()
        assertEquals(PhonePackProblem.FAILED, packs.state.problem)
        assertEquals(PhoneSearchPart.UNREACHABLE, packs.state.search(SOMME))
        host.signed = true
        host.served["FR.json"] = host.served.getValue("FR.json") + 32
        packs.keepUpToDate()
        assertEquals(PhonePackProblem.FAILED, packs.state.problem)
        publishAll()
        host.served["places-FR-80-2026-12-20T10:00:00.gz"] =
            ByteArray(host.served.getValue("places-FR-80-2026-12-20T10:00:00.gz").size)
        packs.keepUpToDate()
        // The addresses do not depend on the places.
        assertEquals(listOf("addresses-FR-80.sqlite"), names().filter { it.endsWith(".sqlite") })
        assertEquals(PhonePackProblem.FAILED, packs.state.problem)
        host.served["catalog.json"] = "{}".encodeToByteArray()
        packs.keepUpToDate()
        assertEquals(PhonePackProblem.FAILED, packs.state.problem)
        assertFalse(packs.state.isRunning)
    }

    @Test
    fun a_cut_download_goes_on_where_it_stopped() {
        publishAll()
        host.cutAt = 10
        val packs = packs()
        packs.keepUpToDate()
        assertEquals(PhonePackProblem.NO_NETWORK, packs.state.problem)
        assertTrue(packs.isWaiting)
        host.cutAt = null
        host.asked.clear()
        packs.keepUpToDate()
        assertEquals(listOf(10L, 0L, 0L), host.asked.filter { it.first.endsWith(".gz") }.map { it.second })
        assertEquals(somme, names())
        assertFalse(packs.isWaiting)
    }

    @Test
    fun the_wifi_is_awaited_unless_the_user_decides_otherwise() {
        publishAll()
        host.metered = true
        val packs = packs()
        packs.keepUpToDate()
        assertEquals(PhoneSearchPart.WAITING_WIFI, packs.state.search(SOMME))
        assertTrue(packs.isWaiting)
        assertEquals(emptyList(), names())
        packs.downloadNow()
        assertEquals(somme, names())
        // Accepted for that download, not for the next ones.
        maps += AISNE
        packs.keepUpToDate()
        assertEquals(PhoneSearchPart.WAITING_WIFI, packs.state.search(AISNE))
        packs.isWifiOnly = false
        packs.keepUpToDate()
        assertEquals(PhoneSearchPart.READY, packs.state.search(AISNE))
    }

    @Test
    fun a_full_phone_is_told() {
        publishAll()
        host.free = 1000
        val packs = packs()
        packs.keepUpToDate()
        assertEquals(PhoneSearchPart.NO_SPACE, packs.state.search(SOMME))
        assertNull(packs.state.problem)
    }

    @Test
    fun a_refused_access_is_told() {
        host.status = 401
        val packs = packs()
        packs.keepUpToDate()
        assertEquals(PhonePackProblem.DENIED, packs.state.problem)
        assertEquals(PhoneSearchPart.DENIED, packs.state.search(SOMME))
    }

    @Test
    fun a_deleted_pack_only_comes_back_when_the_user_asks() {
        publishAll()
        val packs = packs()
        packs.keepUpToDate()
        packs.delete(packs.state.packs.first { it.id == "places/FR-80" })
        // Its layer went with it.
        assertEquals(listOf("addresses-FR-80.sqlite"), names())
        packs.keepUpToDate()
        assertEquals(listOf("addresses-FR-80.sqlite"), names())
        packs.bring(listOf(SOMME), onMobile = false)
        assertEquals(somme, names())
        packs.delete(packs.state.packs.first { it.isAddresses })
        packs.downloadNow()
        assertEquals(somme, names())
    }

    @Test
    fun a_layer_of_another_build_is_never_read() {
        File(folder, "places-FR-80.sqlite").writeText("places|FR-80|2026-12-20|b1")
        File(folder, "places-osm-FR-80.sqlite").writeText("places-osm|FR-80|2026-12-20|b2")
        assertEquals(listOf("places/FR-80"), packs().state.packs.map { it.id })
        assertEquals(listOf("places-FR-80.sqlite", "places-osm-FR-80.sqlite.inactive"), names())
    }

    @Test
    fun the_index_of_the_app_is_installed_once_and_not_listed() {
        val index = File(folder, "bundle.gz")
        index.writeBytes(gzip("places-index|FR|2026-12-10|".encodeToByteArray()))
        val packs = PhonePacks(folder.path, SERVER, 7, host) { maps }
        packs.isOn = false
        packs.load(index.path, "2026-12-10")
        assertTrue("places-index-FR.sqlite" in names())
        assertEquals(emptyList(), packs.state.packs)
        assertEquals(listOf(false, false), host.reloads)
        val installed = File(folder, "places-index-FR.sqlite").apply { writeText("places-index|FR|2026-12-12|") }
        packs.load(index.path, "2026-12-10")
        assertTrue("2026-12-12" in installed.readText())
    }

    @Test
    fun what_is_asked_during_a_run_is_done_after_it() {
        publishAll()
        val packs = packs()
        host.works = mutableListOf()
        packs.check(listOf(OISE))
        packs.bring(listOf(AISNE), onMobile = false)
        val first = host.works!!
        host.works = null
        first.forEach { it() }
        assertEquals(PhoneSearchPart.READY, packs.state.search(AISNE))
        assertEquals(PhoneSearchPart.READY, packs.state.search(SOMME))
    }

    @Test
    fun a_stopped_download_waits_for_the_user() {
        publishAll()
        val packs = packs()
        host.works = mutableListOf()
        packs.keepUpToDate()
        packs.cancel()
        host.works!!.toList().forEach { it() }
        host.works = null
        assertTrue(packs.state.isStopped)
        assertFalse(packs.isWaiting)
        assertEquals(emptyList(), names())
        packs.downloadNow()
        assertEquals(somme, names())
    }

    @Test
    fun a_file_chosen_by_the_user_never_replaces_a_better_pack() {
        val packs = packs()
        val chosen = File("${folder.path}-chosen")
        fun import(content: ByteArray): PhoneImport {
            chosen.writeBytes(content)
            var import: PhoneImport? = null
            packs.add(chosen.path) { import = it }
            assertFalse("import.tmp" in names())
            return requireNotNull(import)
        }
        fun import(content: String) = import(content.encodeToByteArray()).result
        try {
            assertEquals(PhoneImportResult.NO_CORE, import("places-osm|FR-80|2026-12-20|b1"))
            val core = "places|FR-80|2026-12-20|b1".encodeToByteArray()
            val first = import(gzip(core))
            assertEquals(PhoneImportResult.IMPORTED, first.result)
            assertEquals("Somme", first.pack?.name)
            assertEquals(PhoneImportResult.SAME, import(core).result)
            assertEquals(PhoneImportResult.SAME_DATE, import("places|FR-80|2026-12-20|b2"))
            val older = import("places|FR-80|2026-12-19|b1".encodeToByteArray())
            assertEquals(PhoneImportResult.OLDER, older.result)
            assertEquals("2026-12-20", older.pack?.date)
            assertEquals(PhoneImportResult.OTHER_BUILD, import("places-osm|FR-80|2026-12-20|b2"))
            assertEquals(PhoneImportResult.IMPORTED, import("places-osm|FR-80|2026-12-20|b1"))
            assertEquals(PhoneImportResult.IMPORTED, import("places|FR-80|2026-12-21|b1"))
            val before = names()
            assertEquals(listOf("places-FR-80.sqlite", "places-osm-FR-80.sqlite"), before)
            assertEquals(PhoneImportResult.DAMAGED, import(gzip(core).let { it.copyOf(it.size / 2) }).result)
            assertEquals(PhoneImportResult.NOT_A_PACK, import("a photo"))
            assertEquals(PhoneImportResult.NOT_A_PACK, import("places|../../x|2026-12-22|b1"))
            assertEquals(PhoneImportResult.APP_UPDATE, import("schema=99"))
            chosen.delete()
            packs.add(chosen.path) { assertEquals(PhoneImportResult.FAILED, it.result) }
            assertEquals(before, names())
            assertEquals(2, packs.state.packs.size)
        } finally {
            chosen.delete()
        }
    }

    @Test
    fun `Swift gets every state of the search`() {
        assertEquals(SearchPart.entries.map { it.name }, PhoneSearchPart.entries.map { it.name })
    }
}

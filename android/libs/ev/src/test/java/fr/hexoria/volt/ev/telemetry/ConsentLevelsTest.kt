package fr.hexoria.volt.ev.telemetry

import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ConsentLevelsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun records(q: PersistentQueue): List<Map<*, *>> {
        q.roll()
        return q.closedSegments().flatMap { PersistentQueue.readSegment(it) }.map { MiniJson.parse(it) as Map<*, *> }
            .sortedBy { it["seq"] as Long }
    }

    @Test
    fun sameTableAsTheServer() {
        val root = generateSequence(File(".").absoluteFile) {
            it.parentFile
        }.first { File(it, "tools/volt").isDirectory }
        val json = MiniJson.parse(File(root, "tools/volt/telemetry/consent_levels.json").readText()) as Map<*, *>
        val types = (json["types"] as Map<*, *>).mapValues { (_, v) -> (v as List<*>).toSet() }
        assertEquals(types, ConsentLevels.TYPES.mapValues { (_, v) -> v.map { it.id }.toSet() })
        assertEquals(json["fields"], ConsentLevels.FIELDS.mapValues { it.value.id })
        assertEquals((json["shared"] as List<*>).toSet(), ConsentLevels.SHARED)
    }

    @Test
    fun noLevelMeansNothingAtAll() {
        assertFalse(TelemetryConsent.ofLevels(emptySet(), 1).enabled)
        ConsentLevels.TYPES.keys.forEach { assertNull(ConsentLevels.keep(it, mapOf("x" to 1), emptySet())) }
        assertNull(ConsentLevels.keep("a_new_type", emptyMap(), ConsentLevel.entries.toSet()))
    }

    @Test
    fun keptTripsNeedTheEnergyLevelAndSendNothingMore() {
        assertEquals(emptySet<ConsentLevel>(), ConsentLevels.coherent(setOf(ConsentLevel.CORPUS)))
        val both = setOf(ConsentLevel.ENERGY, ConsentLevel.CORPUS)
        assertEquals(both, ConsentLevels.coherent(both))
        ConsentLevels.TYPES.keys.forEach { assertNull(ConsentLevels.keep(it, emptyMap(), setOf(ConsentLevel.CORPUS))) }
    }

    @Test
    fun positionsNeedTheirOwnAgreement() {
        val fix = mapOf("lat" to 49.9, "lon" to 2.3, "speed_mps" to 20.0)
        assertEquals(mapOf("speed_mps" to 20.0), ConsentLevels.keep("gps", fix, setOf(ConsentLevel.ENERGY)))
        assertEquals(fix - "speed_mps", ConsentLevels.keep("gps", fix, setOf(ConsentLevel.TRACE)))
        assertEquals(fix, ConsentLevels.keep("gps", fix, setOf(ConsentLevel.TRACE, ConsentLevel.ENERGY)))
        assertEquals(LocationPrecision.NONE, TelemetryConsent.ofLevels(setOf(ConsentLevel.ENERGY), 1).location)
    }

    @Test
    fun whateverIsChosenAFieldNeedsItsOwnLevel() {
        val all = (ConsentLevels.FIELDS.keys + ConsentLevels.SHARED + "a_new_field").associateWith { 1 }
        val levels = ConsentLevel.entries - ConsentLevel.CORPUS
        for (bits in 0 until (1 shl levels.size)) {
            val chosen = levels.filterIndexed { i, _ -> bits shr i and 1 == 1 }.toSet()
            for ((type, senders) in ConsentLevels.TYPES.filterValues { it.size > 1 }) {
                val expected = (ConsentLevels.FIELDS.filterValues { it in chosen }.keys + ConsentLevels.SHARED)
                    .takeIf { senders.any { it in chosen } }
                assertEquals("$type $chosen", expected, ConsentLevels.keep(type, all, chosen)?.keys)
            }
        }
    }

    @Test
    fun theJournalOfACrashHoldsNoPositionOfATester() {
        val q = PersistentQueue(tmp.root)
        VoltTelemetry.start(q, TelemetryConsent.ofLevels(ConsentLevel.entries.toSet(), 1), "s", emptyMap())
        VoltTelemetry.emit(TelemetryTypes.GPS, mapOf("lat" to 49.123, "lon" to 2.456, "speed_mps" to 20.5))
        VoltTelemetry.emit(TelemetryTypes.ENERGY_SAMPLE, mapOf("soc_pct" to 57))
        // The writer thread may still hold a record it took from the buffer: wait for the three lines.
        val limit = System.nanoTime() + 5_000_000_000L
        while (VoltTelemetry.breadcrumbs.snapshot().size < 3 && System.nanoTime() < limit) Thread.sleep(1)
        VoltTelemetry.crash("main", IllegalStateException("x"))
        VoltTelemetry.stop()
        val journal = (records(q).single { it["type"] == "crash" }["f"] as Map<*, *>)["breadcrumbs"] as String
        assertTrue("gps" in journal && "energy_sample" in journal)
        // With the field name: the time of each line, in milliseconds, holds any two digits.
        listOf("lat=", "lon=", "speed_mps=", "soc_pct=", "49.123").forEach { assertFalse(it, it in journal) }
    }

    @Test
    fun onlyTheChosenLevelsReachTheDisk() {
        val q = PersistentQueue(tmp.root)
        VoltTelemetry.start(
            q,
            TelemetryConsent.ofLevels(setOf(ConsentLevel.NAV), 1),
            "s",
            mapOf(
                "device_model" to "S26",
                "app_version" to "5.1",
            ),
        )
        assertFalse(VoltTelemetry.wants(TelemetryTypes.ENERGY_SAMPLE))
        assertTrue(VoltTelemetry.wants(TelemetryTypes.SEARCH_QUALITY))
        VoltTelemetry.emit(TelemetryTypes.ENERGY_SAMPLE, mapOf("soc_pct" to 50))
        VoltTelemetry.emit(TelemetryTypes.SEARCH_QUALITY, mapOf("first_ms" to 80, "query" to "rue secrète"))
        VoltTelemetry.crash("main", IllegalStateException("x"))
        VoltTelemetry.stop()
        val all = records(q)
        assertEquals(listOf("session_start", "search_quality", "session_end"), all.map { it["type"] })
        val start = all[0]["f"] as Map<*, *>
        assertFalse("device_model" in start)
        assertEquals("5.1", start["app_version"])
        assertEquals(mapOf("first_ms" to 80L), all[1]["f"])
    }

    @Test
    fun withdrawingALevelCleansWhatWaits() {
        val q = PersistentQueue(tmp.root)
        VoltTelemetry.start(
            q,
            TelemetryConsent.ofLevels(ConsentLevel.entries.toSet(), 1),
            "s",
            mapOf("vehicle" to "p1"),
        )
        VoltTelemetry.emit(TelemetryTypes.GPS, mapOf("lat" to 49.9, "lon" to 2.3, "speed_mps" to 20.5))
        VoltTelemetry.emit(TelemetryTypes.ROUTE_BUILT, mapOf("route_ms" to 900))
        VoltTelemetry.stop()
        q.rewrite { ConsentLevels.refilter(it, setOf(ConsentLevel.ENERGY)) }
        val all = records(q)
        assertEquals(listOf("session_start", "gps", "session_end"), all.map { it["type"] })
        assertEquals(mapOf("speed_mps" to 20.5), all[1]["f"])
        assertEquals("s:2", all[1]["id"])
        q.rewrite { ConsentLevels.refilter(it, emptySet()) }
        assertEquals(0L, q.pendingBytes())
        assertNull(ConsentLevels.refilter("{broken", ConsentLevel.entries.toSet()))
    }

    @Test
    fun aPhoneSetUpByHandKeepsSendingEverything() {
        val q = PersistentQueue(tmp.root)
        VoltTelemetry.start(q, TelemetryConsent(enabled = true), "s", emptyMap())
        VoltTelemetry.emit("a_new_type", mapOf("x" to 1))
        VoltTelemetry.stop()
        assertTrue(records(q).any { it["type"] == "a_new_type" })
    }
}

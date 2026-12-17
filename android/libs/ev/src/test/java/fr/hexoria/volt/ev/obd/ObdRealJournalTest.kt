package fr.hexoria.volt.ev.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Decoding regression on every real journal of `src/test/resources/obd/` (first one: Peugeot e-208 2020, Vgate iCar
 * Pro SPP, 17/12/2026 15:35, car on and parked). Every 0x22 answer must decode, with today's decoder, to a plausible
 * value; values the journal recorded at the time must be found again, except the ones that decoder rejected.
 */
class ObdRealJournalTest {
    private val journals = ObdJournalFixtures.all()

    private data class Decoded(val signal: Signal, val value: Double)

    private fun decode(profile: ObdVehicleProfile, e: ObdLogEntry): List<Decoded>? {
        val request = profile.requests.firstOrNull { it.command == e.command } ?: return null
        val kind = Elm327.classify(e.raw.orEmpty())
        if (kind == ResponseKind.NO_DATA || kind == ResponseKind.BUS_ERROR) return emptyList()
        val data = Elm327.parsePayload(e.raw.orEmpty(), request.rxHeader)?.let(request::dataBytes) ?: return null
        return request.signals.mapNotNull { def ->
            def.decode(data)?.takeIf { it in def.plausible }?.let { Decoded(def.signal, it) }
        }
    }

    @Test
    fun fixturesAreFoundAndAnonymised() {
        assertTrue(journals.isNotEmpty())
        journals.forEach { j ->
            assertTrue(j.name, j.exchanges.isNotEmpty())
            val text = j.entries.joinToString("\n") { "${it.raw} ${it.detail}" } + j.header.joinToString("\n")
            assertFalse(j.name, Regex("(?i)\\b[0-9A-F]{2}(:[0-9A-F]{2}){5}\\b").containsMatchIn(text))
        }
    }

    @Test
    fun everyReadAnswerDecodesToAPlausibleValue() {
        journals.forEach { j ->
            val reads = j.exchanges.filter { it.command?.startsWith("22") == true }
            assertTrue(j.name, reads.isNotEmpty())
            reads.forEach { e ->
                val decoded = decode(j.profile, e)
                assertNotNull("${j.name} ${e.command} ${e.raw}", decoded)
                assertEquals(
                    "${j.name} ${e.command}",
                    j.profile.requests.first {
                        it.command == e.command
                    }.signals.size,
                    decoded!!.size,
                )
            }
        }
    }

    @Test
    fun valuesRecordedAtTheTimeAreFoundAgain() {
        val recorded = Regex("([A-Z_]+)=(-?[0-9.]+)")
        journals.forEach { j ->
            j.exchanges.filter { it.command?.startsWith("22") == true }.forEach { e ->
                val now = decode(j.profile, e).orEmpty().associate { it.signal.name to it.value }
                recorded.findAll(e.detail.orEmpty()).forEach { m ->
                    val expected = m.groupValues[2].toDouble()
                    assertEquals("${j.name} ${e.command} ${m.value}", expected, now.getValue(m.groupValues[1]), 0.01)
                }
            }
        }
    }

    @Test
    fun the1535ExportInFigures() {
        val j = journals.first { it.name.contains("2026-12-17-1535") }
        val values = j.exchanges.flatMap { decode(j.profile, it).orEmpty() }.groupBy({ it.signal }, { it.value })
        assertEquals(setOf(37.57), values.getValue(Signal.SOC_DISPLAY).map { Math.round(it * 100) / 100.0 }.toSet())
        assertEquals(390.88, values.getValue(Signal.PACK_VOLTAGE).first(), 0.01)
        assertEquals(
            listOf(0.84, 0.91, 0.55),
            values.getValue(Signal.PACK_CURRENT).map {
                Math.round(it * 100) / 100.0
            },
        )
        // Rejected by the Alpha 3 decoder ("INVALID"), 8 °C now (one byte - 40, OBDb 208_BAT_AVG_T).
        assertEquals(listOf(8.0, 8.0), values.getValue(Signal.BATTERY_TEMP_AVG))
        assertEquals(13.52, values.getValue(Signal.AVAILABLE_ENERGY).first(), 0.01)
        assertEquals(90.56, values.getValue(Signal.SOH).first(), 0.01)
        // The summary written at the top of every export, computed on this journal.
        val summary = ObdJournalSummary.of(j.entries)
        assertEquals(mapOf("ATFCSM1" to 2), summary.unknownCommands)
        assertEquals(2, summary.invalid["BATTERY_TEMP_AVG"])
        assertEquals(2, summary.stops)
    }

    @Test
    fun batteryTemperatureOtherBytesOfTheRealExports() {
        // 0x30, 0x31 and 0x32 were all seen in the 17/12 exports: 8, 9 and 10 °C.
        val request = ObdProfiles.PEUGEOT_E208_2020.requests.first { it.did == "D877" }
        mapOf("30" to 8.0, "31" to 9.0, "32" to 10.0).forEach { (byte, celsius) ->
            val raw = "6940462D877$byte\r\r"
            val data = Elm327.parsePayload(raw, request.rxHeader)!!.let(request::dataBytes)!!
            assertEquals(byte, celsius, request.signals.single().decode(data)!!, 1e-9)
        }
    }
}

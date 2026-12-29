package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.charge.SlowChargers
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapChargersTest {
    private fun station(id: String, kw: Double, source: String = IrvePack.SOURCE) =
        ChargingStation(id, id, 48.0, 2.0, kw, setOf(Connector.TYPE2), source = source)

    @Test
    fun theOsmPackIsReadAsChargersToConfirm() {
        val text = "# Volt OSM chargers pack v1\n# Licence: Open Database License (ODbL) 1.0\n" +
            "n1\t48.10000\t2.20000\t0\t\t\t\n" +
            "w2\t48.20000\t2.30000\t22\tCT\tParking\tRéseau\n" +
            "broken line\n"
        val bytes = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }
        val pack = OsmChargersPack.readGzip(bytes.toByteArray().inputStream())
        assertEquals(2, pack.header.size)
        val (unknown, known) = pack.stations
        assertEquals(0.0, unknown.maxPowerKw, 0.0)
        assertNull(unknown.network)
        assertEquals(setOf(Connector.CCS, Connector.TYPE2), known.connectors)
        assertEquals("Réseau", known.network)
        assertTrue(pack.stations.all { it.toConfirm && it.doubts == setOf(ChargerDoubt.OSM_ONLY) })
    }

    @Test
    fun reportedChargersLeaveTheMap() {
        val reported = ChargerReports.parse("# comment\nFRXXXP1\t2026-12-28\t1\n\nn5\n")
        assertEquals(setOf("FRXXXP1", "n5"), reported)
        val shown = MapChargers.shown(
            listOf(station("FRXXXP1", 22.0), station("FRYYYP1", 50.0)),
            listOf(station("n5", 0.0, OsmChargersPack.SOURCE), station("n6", 0.0, OsmChargersPack.SOURCE)),
            reported,
            hideSlow = false,
            isSlow = SlowChargers::isSlow,
        )
        assertEquals(listOf("FRYYYP1", "n6"), shown.map { it.id })
    }

    /** A charger of unknown power is never called slow: hidden slow chargers leave it on the map. */
    @Test
    fun hiddenSlowChargersKeepThoseOfUnknownPower() {
        val irve = listOf(station("slow", 3.4), station("ac", 22.0), station("dc", 50.0))
        val osm = listOf(station("n1", 0.0, OsmChargersPack.SOURCE))
        val all = MapChargers.shown(irve, osm, emptySet(), hideSlow = false, isSlow = SlowChargers::isSlow)
        assertEquals(4, all.size)
        val fast = MapChargers.shown(irve, osm, emptySet(), hideSlow = true, isSlow = SlowChargers::isSlow)
        assertEquals(listOf("ac", "dc", "n1"), fast.map { it.id })
    }
}

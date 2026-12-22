package fr.hexoria.volt.ev.fuel

import fr.hexoria.volt.ev.garage.FuelType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The common fuel prices file (FUEL_DATA.md), as tools/volt/places/fuel/fuel_prices.py writes it. */
class FuelPricesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val now = 1_798_448_897L // 22/12/2026 09:08:17 UTC

    private fun file(latest: Long = now, country: String = "FR") = """
        # kind=fuel-prices	schema=2	country=$country	currency=EUR	version=202612221755	fetched=${now + 60}	latest_price=$latest	stations=3	license=etalab-2.0
        # attribution=Ministère de l'Économie, prix des carburants (prix-carburants.gouv.fr), Licence Ouverte 2.0
        # source=https://www.data.gouv.fr/datasets/prix-des-carburants-en-france-flux-instantane-v2-amelioree
        # id	lat	lon	pos_m	flags	prices	ruptures	opening_hours	services	postcode	city
        fr:80100001	50.105	1.835	100	A24	B7:1.899:$now;E10:1.889:${now - 3 * DAY};E5_98:1.949:${now - 40 * DAY}	E5_95:P:1669451422;E85:T:		atm,toilets	80100	Abbeville	TotalEnergies
        fr:80100002	50.1101	1.8402	1		B7:1.859:${now - 10 * DAY};LPG:0:$now	B7:T:${now - DAY}	Mo-Su 06:00-22:00	shop	80100	Abbeville
        fr:62000001	50.723	1.613	100		E10:abc:$now;XX:1.5:$now				62200	Boulogne-sur-Mer
        broken line
    """.trimIndent() + "\n"

    private fun parse(text: String = file()) = FuelPrices.parse(text.reader().buffered())

    @Test
    fun pricesKeepTheirDateAndAMissingPriceIsNeverZero() {
        val p = parse()
        assertEquals("FR", p.country)
        assertEquals(now + 60, p.fetchedEpochS)
        assertTrue(p.attribution.contains("Licence Ouverte"))
        assertEquals(3, p.stations.size)
        val a = p.stations[0]
        assertEquals("80100001", a.officialId)
        assertEquals(FuelPrice(1.899, now), a.prices[FuelCode.B7])
        assertTrue(a.motorway && a.payAtPump24h)
        assertEquals(100, a.positionM)
        assertEquals("TotalEnergies", a.probableBrand)
        assertNull(p.stations[1].probableBrand)
        assertEquals(FileAge.CURRENT, p.info.fileAge(now + 3600))
        assertEquals(FileAge.TODAY, p.info.fileAge(now + 5 * 3600))
        assertEquals(FileAge.OLDER, p.info.fileAge(now + 8 * DAY))
        // No price for E5_95 or E85 at all: absent, never 0.
        assertNull(a.prices[FuelCode.E5_95])
        assertNull(a.prices[FuelCode.E85])
        // A price of 0, unreadable or of an unknown fuel is dropped, not kept as free fuel.
        assertNull(p.stations[1].prices[FuelCode.LPG])
        assertTrue(p.stations[2].prices.isEmpty())
    }

    @Test
    fun ageClassesAndRuptures() {
        val a = parse().stations[0]
        assertEquals(PriceAge.FRESH, PriceAge.of(a.prices.getValue(FuelCode.B7), now))
        assertEquals(PriceAge.RECENT, PriceAge.of(a.prices.getValue(FuelCode.E10), now))
        assertEquals(PriceAge.TOO_OLD, PriceAge.of(a.prices.getValue(FuelCode.E5_98), now))
        assertEquals(PriceAge.OLD, PriceAge.of(FuelPrice(1.9, now - 10 * DAY), now))
        // A permanent rupture: no longer sold. A temporary one: sold, but out today.
        assertFalse(a.sells(FuelCode.E5_95))
        assertTrue(a.sells(FuelCode.E85) && a.isOutOf(FuelCode.E85))
        assertTrue(parse().stations[1].isOutOf(FuelCode.B7))
    }

    @Test
    fun stationsNearAreFilteredByFuelAndSortedByDistance() {
        val p = parse()
        val all = p.stationsNear(50.1101, 1.8402, 5.0)
        assertEquals(listOf("fr:80100002", "fr:80100001"), all.map { it.id })
        assertEquals(listOf("fr:80100001"), p.stationsNear(50.1101, 1.8402, 5.0, setOf(FuelCode.E10)).map { it.id })
        assertTrue(p.stationsNear(50.1101, 1.8402, 5.0, setOf(FuelCode.E5_95)).isEmpty())
        assertEquals(listOf("fr:62000001"), p.stationsNear(50.72, 1.61, 1.0).map { it.id })
        assertEquals(FuelCode.E10, FuelCode.of(FuelType.SP95_E10))
        assertEquals(FuelCode.B7, FuelCode.of(FuelType.DIESEL))
    }

    @Test
    fun theServerToolsOutputIsRead() {
        // 39 stations of the 22/12 file written by tools/volt/places/fuel/fuel_prices.py.
        val text = checkNotNull(javaClass.classLoader?.getResource("fuel-prices-FR-sample.tsv")).readText()
        val p = parse(text)
        assertEquals("FR", p.country)
        assertEquals(text.lines().count { it.startsWith("fr:") }, p.stations.size)
        assertTrue(p.stations.all { s -> s.id.startsWith("fr:") && s.prices.values.all { it.perLitre > 0 } })
        assertTrue(p.stations.flatMap { it.prices.values }.all { it.updatedEpochS <= p.fetchedEpochS })
    }

    @Test
    fun anotherKindOrSchemaIsRefused() {
        assertThrows { parse(file().replace("schema=2", "schema=3")) }
        assertThrows { parse("# kind=places\tschema=2\n") }
    }

    private fun gz(text: String) = ByteArrayOutputStream().also { o ->
        GZIPOutputStream(o).use { it.write(text.toByteArray()) }
    }.toByteArray()

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") {
        "%02x".format(it)
    }

    @Test
    fun theCacheKeepsTheLastGoodFileOffline() {
        val cache = FuelPricesCache(tmp.root)
        assertNull(cache.load("FR"))
        val first = gz(file())
        cache.install("FR", ByteArrayInputStream(first), sha(first))
        assertEquals(3, cache.load("FR")!!.stations.size)
        // Corrupted in transit, another country, not a prices file: refused, the cached file stays.
        try {
            cache.install("FR", ByteArrayInputStream(first.copyOf(first.size - 4)), sha(first))
            fail("expected a refusal")
        } catch (_: IOException) {
        }
        val other = gz(file(country = "DE"))
        assertThrows { cache.install("FR", ByteArrayInputStream(other), sha(other)) }
        val junk = gz("<html>maintenance</html>")
        assertThrows { cache.install("FR", ByteArrayInputStream(junk), sha(junk)) }
        // An older file than the cached one is ignored.
        val older = gz(file(latest = now - DAY))
        assertEquals(now, cache.install("FR", ByteArrayInputStream(older), sha(older)).latestPriceEpochS)
        assertEquals(now, cache.load("FR")!!.latestPriceEpochS)
        assertEquals(listOf("fuel-prices-FR.tsv.gz"), tmp.root.list()!!.toList())
    }

    private fun assertThrows(block: () -> Any?) {
        try {
            block()
            fail("expected a failure")
        } catch (_: IOException) {
        } catch (_: IllegalArgumentException) {
        }
    }

    private companion object {
        const val DAY = 86_400L
    }
}

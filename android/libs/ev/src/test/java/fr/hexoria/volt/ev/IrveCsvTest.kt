package fr.hexoria.volt.ev

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.StringReader
import java.util.zip.GZIPInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class IrveCsvTest {
    // Columns of the consolidated file used by the converter, shuffled, plus an unknown one: read by name.
    private val header = listOf(
        "nom_enseigne", "nom_operateur", "id_station_itinerance", "nom_station", "condition_acces",
        "id_pdc_itinerance", "puissance_nominale", "prise_type_2", "prise_type_combo_ccs", "prise_type_chademo",
        "paiement_cb", "tarification", "colonne_future", "consolidated_longitude", "consolidated_latitude",
        "datagouv_last_modified", "consolidated_commune", "horaires", "adresse_station", "date_maj",
    ).joinToString(",")

    @Suppress("LongParameterList")
    private fun row(
        station: String,
        point: String,
        kw: String,
        t2: String = "false",
        ccs: String = "false",
        chademo: String = "false",
        lat: String = "48.85",
        lon: String = "2.35",
        access: String = "Accès libre",
        cb: String = "",
        pricing: String = "",
        brand: String = "Réseau A",
        modified: String = "2026-12-01T10:00:00+00:00",
        town: String = "Paris",
        hours: String = "24/7",
        address: String = "",
        operator: String = "Opérateur",
        updated: String = "2026-11-02",
    ) = listOf(
        brand, operator, station, "Station  $station", access, point, kw, t2, ccs, chademo, cb, pricing, "x",
        lon, lat, modified, town, hours, "\"$address\"", updated,
    ).joinToString(",")

    private fun convert(vararg rows: String): Pair<IrveCsv.Stats, IrvePack.Result> {
        val out = ByteArrayOutputStream()
        val csv = (listOf(header) + rows).joinToString("\r\n")
        val stats = IrveCsv.toPack(StringReader(csv), out, "2026-12-15")
        return stats to IrvePack.readGzip(out.toByteArray().inputStream())
    }

    @Test
    fun csvReaderHandlesQuotesEmbeddedNewlinesAndCrlf() {
        val csv = CsvReader(StringReader("a,\"b,c\",\"d \"\"e\"\"\"\r\n\"multi\nline\",,x\n\nlast"))
        assertEquals(listOf("a", "b,c", "d \"e\""), csv.readRecord())
        assertEquals(listOf("multi\nline", "", "x"), csv.readRecord())
        assertEquals(listOf(""), csv.readRecord())
        assertEquals(listOf("last"), csv.readRecord())
        assertNull(csv.readRecord())
    }

    @Test
    fun groupsPointsIntoStationsReadableByIrvePack() {
        val (stats, pack) = convert(
            row("FRB", "FRB1", "22", t2 = "true", lat = "45.0", lon = "5.0", cb = "false"),
            row("FRA", "FRA1", "150", ccs = "true", cb = "false", pricing = "\"0,49 €/kWh\ttarif\"", brand = ""),
            row("FRA", "FRA2", "50", ccs = "True", chademo = "true", cb = "true", modified = "2026-12-10T08:00:00"),
            row("FRA", "FRA3", "22000", t2 = "true", cb = "false"),
        )
        assertEquals(IrveCsv.Stats(rows = 4, stations = 2, sourceDate = "2026-12-10"), stats)
        assertEquals("2026-12-10", IrvePack.sourceDate(pack.header))
        assertEquals(listOf("FRA", "FRB"), pack.stations.map { it.id })
        val a = pack.stations[0]
        assertEquals(150.0, a.maxPowerKw, 1e-9)
        assertEquals(setOf(Connector.CCS, Connector.CHADEMO, Connector.TYPE2), a.connectors)
        assertEquals(3, a.pointCount)
        assertEquals("150 and 50 kW, not the 22 kW one", 2, a.fastAmongPoints)
        assertEquals(true, a.cardPayment)
        assertEquals("0,49 €/kWh tarif", a.pricing)
        assertEquals("Opérateur", a.network)
        assertEquals("Station FRA", a.name)
        val b = pack.stations[1]
        assertEquals(45.0, b.lat, 1e-9)
        assertEquals(5.0, b.lon, 1e-9)
        assertEquals(22.0, b.maxPowerKw, 1e-9)
        assertEquals(0, b.fastPointCount)
        assertNull("nothing fast to tell", b.fastAmongPoints)
        assertEquals(false, b.cardPayment)
        assertNull(b.pricing)
    }

    @Test
    fun skipsPrivateUnlocatedAndUnusableStations() {
        val (stats, pack) = convert(
            row("", "X1", "22", t2 = "true"),
            row("PRIV", "PRIV1", "22", t2 = "true", access = "Accès réservé"),
            row("NOPOS", "NOPOS1", "22", t2 = "true", lat = "", lon = ""),
            row("ZERO", "ZERO1", "22", t2 = "true", lat = "0", lon = "0"),
            row("NOPLUG", "NOPLUG1", "22"),
            row("NOKW", "NOKW1", "n/a", t2 = "true"),
            row("OK", "OK1", "7.4", t2 = "true"),
        )
        assertEquals(listOf("OK"), pack.stations.map { it.id })
        assertEquals(7.4, pack.stations[0].maxPowerKw, 1e-9)
        assertNull(pack.stations[0].cardPayment)
        assertEquals(7, stats.rows)
        assertEquals(1, stats.stations)
    }

    /** Declared « Accès réservé » by mistake: hundreds of fast chargers open to all were missing. */
    @Test
    fun keepsTheOperatorsOpenToAllAndDropsTheirFormerIds() {
        val reserved = "Accès réservé"
        val (_, pack) = convert(
            row("FRELCP1", "E1", "300", ccs = "true", access = reserved, cb = "true"),
            row("FRELCP2", "E2", "300", ccs = "true", access = reserved, cb = "false"),
            row("FRIOY1", "I1", "350", ccs = "true", access = reserved, cb = "true"),
            row("FRION1", "I0", "350", ccs = "true", cb = "true"),
            row("FRMIL1", "M1", "350", ccs = "true", access = reserved, cb = "true"),
        )
        assertEquals(listOf("FRELCP1", "FRIOY1"), pack.stations.map { it.id })
        val (_, former) = convert(row("FRION1", "I0", "350", ccs = "true"))
        assertEquals(listOf("FRION1"), former.stations.map { it.id })
    }

    @Test
    fun aBrandThatIsTheStationGivesWayToTheOperator() {
        fun network(brand: String, operator: String) =
            convert(row("S", "S1", "50", ccs = "true", brand = brand, operator = operator)).second.stations[0].network
        assertEquals("Atlante", network("Atlante - Station S", "Atlante France"))
        assertEquals("Freshmile", network("Station S", "Freshmile"))
        assertEquals("Lidl France", network("Lidl France", "Lidl"))
        assertEquals("Super U Station S", network("Super U Station S", "Autre"))
        assertEquals("Opérateur", network("692", "Opérateur"))
    }

    @Test
    fun headerOnlyRead() {
        val out = ByteArrayOutputStream()
        IrveCsv.toPack(StringReader(header + "\n" + row("A", "A1", "50", ccs = "true")), out, "2026-12-15")
        val header = IrvePack.readHeaderGzip(out.toByteArray().inputStream())
        assertEquals(4, header.size)
        assertEquals("Source last modified: 2026-12-01; generated: 2026-12-15", header[3])
        // The pack itself is plain gzip TSV, same as tools/volt/irve_pack.py writes.
        val text = GZIPInputStream(out.toByteArray().inputStream()).bufferedReader().readText()
        assertEquals(
            // « A » is far shorter than an IRVE id: said cut short.
            "A\t48.85000\t2.35000\t50\tC\t1\tRéseau A\tStation A\t\t\tParis\t24/7\t1\tI\n",
            text.lines().drop(4).joinToString("\n"),
        )
    }

    @Test
    fun rejectsFilesWithoutRequiredColumns() {
        val out = ByteArrayOutputStream()
        assertThrows(IOException::class.java) { IrveCsv.toPack(StringReader("a,b\n1,2"), out, "2026-12-15") }
        assertThrows(IOException::class.java) { IrveCsv.toPack(StringReader(""), out, "2026-12-15") }
    }

    @Test
    fun valueHelpers() {
        assertEquals("a b c", IrveCsv.clean("  a\tb \n c "))
        // Same as Python's str.split(): no-break and narrow no-break spaces count as spaces.
        assertEquals("0,25 € TTC", IrveCsv.clean("0,25\u00a0€\u202fTTC\u0085"))
        assertEquals("ab\uD83D\uDD0C", IrveCsv.takeCodePoints("ab\uD83D\uDD0Ccd", 3))
        assertEquals("ab", IrveCsv.takeCodePoints("ab", 80))
        // Same as Python's "%g".
        assertEquals("7.4", IrveCsv.formatKw(7.400000095367432))
        assertEquals("150", IrveCsv.formatKw(150.0))
        assertEquals("22.08", IrveCsv.formatKw(22.08))
        assertEquals("0.5", IrveCsv.formatKw(0.5))
        assertEquals(22.0, IrveCsv.powerKw("22000")!!, 1e-9)
        assertEquals(999.0, IrveCsv.powerKw("999")!!, 1e-9)
        assertNull(IrveCsv.powerKw(""))
    }

    /** Campaign 3: « 692 » shown as an operator: the town is kept, a numeric brand gives way to the operator. */
    @Test
    fun aNumericBrandGivesWayToTheOperatorAndTheTownIsKept() {
        val (_, pack) = convert(row("N", "N1", "150", ccs = "true", brand = "692", town = "Saumur"))
        val station = pack.stations.single()
        assertEquals("Opérateur", station.network)
        assertEquals("Saumur", station.town)
    }

    @Test
    fun theDeclaredHoursAreKeptUnlessThePointsDisagree() {
        val shop = "\"Mo-Fr 08:00-12:00,Mo-Fr 14:00-18:00\""
        val (_, pack) = convert(
            row("A", "A1", "50", ccs = "true", hours = shop),
            row("A", "A2", "50", ccs = "true", hours = shop),
            row("B", "B1", "50", ccs = "true"),
            row("B", "B2", "50", ccs = "true", hours = shop),
            row("B", "B3", "50", ccs = "true"),
            row("C", "C1", "50", ccs = "true", hours = ""),
            row("D", "D1", "50", ccs = "true", hours = "x".repeat(401)),
        )
        assertEquals(
            listOf("Mo-Fr 08:00-12:00,Mo-Fr 14:00-18:00", null, null, null),
            pack.stations.map { it.hours },
        )
    }

    /** The national file of December 2026 has no town column: every pack was built without a single town. */
    @Test
    fun theTownIsReadInTheAddress() {
        val address = "12 Rue du Moulin, Avion 62210 France"
        val (_, pack) = convert(
            row("A", "A1", "50", ccs = "true", town = "", address = address),
            row("B", "B1", "50", ccs = "true", town = "Lens", address = address),
        )
        assertEquals(listOf("Avion", "Lens"), pack.stations.map { it.town })
    }

    /** What the file says against a station: a cut id, a record or a producer's file left for years. */
    @Test
    fun theDoubtsOfAStationAreWrittenAndReadBack() {
        val (_, pack) = convert(
            row("FRAAAP1", "P1", "50", ccs = "true"),
            row("FRBBBP", "P2", "3.4", t2 = "true"),
            row("FRCCCP1", "P3", "22", t2 = "true", updated = "2023-06-23"),
            row("FRDDDP1", "P4", "22", t2 = "true", modified = "2024-11-06T10:00:00+00:00"),
            row("FREEEP1", "P5", "22", t2 = "true", updated = "2023-12-02"),
        )
        val doubts = pack.stations.associate { it.id to it.doubts }
        assertEquals(emptySet<ChargerDoubt>(), doubts["FRAAAP1"])
        assertEquals(setOf(ChargerDoubt.ID_CUT_SHORT), doubts["FRBBBP"])
        assertEquals(setOf(ChargerDoubt.NOT_UPDATED), doubts["FRCCCP1"])
        assertEquals(setOf(ChargerDoubt.NOT_REPUBLISHED), doubts["FRDDDP1"])
        // Three years before the newest date of the file (2026-12-01), to the day.
        assertEquals(emptySet<ChargerDoubt>(), doubts["FREEEP1"])
        assertTrue(pack.stations.first { it.id == "FRBBBP" }.toConfirm)
    }

    @Test
    fun aPackWithoutTheDoubtsColumnSaysNoDoubt() {
        val line = "FRAAAP1\t48.85\t2.35\t50\tC\t1\tRéseau\tStation\t\t\tParis\t24/7\t1"
        assertEquals(emptySet<ChargerDoubt>(), IrvePack.parse(line)!!.doubts)
        assertEquals(setOf(ChargerDoubt.NOT_UPDATED, ChargerDoubt.ID_CUT_SHORT), IrvePack.parse("$line\tOIX")!!.doubts)
    }
}

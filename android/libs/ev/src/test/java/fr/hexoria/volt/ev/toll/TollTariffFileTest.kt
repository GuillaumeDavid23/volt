package fr.hexoria.volt.ev.toll

import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.TollClass
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TollTariffFileTest {
    private val tables = TollTariffFile.parse(File("../../app/src/main/assets/volt/toll_tariffs.json").readText())
    private val engine = TollEngine(tables)
    private val now = 1_790_000_000_000L // December 2026

    @Test
    fun shippedFileHasBothNetworksDatedAndSourced() {
        assertEquals(listOf("APRR", "AREA"), tables.map { it.network })
        tables.forEach {
            assertTrue(it.source, it.source.contains("Licence Ouverte 2.0"))
            assertTrue(it.validFromMs <= now)
            assertTrue(it.stations.size > 40)
        }
        // Names the PDF extraction had split are repaired ("ST" + "AMAND-MONTROND ALLAINES").
        val aprr = tables.first()
        assertTrue("ST AMAND-MONTROND" in aprr.stations)
        assertFalse("ST" in aprr.stations)
    }

    @Test
    fun aClosedSystemStretchIsPricedBothWaysByClass() {
        val there = TollPassage("APRR", "AUXERRE NORD", "BEAUNE NORD")
        val back = TollPassage("APRR", "BEAUNE NORD", "AUXERRE NORD")
        val est = engine.estimate(true, listOf(there), TollClass.CLASS_1, now)
        assertEquals(13.3, (est as TollEstimate.Priced).eur, 1e-9)
        assertEquals(est, engine.estimate(true, listOf(back), TollClass.CLASS_1, now))
        val moto = engine.estimate(true, listOf(there), TollClass.CLASS_5, now) as TollEstimate.Priced
        assertEquals(8.0, moto.eur, 1e-9)
    }

    @Test
    fun boothsAreMatchedOnlyWhenTheNameIsUnambiguous() {
        val m = TollMatcher.match(listOf("Péage de Auxerre Nord", "Gare de péage de Beaune Nord"), tables)
        assertTrue(m.complete)
        assertEquals(listOf(TollPassage("APRR", "AUXERRE NORD", "BEAUNE NORD")), m.passages)
        assertEquals(13.3, (engine.estimate(true, m, TollClass.CLASS_1, now) as TollEstimate.Priced).eur, 1e-9)

        // « Beaune » alone could be Beaune Nord or Beaune Sud: never guessed.
        val vague = TollMatcher.match(listOf("Auxerre Nord", "Péage de Beaune"), tables)
        assertFalse(vague.complete)
        assertTrue(engine.estimate(true, vague, TollClass.CLASS_1, now).money is Money.Unknown)

        // Open barrier priced alone; an entry without an exit stays unknown.
        val open = TollMatcher.match(listOf("Barrière de péage de Crottet"), tables)
        assertEquals(listOf(TollPassage("APRR", "CROTTET")), open.passages)
        assertNull(open.passages.single().exitId)
        val noExit = TollMatcher.match(listOf("Auxerre Nord"), tables)
        assertEquals(listOf("AUXERRE NORD"), noExit.unmatched)

        // Two map nodes for one booth are one passage; « Péage du » is a prefix like « Péage de ».
        val doubled = TollMatcher.match(
            listOf("Péage d'Auxerre Nord", "Auxerre Nord", "Péage du Beaune Nord", "Beaune Nord"),
            tables,
        )
        assertEquals(listOf(TollPassage("APRR", "AUXERRE NORD", "BEAUNE NORD")), doubled.passages)
        assertTrue(doubled.complete)
    }

    @Test
    fun anUnreadableFileGivesNoTableAndNoPrice() {
        assertTrue(TollTariffFile.parse("not json").isEmpty())
        val none = TollEngine(emptyList())
        val est = none.estimate(
            true,
            listOf(TollPassage("APRR", "AUXERRE NORD", "BEAUNE NORD")),
            TollClass.CLASS_1,
            now,
        )
        assertTrue(est.money is Money.Unknown)
    }
}

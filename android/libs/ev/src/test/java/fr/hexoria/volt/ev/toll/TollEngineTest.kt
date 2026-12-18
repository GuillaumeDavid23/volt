package fr.hexoria.volt.ev.toll

import fr.hexoria.volt.ev.garage.TollClass
import org.junit.Assert.assertEquals
import org.junit.Test

class TollEngineTest {
    private val old = TollTariffTable(
        "APRR",
        validFromMs = 1_000,
        source = "APRR 2025",
        prices = mapOf(TollTariffTable.Key("A", "B") to mapOf(TollClass.CLASS_1 to 10.0)),
    )
    private val current = TollTariffTable(
        "APRR",
        validFromMs = 2_000,
        source = "APRR 2026",
        prices = mapOf(
            TollTariffTable.Key("A", "B") to mapOf(TollClass.CLASS_1 to 10.5),
            TollTariffTable.Key("G", null) to mapOf(TollClass.CLASS_1 to 2.1),
        ),
    )
    private val engine = TollEngine(listOf(old, current))
    private val ab = TollPassage("APRR", "A", "B")

    @Test
    fun noTollOnlyWhenTheMapSaysSo() {
        assertEquals(TollEstimate.NoToll, engine.estimate(false, emptyList(), TollClass.CLASS_1, 3_000))
        assertEquals(
            TollEstimate.Unknown(TollEngine.NO_MAP_DATA),
            engine.estimate(null, emptyList(), TollClass.CLASS_1, 3_000),
        )
        assertEquals(
            TollEstimate.Unknown(TollEngine.NOT_MATCHED),
            engine.estimate(true, emptyList(), TollClass.CLASS_1, 3_000),
        )
    }

    @Test
    fun usesTheLatestTableAlreadyInForce() {
        assertEquals(
            TollEstimate.Priced(10.5, listOf("APRR 2026")),
            engine.estimate(true, listOf(ab), TollClass.CLASS_1, 3_000),
        )
        assertEquals(
            TollEstimate.Priced(10.0, listOf("APRR 2025")),
            engine.estimate(true, listOf(ab), TollClass.CLASS_1, 1_500),
        )
    }

    @Test
    fun openBarrierAndClosedSystemAddUp() {
        val gate = TollPassage("APRR", "G")
        val e = engine.estimate(true, listOf(ab, gate), TollClass.CLASS_1, 3_000) as TollEstimate.Priced
        assertEquals(12.6, e.eur, 1e-9)
    }

    @Test
    fun missingPricesAreNeverZero() {
        val reverse = TollPassage("APRR", "B", "A")
        val partial = engine.estimate(true, listOf(ab, reverse), TollClass.CLASS_1, 3_000)
        assertEquals(TollEstimate.Partial(10.5, listOf(reverse)), partial)
        assertEquals(true, partial.money is fr.hexoria.volt.ev.cost.Money.Unknown)
        assertEquals(
            TollEstimate.Unknown(TollEngine.NO_TARIFF),
            engine.estimate(true, listOf(ab), TollClass.CLASS_2, 3_000),
        )
        assertEquals(TollEstimate.Unknown(TollEngine.NO_CLASS), engine.estimate(true, listOf(ab), null, 3_000))
        assertEquals(
            TollEstimate.Unknown(TollEngine.NO_TARIFF),
            engine.estimate(true, listOf(ab), TollClass.CLASS_1, 500),
        )
    }
}

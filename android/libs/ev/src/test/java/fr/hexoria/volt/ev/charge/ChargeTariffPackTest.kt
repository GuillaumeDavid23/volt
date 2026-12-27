package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.TripCostEngine
import java.io.File
import java.util.zip.GZIPInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeTariffPackTest {
    private val text = """
        # Tarifs de recharge à l'acte, QualiCharge (DGEC), Licence Ouverte 2.0
        # Généré le 2026-12-17
        FLAT	0	0	0	0-1440:0.49	0
        NIGHT	0	0	0	0-480:0.264;480-1260:0.636;1260-1440:0.264	0
        IDLE	1	0.5	45	0-1440:0.39	1
    """.trimIndent()

    private val pack = ChargeTariffPack.parse(text.reader().buffered())

    @Test
    fun readsRowsAndDate() {
        assertEquals(3, pack.size)
        assertEquals("2026-12-17", pack.generated)
        assertNull(pack.tariff("ABSENT"))
    }

    @Test
    fun priceDependsOnTheHour() {
        assertEquals(0.264, pack.tariff("NIGHT", 2 * 60)!!.eurPerKwh!!, 1e-9)
        assertEquals(0.636, pack.tariff("NIGHT", 14 * 60)!!.eurPerKwh!!, 1e-9)
        assertEquals("unknown hour: cheapest band", 0.264, pack.tariff("NIGHT")!!.eurPerKwh!!, 1e-9)
    }

    @Test
    fun occupancyFeeStartsAfterItsFreeWindow() {
        val tariff = pack.tariff("IDLE", 600)!!
        assertTrue(tariff.partial)
        val short = TripCostEngine.bill(ChargeStopEnergy(20.0, 30.0, ChargerKind.DC, tariff), EnergyTariffs())
        val long = TripCostEngine.bill(ChargeStopEnergy(20.0, 55.0, ChargerKind.DC, tariff), EnergyTariffs())
        val energy = 20.0 / ChargeStopEnergy.DC_EFFICIENCY * 0.39 + 1.0
        assertEquals(energy, (short as Money.Known).eur, 1e-6)
        assertEquals(energy + 10 * 0.5, (long as Money.Known).eur, 1e-6)
    }

    @Test
    fun embeddedPackIsReadable() {
        val file = File("../../app/src/main/assets/volt/charge_tariffs.tsv.gz")
        val embedded = GZIPInputStream(file.inputStream()).bufferedReader().use { ChargeTariffPack.parse(it) }
        assertTrue("only ${embedded.size} stations", embedded.size > 7000)
        assertEquals(0.59, embedded.usual("FRPD1NEW", 150.0)!!.eurPerKwh!!, 0.2)
    }
}

package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which price applies at a charger, and which ones are only indicative. */
class IndicativePriceTest {
    private val pack = ChargeTariffPack.parse(
        """
        # Généré le 2026-12-27
        =FRAAA	10000	0.62	page
        =FRAAA	50	0.52	page
        FRAAAPUB	0	0	0	0-1440:0.49	0
        """.trimIndent().reader().buffered(),
    )

    private fun station(id: String, pricing: String? = null, kw: Double = 150.0) =
        ChargingStation(id, id, 48.0, 2.0, kw, setOf(Connector.CCS), network = "Volta", pricing = pricing, source = "t")

    private fun pricing(prefs: ChargeChoicePrefs = ChargeChoicePrefs(), dc: Sourced<Double>? = null) = ChargePricing(
        tariffOf = { s, minute -> pack.tariff(s.id, minute) },
        fallback = EnergyTariffs(publicDcEurPerKwh = dc),
        prefs = prefs,
        usualOf = { pack.usual(it.id, it.maxPowerKw) },
    )

    private fun price(s: ChargingStation, p: ChargePricing = pricing()) = p.price(s, 20.0, 1200.0)

    @Test
    fun theStationThenItsFileThenItsOperator() {
        val published = price(station("FRAAAPUB", "0,30 €/kWh"))
        assertEquals(PriceOrigin.STATION, published.origin)
        assertEquals(0.49, published.eurPerKwh!!, 1e-9)
        assertTrue(published.known)

        val declared = price(station("FRAAAOLD", "0,45 €/kWh"))
        assertEquals(PriceOrigin.DECLARED, declared.origin)
        assertEquals(0.45, declared.eurPerKwh!!, 1e-9)
        assertFalse("undated: never shown as the price of the station", declared.known)

        val usual = price(station("FRAAANEW"))
        assertEquals(PriceOrigin.OPERATOR, usual.origin)
        assertEquals(0.62, usual.eurPerKwh!!, 1e-9)
        assertFalse(usual.known)
        assertEquals(Provenance.ESTIMATED, (usual.money as Money.Known).provenance)
    }

    @Test
    fun theUsualPriceFollowsThePower() {
        assertEquals(0.52, price(station("FRAAANEW", kw = 50.0)).eurPerKwh!!, 1e-9)
        assertNull("another operator", pack.usual("FRBBB1", 150.0))
    }

    @Test
    fun whatTheDriverSetGoesFirst() {
        val subscribed = price(station("FRAAAPUB"), pricing(ChargeChoicePrefs(subscriptions = mapOf("Volta" to 0.35))))
        assertEquals(PriceOrigin.SUBSCRIPTION, subscribed.origin)
        assertEquals(0.35, subscribed.eurPerKwh!!, 1e-9)

        val typed = price(station("FRAAANEW"), pricing(dc = Sourced(0.55, Provenance.MANUAL)))
        assertEquals(PriceOrigin.ESTIMATED, typed.origin)
        assertEquals(0.55, typed.eurPerKwh!!, 1e-9)
        val filled = price(station("FRAAANEW"), pricing(dc = Sourced(0.60, Provenance.ESTIMATED)))
        assertEquals("a default gives way to the operator", 0.62, filled.eurPerKwh!!, 1e-9)
    }

    @Test
    fun aMissingPriceIsNeverZero() {
        val nothing = price(station("FRBBB1", "Payant"))
        assertEquals(PriceOrigin.ESTIMATED, nothing.origin)
        assertNull(nothing.eurPerKwh)
        assertTrue(nothing.money is Money.Unknown)
        assertNull(pricing().knownEurPerKwh(station("FRAAANEW")))
    }

    @Test
    fun readsTextsWithOnePrice() {
        fun read(text: String) = DeclaredPrice.read(text)?.eurPerKwh
        assertEquals(0.54, read("0,54 € TTC / kWh")!!, 1e-9)
        assertEquals(0.49, read("HPC 49cts/Kwh")!!, 1e-9)
        assertEquals(0.69, read("0.69€ / kwh")!!, 1e-9)
        assertEquals("damaged euro sign", 0.40, read("0.40\u0080 / kwh")!!, 1e-9)
        assertEquals("without VAT", 0.60, read("0,50€KWHHT")!!, 1e-9)
        assertEquals("VAT left out by the software", 0.56, read("par défaut : 0.4667€ par kwh de charge")!!, 1e-3)
        assertEquals(0.40, read("0,40€ / kwh pour les non abonnés.")!!, 1e-9)
        assertTrue(DeclaredPrice.read("Bornes rapides: 2€ + 0.59€ / kWh")!!.partial)
        assertFalse(DeclaredPrice.read("0,54 € TTC / kWh")!!.partial)
    }

    @Test
    fun leavesDoubtfulTextsUnread() {
        val texts = listOf(
            null, "", "gratuit", "Inconnu", "0.4916", "0 pour utilisateur", "https://a.fr/0,45", "0,025€ / min",
            "0,30 € TTC/kWh (0,25 € HT)", "AC 0,39€/kWh DC 0,59€/kWh", "0,20 €/kWh pour les abonnés", "0.2 cts du kWh",
        )
        texts.forEach { assertNull(it, DeclaredPrice.read(it)) }
    }
}

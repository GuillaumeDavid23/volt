package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.ChargerSummary.PowerClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargerSummaryTest {
    private val lat = 48.8566
    private val lon = 2.3522

    /** About 1 m per 0.000009 degree of latitude. */
    private fun north(meters: Double) = lat + meters / 111_195.0

    @Suppress("LongParameterList") // Test fixture: named arguments with defaults.
    private fun station(
        id: String,
        metersNorth: Double,
        kw: Double = 50.0,
        connectors: Set<Connector> = setOf(Connector.CCS),
        points: Int? = 2,
        network: String? = "Ionity",
        card: Boolean? = null,
        pricing: String? = null,
    ) = ChargingStation(
        id = id,
        name = "Station $id",
        lat = north(metersNorth),
        lon = lon,
        maxPowerKw = kw,
        connectors = connectors,
        pointCount = points,
        network = network,
        pricing = pricing,
        cardPayment = card,
        source = "IRVE",
    )

    private fun provider(vararg stations: ChargingStation) = GridStationIndex(stations.toList())

    @Test
    fun nothingNearby() {
        assertNull(ChargerSummary.near(provider(station("far", 500.0)), lat, lon))
        assertNull(ChargerSummary.near(provider(), lat, lon))
    }

    @Test
    fun invalidCoordinatesGiveNothing() {
        assertNull(ChargerSummary.near(provider(station("a", 0.0)), Double.NaN, lon))
    }

    @Test
    fun mergesTheStationsOfOneSiteNearestFirst() {
        val summary = ChargerSummary.near(
            provider(
                station("b", 40.0, kw = 22.0, connectors = setOf(Connector.TYPE2), points = 4, network = "Izivia"),
                station("a", 5.0, kw = 150.0, points = 2, network = "Ionity"),
                station("far", 300.0, kw = 350.0),
            ),
            lat,
            lon,
        )!!
        assertEquals(listOf("a", "b"), summary.stations.map { it.id })
        assertEquals(5.0, summary.nearestMeters, 0.5)
        assertEquals(150.0, summary.maxPowerKw, 0.0)
        assertEquals(setOf(Connector.CCS, Connector.TYPE2), summary.connectors)
        assertEquals(6, summary.pointCount)
        assertEquals(listOf("Ionity", "Izivia"), summary.networks)
        assertTrue(summary.isAtPlace)
        assertEquals(PowerClass.ULTRA_FAST, summary.powerClass)
    }

    @Test
    fun unknownPointCountIsNotGuessed() {
        val summary = ChargerSummary.near(provider(station("a", 0.0), station("b", 1.0, points = null)), lat, lon)!!
        assertNull(summary.pointCount)
    }

    @Test
    fun nearbyIsNotAtThePlace() {
        val summary = ChargerSummary.near(provider(station("a", 45.0)), lat, lon)!!
        assertFalse(summary.isAtPlace)
    }

    @Test
    fun compatibilityNeverGuessesFromMissingData() {
        val ccs = ChargerSummary.near(provider(station("a", 0.0)), lat, lon)!!
        assertEquals(true, ccs.compatibleWith(setOf(Connector.CCS, Connector.TYPE2)))
        val chademo = ChargerSummary.near(
            provider(station("a", 0.0, connectors = setOf(Connector.CHADEMO))),
            lat,
            lon,
        )!!
        assertEquals(false, chademo.compatibleWith(setOf(Connector.CCS, Connector.TYPE2)))
        val unknown = ChargerSummary.near(provider(station("a", 0.0, connectors = emptySet())), lat, lon)!!
        assertNull(unknown.compatibleWith(setOf(Connector.CCS)))
    }

    @Test
    fun cardPaymentIsOnlyNoWhenEveryStationSaysNo() {
        fun card(vararg answers: Boolean?) = ChargerSummary.near(
            provider(*answers.mapIndexed { i, a -> station("s$i", i.toDouble(), card = a) }.toTypedArray()),
            lat,
            lon,
        )!!.cardPayment
        assertEquals(true, card(false, true))
        assertEquals(false, card(false, false))
        assertNull(card(false, null))
    }

    @Test
    fun blankNetworkAndPricingAreDropped() {
        val summary = ChargerSummary.near(
            provider(
                station("a", 0.0, network = " ", pricing = ""),
                station("b", 1.0, network = null, pricing = "0,40 €/kWh"),
            ),
            lat,
            lon,
        )!!
        assertTrue(summary.networks.isEmpty())
        assertEquals("0,40 €/kWh", summary.pricing)
    }

    @Test
    fun powerClasses() {
        assertEquals(PowerClass.UNKNOWN, PowerClass.of(0.0))
        assertEquals(PowerClass.UNKNOWN, PowerClass.of(Double.NaN))
        assertEquals(PowerClass.NORMAL, PowerClass.of(7.4))
        assertEquals(PowerClass.NORMAL, PowerClass.of(22.0))
        assertEquals(PowerClass.FAST, PowerClass.of(50.0))
        assertEquals(PowerClass.ULTRA_FAST, PowerClass.of(150.0))
    }
}

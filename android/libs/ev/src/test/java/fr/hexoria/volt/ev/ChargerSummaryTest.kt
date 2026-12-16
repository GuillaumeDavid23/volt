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
    fun describesOnlyTheNearestStationNeverAMix() {
        val summary = ChargerSummary.near(
            provider(
                station(
                    "b",
                    40.0,
                    kw = 22.0,
                    connectors = setOf(Connector.TYPE2),
                    points = 4,
                    network = "Izivia",
                    card = false,
                ),
                station("a", 5.0, kw = 150.0, points = 2, network = "Ionity", card = true, pricing = "0,49 €/kWh"),
                station("far", 300.0, kw = 350.0),
            ),
            lat,
            lon,
        )!!
        assertEquals("a", summary.station.id)
        assertEquals(5.0, summary.distanceMeters, 0.5)
        assertEquals(150.0, summary.maxPowerKw, 0.0)
        assertEquals(setOf(Connector.CCS), summary.connectors)
        assertEquals(2, summary.pointCount)
        assertEquals("Ionity", summary.network)
        assertEquals(true, summary.cardPayment)
        assertEquals("0,49 €/kWh", summary.pricing)
        assertTrue(summary.isAtPlace)
        assertEquals(PowerClass.ULTRA_FAST, summary.powerClass)
        // The neighbour keeps its own data and is only listed.
        assertEquals(listOf("b"), summary.others.map { it.station.id })
        assertEquals(22.0, summary.others.single().station.maxPowerKw, 0.0)
        assertEquals(40.0, summary.others.single().distanceMeters, 0.5)
    }

    @Test
    fun aNeighboursDataNeverFillsAGap() {
        val summary = ChargerSummary.near(
            provider(
                station("a", 0.0, points = null, network = null, card = null, pricing = null, connectors = emptySet()),
                station("b", 10.0, points = 8, network = "Ionity", card = true, pricing = "0,40 €/kWh"),
            ),
            lat,
            lon,
        )!!
        assertNull(summary.pointCount)
        assertNull(summary.network)
        assertNull(summary.cardPayment)
        assertNull(summary.pricing)
        assertNull(summary.compatibleWith(setOf(Connector.CCS)))
    }

    @Test
    fun tiesAreBrokenByIdSoTheCardIsStable() {
        val summary = ChargerSummary.near(provider(station("z", 10.0), station("m", 10.0)), lat, lon)!!
        assertEquals("m", summary.station.id)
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
    fun blankNetworkAndPricingAreUnknown() {
        val summary = ChargerSummary.near(provider(station("a", 0.0, network = " ", pricing = "")), lat, lon)!!
        assertNull(summary.network)
        assertNull(summary.pricing)
    }

    @Test
    fun vehicleLimitsAreTheCarsOwnAndOnlyForSharedConnectors() {
        val e208 = VehicleProfile.PEUGEOT_E208_2020
        val both = ChargerSummary.near(
            provider(
                station("a", 0.0, kw = 150.0, connectors = setOf(Connector.CCS, Connector.TYPE2, Connector.CHADEMO)),
            ),
            lat,
            lon,
        )!!
        val limits = both.vehicleLimitsKw(e208)
        assertEquals(setOf(Connector.CCS, Connector.TYPE2), limits.keys)
        assertEquals(e208.dcCurve.peakKw, limits[Connector.CCS]!!, 0.0)
        assertEquals(e208.maxAcKw, limits[Connector.TYPE2]!!, 0.0)
        assertTrue(limits[Connector.CCS]!! < both.maxPowerKw)
        val none = ChargerSummary.near(provider(station("b", 0.0, connectors = emptySet())), lat, lon)!!
        assertTrue(none.vehicleLimitsKw(e208).isEmpty())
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

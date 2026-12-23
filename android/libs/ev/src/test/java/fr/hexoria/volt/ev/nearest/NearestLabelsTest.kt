package fr.hexoria.volt.ev.nearest

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class NearestLabelsTest {
    private val e208 = VehicleProfile.PEUGEOT_E208_2020

    private fun station(
        name: String,
        kw: Double = 150.0,
        network: String? = null,
        town: String? = null,
        connectors: Set<Connector> = setOf(Connector.CCS, Connector.TYPE2),
    ) = ChargingStation(
        id = "id",
        name = name,
        lat = 45.7,
        lon = 4.8,
        maxPowerKw = kw,
        connectors = connectors,
        network = network,
        source = "test",
        town = town,
    )

    @Test
    fun `an operator reference never shows as the name`() {
        val ref = "Tohmo/f8b9c7cd-6119-4322-9c1e-0a1b2c3d4e5f"
        assertEquals("Tohmo — Vienne", NearestLabels.chargerName(station(ref, town = "Vienne")))
        assertEquals("Tohmo", NearestLabels.chargerName(station(ref)))
        assertEquals("Tohmo — Givors", NearestLabels.chargerName(station(ref, network = "Tohmo", town = "Givors")))
        val bare = NearestLabels.chargerName(station("f8b9c7cd-6119-4322-9c1e-0a1b2c3d4e5f", town = "Lyon"))
        assertEquals("Lyon", bare)
        assertNull(NearestLabels.chargerName(station("FRA12E345678")))
        assertFalse(NearestLabels.chargerName(station(ref, town = "Lyon"))!!.contains("f8b9"))
    }

    @Test
    fun `a real station name is kept`() {
        assertEquals("Aire de Vienne", NearestLabels.chargerName(station("Aire de Vienne", network = "Ionity")))
    }

    @Test
    fun `the station power shows with the car limit when lower`() {
        val p = NearestLabels.chargerPower(station("a", kw = 150.0), e208)!!
        assertEquals(150, p.stationKw)
        assertEquals(e208.dcCurve.peakKw.toInt(), p.carKw)
        assertEquals(NearestLabels.Power(50, null), NearestLabels.chargerPower(station("b", kw = 50.0), e208))
        assertEquals(NearestLabels.Power(150, null), NearestLabels.chargerPower(station("c"), null))
    }

    @Test
    fun `an unknown or implausible power is not shown`() {
        assertNull(NearestLabels.chargerPower(station("a", kw = 0.0), e208))
        assertNull(NearestLabels.chargerPower(station("b", kw = 22000.0), e208))
        assertNull(NearestLabels.chargerPower(station("c", kw = Double.NaN), null))
    }
}

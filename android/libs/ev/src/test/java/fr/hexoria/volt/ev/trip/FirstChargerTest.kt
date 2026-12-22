package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstChargerTest {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val ruralStart = 50.250 to 2.040
    private val royan = 45.624 to -1.029

    private fun st(id: String, lat: Double, lon: Double, kw: Double, c: Connector = Connector.CCS) =
        ChargingStation(id, id, lat, lon, kw, setOf(c), source = "test")

    private val stations = listOf(
        st("hesdin", 50.3715, 2.0275, 50.0), // 13.6 km, away from Royan
        st("abbeville", 50.0973, 1.8691, 300.0), // 21 km, towards Royan
        st("auxi-ac", 50.2280, 2.1177, 150.0, Connector.TYPE2), // not for this car
        st("amiens", 49.89, 2.30, 150.0), // 45 km
    )

    @Test
    fun picksTheReachableChargerThatGoesTowardsTheDestination() {
        val pick = FirstCharger.pick(stations, ruralStart, royan, 20.0, profile, 0.19)!!
        assertEquals("abbeville", pick.station.id)
        assertTrue(pick.arrivalSocPercent in 6.0..20.0)
    }

    @Test
    fun nothingWhenNoChargerIsInReach() {
        assertNull(FirstCharger.pick(stations, ruralStart, royan, 8.0, profile, 0.19))
        // Just enough for the closest one only.
        assertEquals("hesdin", FirstCharger.pick(stations, ruralStart, royan, 14.0, profile, 0.19)?.station?.id)
    }
}

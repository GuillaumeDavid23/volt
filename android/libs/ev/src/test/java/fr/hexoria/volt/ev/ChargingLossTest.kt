package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The losses of a charge: counted once, whichever of the car and the station is the limit. */
class ChargingLossTest {
    private val kona = VehicleProfile.HYUNDAI_KONA_SX2_48
    private val curve = kona.dcCurve

    private fun minutes(stationKw: Double) = curve.chargeTimeS(10.0, 80.0, kona.usableCapacityKwh, stationKw) / 60

    /** Hyundai and ev-database: 41 to 43 minutes from 10 to 80 %. */
    @Test
    fun aStationStrongerThanTheCarGivesThePublishedTime() {
        assertEquals(41.0, minutes(100.0), 2.0)
        assertEquals(minutes(100.0), minutes(350.0), 1e-9)
        assertEquals(minutes(350.0), minutes(curve.usefulStationKw), 1e-6)
    }

    @Test
    fun aStationWeakerThanTheCarLosesPartOfItsPower() {
        val stored = 0.7 * kona.usableCapacityKwh
        assertEquals(stored / ChargeStopEnergy.DC_EFFICIENCY / 25 * 60, minutes(25.0), 0.1)
        assertTrue("a 50 kW station gives less than 50 kW to the battery", minutes(50.0) > minutes(100.0) + 2)
    }
}

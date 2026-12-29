package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.trip.Meal
import fr.hexoria.volt.ev.trip.MealStop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeStayTest {
    private val kona = VehicleProfile.HYUNDAI_KONA_SX2_48
    private val station = ChargingStation("S", "S", 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "test")
    private val planned = ChargeStop(StationOnRoute(station, 100.0, 0.5), 30.0, 70.0, 1700.0)

    private fun minutes(arrival: Double?, stop: ChargeStop = planned) = ChargeStay.seconds(stop, arrival, kona) / 60

    /** The level is corrected from 60 to 42 % on the road: the charge is longer, and so is the trip. */
    @Test
    fun aLowerArrivalMakesALongerCharge() {
        // 58 points of 48.4 kWh at 50 kW, then five minutes to plug in.
        assertEquals(0.58 * 48.4 / 50 * 60 + 5, minutes(12.0), 0.5)
        assertTrue(minutes(12.0) > 1700.0 / 60 + 8)
        assertTrue(minutes(50.0) < 1700.0 / 60 - 8)
    }

    @Test
    fun aboutThePlannedLevelOrUnknownKeepsThePlannedTime() {
        listOf(null, Double.NaN, 28.0, 32.5).forEach { assertEquals(1700.0 / 60, minutes(it), 1e-9) }
    }

    @Test
    fun aLevelAboveTheTargetStillCountsTheStop() = assertEquals(5.0, minutes(80.0), 1e-9)

    @Test
    fun theMealIsNeverShortened() {
        val place = FoodPlace(MealKind.RESTAURANT, "R", 50, 60, null)
        val stop = planned.copy(meal = MealStop(Meal.LUNCH, place, true))
        assertEquals(stop.meal!!.stayS / 60, minutes(60.0, stop), 1e-9)
    }
}

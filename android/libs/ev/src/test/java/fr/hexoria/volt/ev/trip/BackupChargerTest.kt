package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupChargerTest {
    private val kona = VehicleProfile.HYUNDAI_KONA_SX2_48
    private val estimator = EnergyConsumptionEstimator(kona)
    private val route = List(200) { RouteSegment(1.0, 110.0) }

    private fun at(km: Double, kw: Double = 150.0, change: (ChargingStation) -> ChargingStation = { it }) =
        StationOnRoute(
            change(ChargingStation("S$km", "S$km", km / 111, 0.0, kw, setOf(Connector.CCS), source = "test")),
            km,
            0.5,
        )

    private fun backup(
        arrival: Double,
        vararg others: StationOnRoute,
        prefs: PlannerPreferences = PlannerPreferences(),
    ): BackupCharger? {
        val planned = at(100.0)
        val plan = ChargePlan(true, listOf(ChargeStop(planned, arrival, 80.0, 1500.0)), 20.0, 0.0, 0.0)
        return BackupChargers(route, kona, estimator, prefs).of(plan, others.toList() + planned)["S100.0"]
    }

    @Test
    fun theNextChargerFurtherOnIsTheBackupNeverTheOneBefore() {
        val found = backup(20.0, at(95.0), at(112.0), at(120.0))!!
        assertEquals("S112.0", found.station.station.id)
        assertEquals(12.0, found.kmAfter, 1e-9)
        val used = estimator.routeKwh(List(12) { RouteSegment(1.0, 110.0) }) / kona.usableCapacityKwh * 100
        assertEquals("the planned charge is not counted", 20.0 - used, found.arrivalPercent, 0.5)
    }

    @Test
    fun aChargerOutOfReachIsNoBackup() {
        assertNull(backup(10.0, at(95.0), at(125.0)))
        assertNull(backup(20.0, at(95.0)))
        (6..30).forEach { level ->
            backup(level.toDouble(), at(103.0), at(110.0), at(130.0))?.let { assertTrue(it.arrivalPercent >= 5.0) }
        }
    }

    @Test
    fun aBrokenOrClosedChargerAndTheSameSiteAreLeftOut() {
        val broken = at(105.0) { it.copy(availability = Availability.OUT_OF_SERVICE) }
        val closed = at(106.0) { it.copy(hours = "Mo-Su 08:00-09:00") }
        val sameSite = at(100.01)
        val noon = PlannerPreferences(departureMinuteOfDay = 12 * 60, departureWeekday = 2)
        assertEquals("S110.0", backup(25.0, sameSite, broken, closed, at(110.0), prefs = noon)!!.station.station.id)
    }

    @Test
    fun aSlowOneOnlyWhenNothingFasterIsWithinReach() {
        assertEquals("S110.0", backup(25.0, at(104.0, kw = 22.0), at(110.0))!!.station.station.id)
        assertEquals("S104.0", backup(12.0, at(104.0, kw = 22.0), at(130.0))!!.station.station.id)
    }

    @Test
    fun aDoubtfulAccessGivesWayToASureOneALittleFurther() {
        val doubtful = at(104.0).copy(farSide = true)
        assertEquals("S110.0", backup(25.0, doubtful, at(110.0))!!.station.station.id)
        assertEquals("S104.0", backup(25.0, doubtful, at(120.0))!!.station.station.id)
    }
}

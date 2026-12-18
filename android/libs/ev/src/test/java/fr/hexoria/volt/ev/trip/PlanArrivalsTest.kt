package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.energy.EnergyFixtures
import fr.hexoria.volt.ev.telemetry.EnergyTelemetryFields
import fr.hexoria.volt.ev.telemetry.EnergyTripTelemetry
import fr.hexoria.volt.ev.telemetry.TelemetryPolicy
import fr.hexoria.volt.ev.telemetry.TelemetryTypes
import fr.hexoria.volt.ev.telemetry.TripVehicle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Central and prudent arrival per leg of a trip with charges. SYNTHETIC winter motorway, physics engine. */
class PlanArrivalsTest {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val estimator = EnergyFixtures.at(3.0)
    private val route = (1..450).map { RouteSegment(1.0, 110.0) }
    private fun station(id: String, km: Double) =
        StationOnRoute(ChargingStation(id, id, 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t"), km, 1.0)

    private fun check(): PlanCheckResult {
        val stations = (1..20).map { station("s$it", it * 20.0) }
        val plan = EVRoutePlanner(profile, estimator).plan(route, 90.0, stations)
        val km = plan.stops.map { it.stationOnRoute.routeKm }
        return PlanCheck.run(route, km, plan.stops, 90.0, profile, estimator)
    }

    @Test
    fun everyLegHasACentralAndAPrudentArrivalChainedThroughTheCharges() {
        val c = check()
        val a = c.arrivals()
        assertTrue(a.stops >= 1)
        assertEquals(c.legs.size, a.legs.size)
        assertEquals(90.0, a.legs.first().startPercent, 0.0)
        a.legs.zipWithNext().forEach { (leg, next) ->
            // The next leg leaves at the level the stop charges to: the central chain, not a prudent one.
            assertEquals(leg.departurePercent!!, next.startPercent, 0.0)
            assertEquals(leg.startPercent - leg.kwh / profile.usableCapacityKwh * 100, leg.centralPercent, 1e-9)
        }
        a.legs.forEach { assertTrue(it.prudentPercent < it.centralPercent) }
        assertNull(a.legs.last().stationId)
        assertNull(a.legs.last().departurePercent)
        assertEquals(c.arrivalSocPercent, a.finalCentralPercent!!, 0.0)
    }

    @Test
    fun telemetryGetsPlainFieldsPerLeg() {
        val a = check().arrivals()
        val out = mutableListOf<Pair<String, Map<String, Any?>>>()
        val trips = EnergyTripTelemetry({ type, fields -> out += type to fields }, { "trip-1" })
        trips.navigationStarted(0L, TripVehicle("ab12", profile.id, 46.3, null, "energy-2.0"))
        trips.chargePlan(EnergyTripTelemetry.REASON_INITIAL, a)
        val f = out.single { it.first == TelemetryTypes.CHARGE_PLAN }.second
        assertEquals("trip-1", f["trip"])
        assertEquals(a.stops, f["stops"])
        assertEquals(a.legs[0].centralPercent, f["leg1_arrival_pct"])
        assertEquals(a.legs[0].prudentPercent, f["leg1_arrival_prudent_pct"])
        assertEquals(a.legs[0].departurePercent, f["leg1_depart_pct"])
        assertEquals(a.finalCentralPercent, f["arrival_pct"])
        assertEquals(a.legs.size, f["legs"])
        f.keys.forEach { assertTrue(it, TelemetryPolicy.allowedKey(it)) }
        assertTrue(f.values.none { it is Map<*, *> || it is List<*> })
        assertEquals(false, f["legs_truncated"])
        assertTrue(EnergyTelemetryFields.MAX_LEGS >= a.legs.size)
    }
}

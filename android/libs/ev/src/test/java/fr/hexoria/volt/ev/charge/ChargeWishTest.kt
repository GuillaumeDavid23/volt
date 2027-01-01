package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargerSummary.PowerClass
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.ChargingStationProvider
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageFile
import fr.hexoria.volt.ev.nearest.ChargerChoice
import fr.hexoria.volt.ev.refuel.LocalTime
import fr.hexoria.volt.ev.trip.MealWish
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The kind of charge the driver wants, the plugs of the car, and the fast food and shops they like to charge by. */
class ChargeWishTest {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val route = (1..250).map { RouteSegment(1.0, 110.0) }

    private fun site(id: String, kw: Double, plug: Connector = Connector.CCS, lat: Double = 0.0) =
        ChargingStation(id, id, lat, 0.0, kw, setOf(plug), source = "test")

    private fun at(km: Double, station: ChargingStation) = StationOnRoute(station, km, 0.5)

    private fun planner(car: VehicleProfile = profile) = EVRoutePlanner(car, EnergyConsumptionEstimator(car))

    private fun plan(on: List<StationOnRoute>, prefs: PlannerPreferences, car: VehicleProfile = profile): ChargePlan =
        planner(car).plan(route, 80.0, on, prefs)

    private fun wanting(vararg powers: PowerClass) = PlannerPreferences.of(ChargeChoicePrefs(powers = powers.toSet()))

    private fun ChargePlan.ids() = stops.map { it.stationOnRoute.station.id }

    @Test
    fun theKindOfChargeWantedIsUsedWhenItMakesTheTrip() {
        val on = listOf(at(125.0, site("fast", 60.0)), at(130.0, site("ultra", 300.0)))
        assertEquals(listOf("ultra"), plan(on, PlannerPreferences()).ids())
        assertEquals(listOf("fast"), plan(on, wanting(PowerClass.FAST)).ids())
    }

    @Test
    fun anotherKindIsTakenAndSaidWhenTheTripNeedsIt() {
        val on = listOf(at(130.0, site("ultra", 300.0)))
        val prefs = wanting(PowerClass.FAST)
        val plan = plan(on, prefs)
        assertTrue(plan.feasible)
        val why = ChargeChoiceExplainer.explain(planner(), route, 80.0, on, prefs, plan)
        assertTrue(ChoiceReason.OtherPower(1) in why)
        val asked = wanting(PowerClass.ULTRA_FAST)
        val none = ChargeChoiceExplainer.explain(planner(), route, 80.0, on, asked, plan(on, asked))
        assertTrue(none.none { it is ChoiceReason.OtherPower })
    }

    @Test
    fun normalChargingIsPlannedOnlyWhenAskedFor() {
        val on = listOf(at(130.0, site("street", 22.0, Connector.TYPE2)))
        assertFalse(plan(on, PlannerPreferences()).feasible)
        val slow = plan(on, wanting(PowerClass.NORMAL))
        assertEquals(listOf("street"), slow.ids())
        assertTrue("the time is the one of the car's own charger", slow.chargeTimeS > 3600)
    }

    @Test
    fun aPlugTheCarHasNotIsNeverUsed() {
        val on = listOf(at(125.0, site("chademo", 60.0, Connector.CHADEMO)), at(130.0, site("ccs", 300.0)))
        assertEquals(listOf("ccs"), plan(on, PlannerPreferences()).ids())
        val leaf = profile.copy(connectors = setOf(Connector.CHADEMO, Connector.TYPE2))
        assertEquals(listOf("chademo"), plan(on, PlannerPreferences(), leaf).ids())
    }

    @Test
    fun aBrandDecidesBetweenCloseChargersNeverMore() {
        val food = ChargerFood.parse("shop\tG|50|0|Lidl|08:00-20:00".reader().buffered())
        val on = listOf(at(125.0, site("shop", 100.0)), at(130.0, site("bare", 100.0)))
        fun ids(brands: Set<String>, hour: Int, among: List<StationOnRoute> = on) = plan(
            among,
            PlannerPreferences(meal = MealWish(brands = brands), food = food).leavingAt(LocalTime(3, hour * 60)),
        ).ids()
        val usual = ids(emptySet(), 10)
        assertEquals(listOf("shop"), ids(setOf("Lidl", "KFC"), 10))
        assertEquals("closed in the evening", usual, ids(setOf("Lidl"), 21))
        assertEquals("unknown brand", usual, ids(setOf("KFC"), 10))
        val far = listOf(on[0].copy(detourKm = 30.0), on[1])
        assertEquals(listOf("bare"), ids(setOf("Lidl"), 10, far))
        // No meal was asked for: the stop is not made longer.
        assertTrue(
            plan(on, PlannerPreferences(meal = MealWish(brands = setOf("Lidl")), food = food)).stops.all {
                it.meal ==
                    null
            },
        )
    }

    @Test
    fun theNearestChargersFollowTheWishUnlessThereAreNone() {
        val near = site("slow", 7.0, Connector.TYPE2, lat = 45.01)
        val further = site("fast", 100.0, lat = 45.2)
        fun around(stations: List<ChargingStation>, powers: Set<PowerClass>): List<String> {
            val all = ChargingStationProvider { lat, _, km -> stations.filter { (it.lat - lat) * 111 <= km } }
            val car = ChargerChoice.Car(profile, 90.0, 0.16, powers = powers)
            return ChargerChoice.around(all, 45.0, 0.0, car, fastFirst = false).stations.map { it.id }
        }
        assertEquals(listOf("fast"), around(listOf(near, further), setOf(PowerClass.FAST)))
        assertEquals(listOf("slow"), around(listOf(near), setOf(PowerClass.FAST)))
    }

    @Test
    fun theWishIsKeptWithTheVehicle() {
        val car = GarageEntries.manualElectric("e", "Car", 46.0, 100.0)
            .copy(chargeChoice = ChargeChoicePrefs(powers = setOf(PowerClass.FAST, PowerClass.ULTRA_FAST)))
        val read = GarageFile.parse(GarageFile.toJson(Garage(listOf(car), car.id)))
        assertEquals(car.chargeChoice, read.vehicles.single().chargeChoice)
    }
}

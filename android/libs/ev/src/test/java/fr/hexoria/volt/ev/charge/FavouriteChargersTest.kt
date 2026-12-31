package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The driver's preferred chargers are used on every trip they suit, and never make one long or impossible. */
class FavouriteChargersTest {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val planner = EVRoutePlanner(profile, EnergyConsumptionEstimator(profile))
    private val route = (1..280).map { RouteSegment(1.0, 110.0) }

    private fun station(id: String, km: Double, kw: Double = 150.0, detour: Double = 1.0, hours: String? = null) =
        StationOnRoute(
            ChargingStation(id, id, 0.0, 0.0, kw, setOf(Connector.CCS), network = id, source = "test", hours = hours),
            km,
            detour,
        )

    private fun plan(
        stations: List<StationOnRoute>,
        vararg favourites: String,
        soc: Double = 75.0,
        prefs: PlannerPreferences = PlannerPreferences(),
        road: List<RouteSegment> = route,
    ): ChargePlan = planner.plan(
        road,
        soc,
        stations,
        prefs.copy(choice = prefs.choice.copy(favouriteStations = favourites.associateWith { it })),
    )

    private fun ChargePlan.ids() = stops.map { it.stationOnRoute.station.id }

    private val best = station("best", 130.0)

    @Test
    fun aPreferredChargerAFewMinutesSlowerIsChosen() {
        val both = listOf(best, station("mine", 135.0, kw = 80.0, detour = 3.0))
        assertEquals(listOf("best"), plan(both).ids())
        val plan = plan(both, "mine")
        assertEquals(listOf("mine"), plan.ids())
        assertEquals(plan.totalTimeS - plan(both).totalTimeS, plan.favouriteExtraS, 0.1)
        assertTrue("${plan.favouriteExtraS}", plan.favouriteExtraS in 1.0..FavouriteChargers.MAX_EXTRA_S)
        assertTrue(plan.favouritesLeft.isEmpty())
    }

    @Test
    fun tooLongADetourIsLeftAsideAndSaid() {
        val both = listOf(best, station("mine", 135.0, detour = 15.0))
        val plan = plan(both, "mine")
        assertEquals(listOf("best"), plan.ids())
        assertEquals(setOf("mine"), plan.favouritesLeft)
        assertEquals(0.0, plan.favouriteExtraS, 0.0)
        val prefs = ChargeChoicePrefs(favouriteStations = mapOf("mine" to "Aire du Test"))
        val said = ChargeChoiceExplainer.explain(plan, null, null, prefs)
        assertEquals(listOf(ChoiceReason.FavouriteLeft("Aire du Test")), said)
    }

    @Test
    fun itNeverAddsAStop() {
        // Too early on the way: stopping there would ask for a second charge.
        val both = listOf(station("mine", 20.0), best)
        val plan = plan(both, "mine")
        assertEquals(1, plan.stops.size)
        assertEquals(listOf("best"), plan.ids())
    }

    @Test
    fun aTripWithoutChargeStaysWithoutCharge() {
        val short = plan(listOf(station("mine", 30.0)), "mine", soc = 90.0, road = route.take(60))
        assertTrue(short.feasible)
        assertTrue(short.stops.isEmpty())
        assertTrue(short.favouritesLeft.isEmpty())
    }

    @Test
    fun aSlowIncompatibleOrBrokenOneChangesNothing() {
        val slow = station("mine", 131.0, kw = 22.0)
        val broken = station("mine", 131.0).let {
            it.copy(station = it.station.copy(availability = Availability.OUT_OF_SERVICE))
        }
        val otherPlug = station("mine", 131.0).let {
            it.copy(station = it.station.copy(connectors = setOf(Connector.CHADEMO)))
        }
        val otherSide = station("mine", 131.0).copy(farSide = true)
        for (mine in listOf(slow, broken, otherPlug, otherSide)) {
            assertEquals(plan(listOf(best, mine)).ids(), plan(listOf(best, mine), "mine").ids())
        }
        assertFalse(FavouriteChargers.usable(22.0))
        assertFalse(FavouriteChargers.usable(0.0))
        assertTrue(FavouriteChargers.usable(50.0))
    }

    @Test
    fun aClosedOneIsLeft() {
        val at = PlannerPreferences(departureWeekday = 1, departureMinuteOfDay = 21 * 60)
        val both = listOf(best, station("mine", 131.0, hours = "Mo-Su 08:00-19:00"))
        assertEquals(listOf("best"), plan(both, "mine", prefs = at).ids())
    }

    @Test
    fun whatTheDriverChoseForThisTripComesFirst() {
        val three = listOf(best, station("mine", 131.0, detour = 2.0), station("chosen", 133.0, detour = 2.0))
        val plan = plan(three, "mine", prefs = PlannerPreferences(pinnedStationIds = setOf("chosen")))
        assertEquals(listOf("chosen"), plan.ids())
    }

    @Test
    fun twoPreferredChargersAreBothUsedOnALongTrip() {
        val road = (1..480).map { RouteSegment(1.0, 110.0) }
        val all = listOf(130.0, 260.0, 390.0).flatMap { km ->
            listOf(station("best$km", km), station("mine$km", km + 1, kw = 100.0, detour = 1.5))
        }
        val plain = plan(all, road = road)
        assertTrue(plain.stops.size >= 2)
        val mine = all.map { it.station.id }.filter { it.startsWith("mine") }.toTypedArray()
        val plan = plan(all, *mine, road = road)
        assertTrue("${plan.ids()}", plan.ids().count { it.startsWith("mine") } >= 2)
        assertEquals(plain.stops.size, plan.stops.size)
        assertTrue(plan.totalTimeS - plain.totalTimeS <= FavouriteChargers.MAX_EXTRA_S)
    }

    @Test
    fun anUnknownIdChangesNothing() {
        assertEquals(plan(listOf(best)), plan(listOf(best), "gone").copy(metrics = plan(listOf(best)).metrics))
    }
}

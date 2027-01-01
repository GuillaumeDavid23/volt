package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.ChargeReplanner
import fr.hexoria.volt.ev.charge.ChargerFood
import fr.hexoria.volt.ev.charge.MealKind
import fr.hexoria.volt.ev.charge.Replan
import fr.hexoria.volt.ev.refuel.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MealBreakTest {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val estimator = EnergyConsumptionEstimator(profile)
    private val planner = EVRoutePlanner(profile, estimator)
    private val route = (1..300).map { RouteSegment(1.0, 110.0) }
    private val stations = (40..280 step 20).map { station("S$it", it.toDouble()) }

    private fun station(id: String, km: Double, detour: Double = 0.5) = StationOnRoute(
        ChargingStation(id, id, 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "test"),
        km,
        detour,
    )

    private fun food(vararg rows: String) =
        ChargerFood.parse(rows.joinToString("\n") { it.replace(' ', '\t').replace('_', ' ') }.reader().buffered())

    private fun prefs(food: ChargerFood, kind: MealKind = MealKind.FAST_FOOD, leave: Int = h(11)) =
        PlannerPreferences(meal = MealWish(setOf(kind)), food = food).leavingAt(LocalTime(3, leave))

    private fun plan(prefs: PlannerPreferences, on: List<StationOnRoute> = stations): ChargePlan =
        planner.plan(route, 90.0, on, prefs)

    private fun h(hour: Int, minute: Int = 0) = hour * 60 + minute
    private fun hours(n: Double) = n * 3600
    private fun ChargePlan.mealStop() = stops.singleOrNull { it.meal != null }

    @Test
    fun asksOnlyForTheMealsTheTripRunsOver() {
        assertEquals(listOf(Meal.LUNCH), MealBreak.meals(h(10), hours(4.0)))
        assertEquals(listOf(Meal.LUNCH, Meal.DINNER), MealBreak.meals(h(9), hours(12.0)))
        assertEquals(listOf(Meal.DINNER), MealBreak.meals(h(17), hours(5.0)))
        // Home before lunch; left after it; night.
        assertEquals(emptyList<Meal>(), MealBreak.meals(h(8), hours(4.5)))
        assertEquals(emptyList<Meal>(), MealBreak.meals(h(13), hours(4.0)))
        assertEquals(emptyList<Meal>(), MealBreak.meals(h(22), hours(8.0)))
    }

    @Test
    fun aTripOverMidnightReachesTheLunchOfTheNextDay() {
        assertEquals(listOf(Meal.LUNCH), MealBreak.meals(h(22), hours(16.0)))
    }

    @Test
    fun nothingChangesWithoutAWish() {
        val all = food(*stations.map { "${it.station.id} F|50|0|Burger|24/7" }.toTypedArray())
        val without = plan(prefs(all).copy(meal = MealWish()))
        assertTrue(without.stops.isNotEmpty())
        assertTrue(without.stops.none { it.meal != null })
        assertEquals(emptySet<Meal>(), without.missedMeals)
    }

    @Test
    fun thePlannedChargeIsTheMealWhenItCanBe() {
        val all = food(*stations.map { "${it.station.id} F|50|0|Burger|24/7" }.toTypedArray())
        val before = plan(prefs(all).copy(meal = MealWish()))
        val after = plan(prefs(all))
        assertEquals(
            before.stops.map {
                it.stationOnRoute.station.id
            },
            after.stops.map { it.stationOnRoute.station.id },
        )
        val stop = after.mealStop()!!
        assertTrue(stop.meal!!.open)
        assertEquals("Burger", stop.meal.place.name)
        assertTrue(stop.arrivalAt!!.minute in MealTimes().window(Meal.LUNCH))
    }

    @Test
    fun theTimeIsTheLongerOfTheTwoNeverTheirSum() {
        val all = food(*stations.map { "${it.station.id} R|50|0|Chez_Paul|24/7 G|50|0|Shop|24/7" }.toTypedArray())
        val before = plan(prefs(all).copy(meal = MealWish()))
        val charge = before.stops.single().chargeTimeS
        val restaurant = plan(prefs(all, MealKind.RESTAURANT))
        assertEquals(65 * 60.0, restaurant.mealStop()!!.chargeTimeS, 1.0)
        assertEquals(before.totalTimeS + 65 * 60 - charge, restaurant.totalTimeS, 1.0)
        assertEquals(maxOf(charge, 20 * 60.0), plan(prefs(all, MealKind.GROCERY)).mealStop()!!.chargeTimeS, 1.0)
    }

    @Test
    fun theChargeMovesToWhereThereIsFood() {
        val before = plan(prefs(food()).copy(meal = MealWish())).stops.single().stationOnRoute
        val other = stations.first { it.routeKm in 100.0..200.0 && it.station.id != before.station.id }
        val after = plan(prefs(food("${other.station.id} F|50|0|Burger|24/7")))
        assertEquals(other.station.id, after.mealStop()!!.stationOnRoute.station.id)
        assertTrue(after.feasible)
    }

    @Test
    fun aLongDetourIsRefusedAndSaid() {
        val far = station("FAR", 130.0, detour = 25.0)
        val plan = plan(prefs(food("FAR F|50|0|Burger|24/7")), stations + far)
        assertNull(plan.mealStop())
        assertEquals(setOf(Meal.LUNCH), plan.missedMeals)
    }

    @Test
    fun aPlaceKnownClosedIsNeverProposedAndAnUnknownOneIsSaid() {
        fun rows(hours: String) = food(*stations.map { "${it.station.id} R|50|0|Chez_Paul|$hours" }.toTypedArray())
        assertEquals(setOf(Meal.LUNCH), plan(prefs(rows("19:00-22:00"), MealKind.RESTAURANT)).missedMeals)
        assertFalse(plan(prefs(rows(""), MealKind.RESTAURANT)).mealStop()!!.meal!!.open)
    }

    @Test
    fun aTripWithoutAChargeGetsNone() {
        val all = food(*stations.map { "${it.station.id} F|50|0|Burger|24/7" }.toTypedArray())
        val short = planner.plan(
            route.take(60),
            90.0,
            stations.filter {
                it.routeKm < 60
            },
            prefs(all, leave = h(12, 40)),
        )
        assertTrue(short.stops.isEmpty())
    }

    @Test
    fun twoMealsTakeTwoCharges() {
        val road = (1..900).map { RouteSegment(1.0, 110.0) }
        val on = (40..880 step 20).map { station("S$it", it.toDouble()) }
        val all = food(*on.map { "${it.station.id} F|50|0|Burger|24/7" }.toTypedArray())
        val plan = planner.plan(road, 90.0, on, prefs(all, leave = h(11)))
        assertEquals(listOf(Meal.LUNCH, Meal.DINNER), plan.stops.mapNotNull { it.meal?.meal })
        assertEquals(emptySet<Meal>(), plan.missedMeals)
    }

    @Test
    fun theBuiltRouteKeepsTheMealAndItsTime() {
        val all = food(*stations.map { "${it.station.id} R|50|0|Chez_Paul|24/7" }.toTypedArray())
        val p = prefs(all, MealKind.RESTAURANT)
        val plan = plan(p)
        val km = plan.stops.map { it.stationOnRoute.routeKm }
        // Even full enough to do without, the stop is where the driver eats.
        val pruned = StopPruning.prune(route, km, plan.stops, 100.0, profile, estimator, p, { false })
        assertEquals(plan.stops.size, pruned.kept.size)
        assertEquals(65 * 60.0, pruned.check.legs.first { it.stop?.meal != null }.chargeTimeS, 1.0)
    }

    @Test
    fun aMealSurvivesTheReplanAfterAnEarlierCharge() {
        val stop = plan(
            prefs(
                food(
                    *stations.map {
                        "${it.station.id} R|50|0|Paul|24/7"
                    }.toTypedArray(),
                ),
                MealKind.RESTAURANT,
            ),
        )
            .mealStop()!!
        val usual = PlannerPreferences()
        val trip = ChargeReplanner.Trip(
            route,
            10.0,
            85.0,
            stations,
            listOf(stop.stationOnRoute),
            emptySet(),
            usual,
            usual,
            meals = mapOf(stop.stationOnRoute.station.id to stop.meal!!),
        )
        val result = ChargeReplanner(planner).replan(trip) as Replan.OnTrack
        assertEquals(65 * 60.0, result.stops.single().chargeTimeS, 1.0)
        assertEquals(65 * 60.0, ChargeReplanner.kept(trip, profile, estimator).stops.single().chargeTimeS, 1.0)
    }

    @Test
    fun aResumedTripFindsItsMealAgain() {
        val p = prefs(food(*stations.map { "${it.station.id} F|50|0|Burger|24/7" }.toTypedArray()))
        val stops = plan(p).stops.map { it.copy(meal = null, chargeTimeS = 0.0) }
        val again = MealBreak.during(stops, route, p.leavingAt(LocalTime(3, h(12))))
        assertEquals(1, again.count { it.meal?.meal == Meal.LUNCH })
        assertEquals(stops, MealBreak.during(stops, route, p.copy(meal = MealWish())))
    }

    @Test
    fun theHoursOfTheDriverMoveTheQuestion() {
        assertEquals(emptyList<Meal>(), MealBreak.meals(h(13), hours(2.0)))
        assertEquals(listOf(Meal.LUNCH), MealBreak.meals(h(13), hours(2.0), MealTimes(lunch = h(13, 30))))
    }

    @Test
    fun theBrandComesFirstElseAnotherPlaceIsTaken() {
        val rows = stations.map { "${it.station.id} F|50|0|Burger|24/7" }.toMutableList()
        val base = plan(prefs(food(*rows.toTypedArray())))
        val used = base.mealStop()!!.stationOnRoute
        val other = stations.first { it.routeKm in 100.0..200.0 && it.station.id != used.station.id }
        rows += "${other.station.id} F|50|0|Burger|24/7 F|60|0|KFC|24/7"
        val p = prefs(food(*rows.toTypedArray()))
        val kfc = plan(p.copy(meal = p.meal.copy(brands = setOf("KFC")))).mealStop()!!
        assertEquals("KFC", kfc.meal!!.place.name)
        assertEquals(other.station.id, kfc.stationOnRoute.station.id)
        assertEquals("Burger", plan(p.copy(meal = p.meal.copy(brands = setOf("Quick")))).mealStop()!!.meal!!.place.name)
    }

    @Test
    fun aPauseWithoutAChargeIsOfferedAtTheRightTime() {
        val rows = stations.map { "${it.station.id} F|50|0|Burger|24/7" } + "S180 F|50|0|Quick|24/7"
        val p = prefs(food(*rows.toTypedArray()))
        val found = MealPauses.along(route, stations, emptyList(), p, Meal.LUNCH)
        assertEquals(3, found.size)
        assertTrue(found.all { it.at.minute in MealTimes().window(Meal.LUNCH) })
        // 165 km at 110 km/h from 11:00 is 12:30.
        assertEquals(160.0, found.first().routeKm, 10.0)
        val quick = MealPauses.along(
            route,
            stations,
            emptyList(),
            p.copy(meal = p.meal.copy(brands = setOf("Quick"))),
            Meal.LUNCH,
        )
        assertEquals("Quick", quick.first().stop.place.name)
        assertEquals("Burger", quick[1].stop.place.name)
        assertEquals(emptyList<MealPause>(), MealPauses.along(route, stations, emptyList(), p, Meal.DINNER))
    }

    @Test
    fun aPauseIsNeverFarOffTheRoad() {
        val far = listOf(station("FAR", 160.0, detour = 25.0))
        val p = prefs(food("FAR F|50|0|Burger|24/7"))
        assertEquals(emptyList<MealPause>(), MealPauses.along(route, far, emptyList(), p, Meal.LUNCH))
    }
}

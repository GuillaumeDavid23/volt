package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.toll.TollEstimate
import fr.hexoria.volt.ev.trip.EnergyStatus
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every trip of [SmartCorpus] with the cars, levels, weathers and gaps in the data a planner meets. No expected figure
 * here: rules that must hold whatever the trip (docs/volt/BENCHMARK_PLANIFICATEUR.md lists the configurations).
 */
class SmartCampaignTest {
    private class Case(val name: String, val work: (SmartCorpus.Trip) -> List<RouteFigures>)

    private fun electric(
        name: String,
        routes: (SmartCorpus.Trip) -> List<RoadChoice> = ::offered,
        study: () -> ElectricStudy,
    ) = Case(name) { trip ->
        val s = study()
        routes(trip).map { road ->
            s.study(road).also { checkEnergy("$name ${trip.id}", s, it) }.figures
        }
    }

    private fun fuel(name: String, routes: (SmartCorpus.Trip) -> List<RoadChoice> = ::offered, study: () -> FuelStudy) =
        Case(name) { trip -> study().let { s -> routes(trip).map { s.study(it).figures } } }

    private fun offered(trip: SmartCorpus.Trip) = trip.offered.map { it.road }

    private fun without(trip: SmartCorpus.Trip, toll: TollEstimate?, stations: Boolean = true) = trip.offered.map {
        val r = it.road
        RoadChoice(r.id, r.variant, r.segments, if (stations) r.stations else emptyList(), r.roads, toll ?: r.toll)
    }

    private val unknownToll = TollEstimate.Unknown(TollEstimate.NO_TARIFF)
    private val partialToll = TollEstimate.Partial(3.0, listOf("somewhere"))
    private val offPeak = SmartCars.HOME.copy(
        homeEurPerKwh = Sourced.manual(0.21),
        homeOffPeakEurPerKwh = Sourced.manual(0.15),
        offPeakShare = 1.0,
    )

    private val cases = listOf(
        electric("e-208 80 %") { SmartCars.electricStudy(SmartCars.E208, 80.0) },
        electric("e-208 20 %") { SmartCars.electricStudy(SmartCars.E208, 20.0) },
        electric("e-208 worn, 100 %") { SmartCars.electricStudy(SmartCars.E208, 100.0, healthPercent = 75.0) },
        electric("e-208 -5 °C") { SmartCars.electricStudy(SmartCars.E208, 80.0, Sky.FREEZING) },
        electric("Kona wind") { SmartCars.electricStudy(SmartCars.KONA, 70.0, Sky.WINDY) },
        electric("Megane rain") { SmartCars.electricStudy(SmartCars.MEGANE, 90.0, Sky.WET) },
        electric("Ioniq 5 35 °C") { SmartCars.electricStudy(SmartCars.IONIQ, 60.0, Sky.HOT) },
        electric("Model 3 100 %") { SmartCars.electricStudy(SmartCars.MODEL_3, 100.0) },
        electric("Spring 90 %") { SmartCars.electricStudy(SmartCars.SPRING, 90.0) },
        electric("off-peak at home") { SmartCars.electricStudy(SmartCars.E208, 80.0, tariffs = offPeak) },
        electric("no price at all") { SmartCars.electricStudy(SmartCars.E208, 80.0, tariffs = EnergyTariffs()) },
        electric("toll without price", { without(it, unknownToll) }) { SmartCars.electricStudy(SmartCars.E208, 80.0) },
        electric("toll partly known", { without(it, partialToll) }) { SmartCars.electricStudy(SmartCars.E208, 80.0) },
        electric("no charger", { without(it, null, false) }) { SmartCars.electricStudy(SmartCars.E208, 80.0) },
        electric("reserve 30 %") {
            SmartCars.electricStudy(SmartCars.E208, 80.0, prefs = PlannerPreferences(arrivalMinSocPercent = 30.0))
        },
        fuel("petrol") { SmartCars.fuelStudy(SmartCars.PETROL) },
        fuel("diesel -5 °C") { SmartCars.fuelStudy(SmartCars.DIESEL, Sky.FREEZING) },
        fuel("hybrid") { SmartCars.fuelStudy(SmartCars.HYBRID) },
        fuel("plug-in 80 %") { SmartCars.fuelStudy(SmartCars.PLUG_IN, percent = 80.0) },
        fuel("petrol, no price") { SmartCars.fuelStudy(SmartCars.PETROL.copy(tariffs = EnergyTariffs())) },
    )

    @Test
    fun theRulesHoldForEveryTripAndCar() {
        var configurations = 0
        for (trip in SmartCorpus.trips) {
            for (case in cases) {
                val routes = case.work(trip)
                configurations++
                for (style in TripStyle.entries) check("${trip.id}, ${case.name}, $style", style, routes)
                limits("${trip.id}, ${case.name}", routes)
            }
        }
        assertTrue("$configurations configurations", configurations >= 100)
    }

    private fun check(name: String, style: TripStyle, routes: List<RouteFigures>) {
        val advice = TripAdvisor(style).advise(routes, routes.first().id)
        val usable = routes.filter { it.feasible }
        assertEquals("$name: advice when a route is possible", usable.isNotEmpty(), advice.recommended != null)
        assertTrue(name, advice.cards.size <= TripAdvisor.MAX_CARDS)
        val shown = advice.cards + advice.others
        assertEquals(name, shown.size, shown.map { it.id }.toSet().size)
        for (p in shown) {
            // The very figures of the route of that id: never those of another one.
            assertTrue(name, routes.single { it.id == p.id } === p.route)
            assertTrue("$name: ${p.route.option.energy}", p.route.option.energy == EnergyStatus.WithinReserve)
            time("$name ${p.id}", p.route)
            headline("$name ${p.id}", p, routes)
        }
        val best = advice.recommended?.route ?: return
        val fastestS = usable.minOf { it.totalS }
        assertTrue("$name: too long", best.id == routes.first().id || best.totalS <= style.longestS(fastestS) + 1)
        if (usable.any { it.money.total is Money.Unknown }) {
            assertTrue(name, advice.cards.none { Role.CHEAPEST in it.roles && it.route.money.total is Money.Unknown })
        }
        if (style == TripStyle.ECONOMY && advice.costComplete) {
            val quick = TripAdvisor(TripStyle.FAST).advise(routes, routes.first().id).recommended!!.route
            assertTrue("$name: dearer than fast", eur(best) <= eur(quick) + 0.5)
        }
    }

    /** The time is the drive and each stop once: nothing the planner only weighs. */
    private fun time(name: String, r: RouteFigures) {
        assertEquals(name, r.option.driveS + r.option.stops.sumOf { it.charge.chargeTimeS }, r.totalS, 0.5)
    }

    private fun headline(name: String, p: Proposal, routes: List<RouteFigures>) {
        val other = routes.firstOrNull { it.id == p.against } ?: return
        val money = when (val h = p.headline) {
            is Headline.SavesMoney -> h.eur
            is Headline.SavesBoth -> h.eur
            else -> null
        }
        if (money != null) {
            assertTrue(name, money >= Saving.WORTH_TELLING_EUR)
            assertEquals(name, eur(other) - eur(p.route), money, 0.011)
        }
        val minutes = when (val h = p.headline) {
            is Headline.SavesTime -> h.minutes
            is Headline.SavesBoth -> h.minutes
            else -> return
        }
        assertEquals(name, (other.totalS - p.route.totalS) / 60, minutes.toDouble(), 0.51)
    }

    private fun limits(name: String, routes: List<RouteFigures>) {
        val asked = listOf(
            TripLimits(avoidTolls = true),
            TripLimits(maxExtraMin = 15),
            TripLimits(maxTollEur = 10.0),
            TripLimits(maxStops = 0),
            TripLimits(minArrivalPercent = 25.0),
        )
        val fastestS = routes.filter { it.feasible }.minOfOrNull { it.totalS } ?: return
        for (l in asked) {
            val advice = TripAdvisor(TripStyle.SMART, l).advise(routes, routes.first().id)
            if (advice.limitsKept) {
                advice.cards.forEach { assertTrue("$name $l", l.brokenBy(it.route, fastestS).isEmpty()) }
            } else {
                assertTrue("$name $l", advice.cards.all { it.broken.isNotEmpty() })
            }
        }
    }

    /** What goes in comes out: a charge gives no free energy, the money follows the first in, first out account. */
    private fun checkEnergy(name: String, study: ElectricStudy, s: StudiedPlan) {
        val cost = s.cost ?: return
        val capacity = study.vehicle.usableCapacityKwh
        val arrival = s.figures.option.arrivalSocPercent ?: return
        val stored = cost.bills.sumOf { it.stop.storedKwh }
        val left = study.startPercent / 100 * capacity + stored - cost.consumedKwh
        assertEquals("$name: energy", arrival / 100 * capacity, left, 0.02 * capacity)
        val road = study.estimator.routeKwh(study.segmentsOf(s))
        assertTrue("$name: ${cost.consumedKwh} kWh for a road of $road", cost.consumedKwh > road * 0.93)
        val used = cost.energyUsed as? Money.Known ?: return
        val paid = cost.paidOnTheWay as Money.Known
        val kept = cost.keptValue as Money.Known
        assertTrue("$name: ${used.eur} ${paid.eur} ${kept.eur}", used.eur >= paid.eur - kept.eur - 1e-6)
    }

    private fun ElectricStudy.segmentsOf(s: StudiedPlan) =
        SmartCorpus.trips.flatMap { it.routes }.first { it.road.id == s.figures.id && same(it, s) }.road.segments

    private fun same(r: SmartCorpus.Route, s: StudiedPlan) = r.road.roads === s.figures.roads

    private fun eur(r: RouteFigures) = (r.money.total as Money.Known).eur

    @Test
    fun aWeakerBatteryNeverGoesFurther() {
        for (trip in SmartCorpus.trips) {
            for (route in trip.offered) {
                val new = SmartCars.electricStudy(SmartCars.E208, 90.0).study(route.road)
                val worn = SmartCars.electricStudy(SmartCars.E208, 90.0, healthPercent = 70.0).study(route.road)
                assertTrue(trip.id, worn.figures.stopCount >= new.figures.stopCount || !worn.figures.feasible)
                if (new.plan.stops.isEmpty() && worn.plan.stops.isEmpty() && worn.plan.feasible) {
                    val gap = worn.figures.option.arrivalSocPercent!! - new.figures.option.arrivalSocPercent!!
                    assertTrue("${trip.id}: $gap", gap <= 0)
                }
            }
        }
    }

    @Test
    fun slowerOnTheMotorwayUsesLessAndTakesLonger() {
        var told = 0
        for (trip in SmartCorpus.trips) {
            val route = trip.offered.first()
            val study = SmartCars.electricStudy(SmartCars.E208, 80.0)
            val planned = study.study(route.road).figures
            val speeds =
                SpeedStudy { segments, eta -> study.study(route.road, segments = segments, etaS = eta).figures }
            val options = speeds.compare(
                route.road.segments,
                route.motorway,
                route.road.variant.facts.totalTimeS,
                planned,
            )
            assertTrue(trip.id, options.first().kmh == null)
            for (o in options.drop(1)) {
                assertTrue("${trip.id} ${o.kmh}", o.slowedKm <= (route.road.roads?.motorwayKm ?: 0.0) * 1.05 + 1)
                assertTrue("${trip.id} ${o.kmh}", o.figures.option.driveS >= planned.option.driveS - 600)
                val fewer = o.figures.consumedKwh!! <= planned.consumedKwh!! * 1.02
                assertTrue("${trip.id} ${o.kmh}: ${o.figures.consumedKwh} for ${planned.consumedKwh}", fewer)
                assertTrue(o.figures.id == planned.id)
            }
            if (SpeedStudy.advice(options) != null) told++
            // No motorway, or a map that does not say where: nothing is simulated.
            assertEquals(1, speeds.compare(route.road.segments, null, 0.0, planned).size)
        }
        assertTrue("$told", told in 1..SmartCorpus.trips.size)
    }

    @Test
    fun theWaysToChargeKeepTheReservesAndDoWhatTheySay() {
        val ways = HashMap<ChargeWay, Int>()
        for (trip in SmartCorpus.trips) {
            for (percent in listOf(40.0, 80.0)) {
                val road = trip.offered.first().road
                val study = SmartCars.electricStudy(SmartCars.E208, percent)
                val planned = study.study(road)
                val strategies = ChargeStrategies(study)
                val options = strategies.compare(road, planned)
                if (options.isNotEmpty()) {
                    var checks = 0
                    val cancelled = strategies.compare(road, planned) {
                        checks++
                        false
                    }
                    assertEquals(1, checks)
                    assertTrue(cancelled.isEmpty())
                }
                assertTrue(options.size <= ChargeStrategies.MAX_OPTIONS)
                if (planned.plan.stops.isEmpty()) assertTrue(trip.id, options.isEmpty())
                for (o in options) {
                    ways.merge(o.way, 1, Int::plus)
                    val name = "${trip.id} $percent ${o.way}"
                    checkEnergy(name, study, o.studied)
                    assertTrue(name, o.studied.figures.feasible)
                    val mine = o.studied.figures
                    val its = planned.figures
                    when (o.way) {
                        ChargeWay.FEWER_STOPS -> assertTrue(name, mine.stopCount < its.stopCount)
                        ChargeWay.QUICKEST -> assertTrue(name, mine.totalS < its.totalS)
                        ChargeWay.CHEAPEST -> assertTrue(name, eur(mine) < eur(its))
                        else -> assertTrue(name, abs(mine.totalS - its.totalS) < 3600)
                    }
                }
            }
        }
        assertTrue("$ways", ways.isNotEmpty())
        println("ways to charge: $ways")
    }

    @Test
    fun aColdNightCostsMoreThanAMildDay() {
        val road = SmartCorpus.trip("paris-lille").offered.first().road
        val study = SmartCars.electricStudy(SmartCars.E208, 80.0)
        val now = Sky.DEPART_MS
        val usual = study.study(road).figures
        // Freezing at the second time only.
        val cold = now + 2 * Sky.HOUR_MS
        val departures = DepartureStudy { at ->
            (if (at == cold) study.at(at, Sky(-15.0).environment().weather) else study.at(at)).study(road).figures
        }
        val (same, dearer) = departures.compare(usual, listOf(now, cold))!!
        assertFalse("${same.headline}", same.matters)
        assertTrue("${dearer.headline}", dearer.matters)
        assertTrue(dearer.figures.totalS > usual.totalS)
        assertEquals(null, departures.compare(usual, listOf(now)) { false })
    }

    @Test
    fun noDepartureIsComparedWithoutItsForecast() {
        val road = SmartCorpus.trip("paris-lille").offered.first().road
        assertEquals(emptyList<Long>(), DepartureStudy.times(0L, road.segments, 3600.0, null))
    }
}

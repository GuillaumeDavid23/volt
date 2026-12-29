package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.Geo
import fr.hexoria.volt.ev.GridStationIndex
import fr.hexoria.volt.ev.IrvePack
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.energy.EnergyEnvironment
import fr.hexoria.volt.ev.energy.EnergyFixtures
import fr.hexoria.volt.ev.energy.EnergyFixtures.E208
import fr.hexoria.volt.ev.routing.TollInfo
import java.io.File
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToLong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Royan 96 % regressed from 9 h 01 / 4 charges (candidate 1, legacy engine) to 10 h 14 / 5 charges (candidate 2,
 * energy-2.0). Cause: the plan counted the PRUDENT energy of each leg (central + one spread) AND kept the full
 * 10 / 15 % minimums on top. Now one mechanism: central energy, margin = max(minimum, floor + spread).
 *
 * SYNTHETIC motorway route (the shape of Rural start → Royan, 681 km, 118 km/h), real IRVE pack, December default
 * weather (no forecast). Figures on this corridor, printed by [winterRoyanAgainstTheLegacyEngine]:
 * legacy 4 stops 499 min; energy-2.0 stacked (candidate 2 code) 5 stops 543 min; energy-2.0 single 5 stops 512 min.
 * The remaining 13 min are the winter consumption (central 233 Wh/km against 218 for the legacy figure) and the
 * spread on 130-km legs (about 16 points instead of a flat 10): physical, not stacked.
 */
class RoyanPrudenceTest {
    private val waypoints = listOf(
        Triple(50.250, 2.040, 0.0),
        Triple(50.105, 1.853, 80.0),
        Triple(49.443, 1.099, 118.0),
        Triple(48.432, 0.092, 118.0),
        Triple(47.996, 0.199, 118.0),
        Triple(47.394, 0.684, 118.0),
        Triple(46.580, 0.340, 118.0),
        Triple(46.323, -0.465, 118.0),
        Triple(45.746, -0.633, 118.0),
        Triple(45.624, -1.029, 95.0),
    )

    private fun corridor(): RouteCorridor {
        val straight = waypoints.zipWithNext().sumOf { (a, b) -> Geo.distanceKm(a.first, a.second, b.first, b.second) }
        val scale = TOTAL_KM / straight
        var km = 0.0
        var s = 0.0
        return RouteCorridor(
            waypoints.mapIndexed { i, w ->
                if (i > 0) {
                    val p = waypoints[i - 1]
                    val legKm = Geo.distanceKm(p.first, p.second, w.first, w.second) * scale
                    km += legKm
                    s += legKm / w.third * S_PER_H
                }
                RoutePoint(w.first, w.second, km * M_PER_KM, s)
            },
        )
    }

    private fun candidates(corridor: RouteCorridor): List<StationOnRoute>? {
        val pack = File("../../app/src/main/assets/volt/irve_stations.pack").takeIf { it.exists() } ?: return null
        return corridor.stationsAlong(GridStationIndex(pack.inputStream().use { IrvePack.readGzip(it) }.stations))
    }

    private val winter = EnergyFixtures.physics(
        env = EnergyEnvironment(departureMs = DEC_17_0800_UTC, cabinCold = true),
    )

    private fun totalMin(plan: ChargePlan, check: PlanCheckResult) = (plan.driveTimeS + check.chargeTimeS) / 60

    @Test
    fun winterRoyanAgainstTheLegacyEngine() {
        val corridor = corridor()
        val candidates = candidates(corridor) ?: return
        val legacy = EnergyConsumptionEstimator(E208)
        val report = StringBuilder()
        val totals = HashMap<String, Pair<Int, Double>>()
        for ((name, estimator) in listOf("legacy" to legacy, "energy-2.0" to winter)) {
            val plan = EVRoutePlanner(E208, estimator).plan(corridor.segments, 96.0, candidates)
            assertTrue("$name: $plan", plan.feasible)
            val km = plan.stops.map { it.stationOnRoute.routeKm }
            val check = PlanCheck.run(corridor.segments, km, plan.stops, 96.0, E208, estimator)
            assertTrue(check.feasible && check.comfortable)
            totals[name] = plan.stops.size to totalMin(plan, check)
            report.append(
                String.format(Locale.ROOT, "%s: %d stops, %.0f min\n", name, plan.stops.size, totalMin(plan, check)),
            )
        }
        println(report)
        val (legacyStops, legacyMin) = totals.getValue("legacy")
        val (stops, min) = totals.getValue("energy-2.0")
        // Candidate 2 (stacked): 5 stops, 543 min on this corridor. One mechanism: at most one stop and 20 min more
        // than the legacy engine, which knows nothing of the cold.
        assertTrue("$totals", stops <= legacyStops + 1)
        assertTrue("$totals", min <= legacyMin + MAX_WINTER_EXTRA_MIN)
        assertTrue("$totals", min < STACKED_MIN)
    }

    private fun royanPlan(corridor: RouteCorridor, candidates: List<StationOnRoute>, penaltyS: Double): ChargePlan =
        EVRoutePlanner(E208, winter).plan(
            corridor.segments,
            96.0,
            candidates,
            PlannerPreferences(extraStopPenaltyS = penaltyS),
        ).also { assertTrue("$it", it.feasible) }

    /**
     * Guillaume, 18/12: keep the 5 stops for Alpha 4, but the perceived 20 min per stop must never add to the shown
     * arrival. The 20-min penalty still picks 5 stops; the plan's time is the sum of the real parts.
     */
    @Test
    fun theStopPenaltyKeepsFiveStopsAndStaysOutOfTheRealTime() {
        val corridor = corridor()
        val candidates = candidates(corridor) ?: return
        val prefs = PlannerPreferences()
        assertEquals(PENALTY_S, prefs.extraStopPenaltyS, 0.0)
        val plan = royanPlan(corridor, candidates, prefs.extraStopPenaltyS)
        assertEquals(5, plan.stops.size)
        // Real parts: the route's driving time, the detours, the curve and the plug-in time of each stop.
        val driving = corridor.segments.sumOf { it.lengthKm / it.speedKmh * S_PER_H }
        val detours = plan.stops.sumOf { it.stationOnRoute.detourKm / prefs.detourSpeedKmh * S_PER_H }
        val charging = plan.stops.sumOf { s ->
            val kw = min(s.stationOnRoute.station.maxPowerKw, ceil(E208.dcCurve.usefulStationKw)).toInt().toDouble()
            val curve = E208.dcCurve.chargeTimeS(s.arrivalSocPercent, s.departureSocPercent, E208.usableCapacityKwh, kw)
            assertEquals(curve + prefs.stopOverheadS, s.chargeTimeS, 1e-6)
            curve + prefs.stopOverheadS
        }
        assertEquals(driving + detours, plan.driveTimeS, 1e-6)
        assertEquals(driving + detours + charging, plan.totalTimeS, 1e-6)
        // The penalty lives in the objective only: 5 x 20 min, nothing else without tariffs or preferences.
        assertEquals(5 * PENALTY_S, plan.penaltyS, 1e-6)
        assertEquals(plan.totalTimeS + 5 * PENALTY_S, plan.objectiveS, 1e-6)
    }

    /** The sheet, the arrival and the guidance read the real time of the 5-stop plan, never its objective. */
    @Test
    fun theShownRoyanTimeIsTheRealOne() {
        val corridor = corridor()
        val candidates = candidates(corridor) ?: return
        val plan = royanPlan(corridor, candidates, PENALTY_S)
        val option = TripOption.estimate(TripOptionId(1, 0), true, plan, corridor.segments, Money.ZERO, TollInfo.None)
        assertEquals(plan.totalTimeS, option.totalS, 1e-6)
        val shown = option.times(0L)
        val parts = plan.driveTimeS.roundToLong() + plan.stops.sumOf { it.chargeTimeS.roundToLong() }
        assertEquals(parts, shown.totalSeconds)
        assertEquals(shown.totalSeconds * MS_PER_S, option.arrivalMs(0L))
        val km = plan.stops.map { it.stationOnRoute.routeKm }
        val check = PlanCheck.run(corridor.segments, km, plan.stops, 96.0, E208, winter)
        val checked = TripOption.checked(
            TripOptionId(1, 0),
            check,
            plan.driveTimeS,
            TOTAL_KM,
            Money.ZERO,
            TollInfo.None,
        )
        assertEquals(plan.driveTimeS + check.chargeTimeS, checked.totalS, 1e-6)
        assertTrue(checked.totalS < plan.objectiveS - 4 * PENALTY_S)

        // Without the penalty: one more stop, a little faster in real time; the 5-stop plan wins on the objective.
        val noPenalty = royanPlan(corridor, candidates, 0.0)
        assertEquals(6, noPenalty.stops.size)
        assertEquals(0.0, noPenalty.penaltyS, 0.0)
        assertTrue(noPenalty.totalTimeS < plan.totalTimeS)
        assertTrue(plan.objectiveS <= noPenalty.totalTimeS + noPenalty.stops.size * PENALTY_S)
        println(
            String.format(
                Locale.ROOT,
                "penalty 20 min: %d stops, real %.1f min (checked %.1f), objective %.1f min; " +
                    "penalty 0: %d stops, real %.1f min",
                plan.stops.size,
                plan.totalTimeS / 60,
                checked.totalS / 60,
                plan.objectiveS / 60,
                noPenalty.stops.size,
                noPenalty.totalTimeS / 60,
            ),
        )
    }

    @Test
    fun theMarginIsTheLargerOfTheMinimumAndTheSpreadNeverTheirSum() {
        val prefs = PlannerPreferences()
        // A short leg: spread 3 points, the usual 10 % minimum applies alone.
        assertEquals(10.0, prefs.reservePercent(prefs.stationMinSocPercent, 3.0), 0.0)
        // A long winter leg: spread 16 points, floor + spread = 21 %, not 10 + 16.
        assertEquals(21.0, prefs.reservePercent(prefs.stationMinSocPercent, 16.0), 1e-9)
        // A failed route check raises whichever applies.
        val raised = prefs.copy(stationMinSocPercent = 13.0, marginRaisePercent = 3.0)
        assertEquals(13.0, raised.reservePercent(raised.stationMinSocPercent, 3.0), 0.0)
        assertEquals(24.0, raised.reservePercent(raised.stationMinSocPercent, 16.0), 1e-9)
    }

    @Test
    fun theRouteCheckCountsTheCentralEnergyOnceWithTheSameMargin() {
        val road = (1..150).map { RouteSegment(1.0, 118.0, startS = it * 30.5) }
        val start = 96.0
        val check = PlanCheck.run(road, emptyList(), emptyList(), start, E208, winter)
        val central = road.sumOf { winter.segmentKwh(it) } / E208.usableCapacityKwh * 100
        val spread = road.sumOf { winter.planningMarginKwh(it) } / E208.usableCapacityKwh * 100
        assertEquals(start - central, check.arrivalSocPercent, 1e-6)
        val reserve = PlannerPreferences().reservePercent(PlannerPreferences().arrivalMinSocPercent, spread)
        assertEquals((reserve - check.arrivalSocPercent).coerceAtLeast(0.0), check.shortfallPercent, 1e-6)
        assertTrue(spread > 0)
    }

    private companion object {
        const val TOTAL_KM = 681.0
        const val S_PER_H = 3600.0
        const val M_PER_KM = 1000.0
        const val DEC_17_0800_UTC = 1_797_498_000_000L
        const val MAX_WINTER_EXTRA_MIN = 20.0
        const val STACKED_MIN = 543.0
        const val PENALTY_S = 20 * 60.0
        const val MS_PER_S = 1000L
    }
}

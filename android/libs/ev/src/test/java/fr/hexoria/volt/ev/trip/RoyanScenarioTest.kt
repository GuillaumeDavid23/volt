package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.Geo
import fr.hexoria.volt.ev.GridStationIndex
import fr.hexoria.volt.ev.IrvePack
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.VehicleProfile
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The trip of the first Alpha 3 road test (Rural start to Royan, e-208, 96 %), on the real bundled charger pack.
 *
 * The route is NOT the router's: it follows the motorways such a route takes (A16/A28, A28, A10, N150) through
 * hand-picked waypoints, with distances scaled to the 681 km the phone showed and motorway speeds. It reproduces
 * the shape of the problem, not the exact numbers of the phone, which come from the trace log of the app.
 */
class RoyanScenarioTest {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val estimator = EnergyConsumptionEstimator(profile)

    // (lat, lon, speed km/h on the way to this point)
    private val waypoints = listOf(
        Triple(50.250, 2.040, 0.0), // Rural start
        Triple(50.105, 1.853, 80.0), // Abbeville
        Triple(49.443, 1.099, 118.0), // Rouen (A28)
        Triple(48.432, 0.092, 118.0), // Alençon (A28)
        Triple(47.996, 0.199, 118.0), // Le Mans
        Triple(47.394, 0.684, 118.0), // Tours (A28)
        Triple(46.580, 0.340, 118.0), // Poitiers (A10)
        Triple(46.323, -0.465, 118.0), // Niort (A10)
        Triple(45.746, -0.633, 118.0), // Saintes (A10)
        Triple(45.624, -1.029, 95.0), // Royan (N150)
    )

    private fun corridor(): RouteCorridor {
        val straight = waypoints.zipWithNext().sumOf { (a, b) -> Geo.distanceKm(a.first, a.second, b.first, b.second) }
        val scale = TOTAL_KM / straight
        var km = 0.0
        var s = 0.0
        val points = waypoints.mapIndexed { i, w ->
            if (i > 0) {
                val p = waypoints[i - 1]
                val legKm = Geo.distanceKm(p.first, p.second, w.first, w.second) * scale
                km += legKm
                s += legKm / w.third * 3600
            }
            RoutePoint(w.first, w.second, km * 1000, s)
        }
        return RouteCorridor(points)
    }

    private fun stations(): GridStationIndex? {
        val pack = File("../../app/src/main/assets/volt/irve_stations.pack").takeIf { it.exists() } ?: return null
        return GridStationIndex(pack.inputStream().use { IrvePack.readGzip(it) }.stations)
    }

    @Test
    fun ruralStartToRoyanAt96Percent() {
        val index = stations() ?: return
        val corridor = corridor()
        val candidates = corridor.stationsAlong(index)
        val report = StringBuilder()
        for (soc in listOf(96.0, 20.0, 50.0, 100.0)) {
            val plan = EVRoutePlanner(profile, estimator).plan(corridor.segments, soc, candidates)
            report.append(String.format(Locale.ROOT, "\n=== départ %.0f %% : %s\n", soc, plan.metrics))
            assertTrue("start $soc: $plan", plan.feasible)
            val km = plan.stops.map { it.stationOnRoute.routeKm }
            val check = PlanCheck.run(corridor.segments, km, plan.stops, soc, profile, estimator)
            assertTrue(check.feasible)
            report.append(table(check))
            report.append(
                String.format(
                    Locale.ROOT,
                    "arrêts %d, conduite %.0f min, recharge %.0f min, total %.0f min, arrivée %.0f %%\n",
                    plan.stops.size,
                    plan.driveTimeS / 60,
                    check.chargeTimeS / 60,
                    (plan.driveTimeS + check.chargeTimeS) / 60,
                    check.arrivalSocPercent,
                ),
            )
        }
        System.getenv("VOLT_SCENARIO_OUT")?.let { File(it).writeText(report.toString()) }
        println(report)
    }

    @Test
    fun totalTimeIsDrivingPlusChargingEverywhere() {
        val index = stations() ?: return
        val corridor = corridor()
        val candidates = corridor.stationsAlong(index)
        for (soc in listOf(96.0, 50.0)) {
            val plan = EVRoutePlanner(profile, estimator).plan(corridor.segments, soc, candidates)
            val km = plan.stops.map { it.stationOnRoute.routeKm }
            val check = PlanCheck.run(corridor.segments, km, plan.stops, soc, profile, estimator)
            // Router time of the route through the stops: the corridor's own, as the phone would give it.
            val routerS = corridor.segments.sumOf { it.lengthKm / it.speedKmh * 3600 }
            val option = TripOption.checked(
                TripOptionId(1, 0),
                check,
                routerS,
                corridor.lengthKm,
                fr.hexoria.volt.ev.cost.Money.ZERO,
                fr.hexoria.volt.ev.routing.TollInfo.Unknown,
            )
            assertEquals(option.driveS + check.chargeTimeS, option.totalS, 1e-6)
            assertEquals(check.chargeTimeS, option.chargeS, 1e-6)
            val t = option.times(0L)
            assertEquals(t.driveSeconds + t.chargeSeconds, t.totalSeconds)
            assertEquals(t.totalSeconds * 1000, option.arrivalMs(0L))
            // Each stop is reached after the charges before it, before the destination.
            option.stops.zipWithNext().forEach { (a, b) -> assertTrue(b.driveFromStartS > a.driveFromStartS) }
            assertTrue(option.stops.last().driveFromStartS < option.totalS)
            // No stop of the plan, checked on its own route, is a null charge.
            assertTrue(check.legs.filter { it.stop != null }.all { it.chargesUsefully })
        }
    }

    @Test
    fun aPlanMadeOnALongerVariantKeepsNoNullStop() {
        val index = stations() ?: return
        val long = corridor()
        val plan = EVRoutePlanner(profile, estimator).plan(long.segments, 96.0, long.stationsAlong(index))
        // The route through the chargers is 10 % shorter than the one the plan was made on.
        val short = long.segments.map { it.copy(lengthKm = it.lengthKm * SHORTER) }
        val km = plan.stops.map { it.stationOnRoute.routeKm * SHORTER }
        val pruned = StopPruning.prune(short, km, plan.stops, 96.0, profile, estimator, PlannerPreferences(), { false })
        assertTrue(pruned.check.feasible)
        assertTrue(pruned.check.legs.filter { it.stop != null }.all { it.chargesUsefully })
        assertTrue(pruned.kept.size <= plan.stops.size)
    }

    private fun table(check: PlanCheckResult): String = buildString {
        append("| Portion | km | kWh | kWh/100 | SoC départ | SoC arrivée ")
        append("| Recharge jusqu'à | Durée | Borne | kW | Détour |\n")
        append("|---|---|---|---|---|---|---|---|---|---|---|\n")
        check.legs.forEachIndexed { i, l ->
            val st = l.stop?.stationOnRoute
            append(
                String.format(
                    Locale.ROOT,
                    "| %d | %.0f → %.0f | %.1f | %.1f | %.0f %% | %.0f %% | %s | %s | %s | %s | %s |\n",
                    i + 1,
                    l.startKm,
                    l.endKm,
                    l.kwh,
                    l.kwh / l.km * 100,
                    l.socStart,
                    l.socArrival,
                    l.chargeTo?.let { String.format(Locale.ROOT, "%.0f %%", it) } ?: "—",
                    if (l.chargeTimeS > 0) String.format(Locale.ROOT, "%.0f min", l.chargeTimeS / 60) else "—",
                    st?.station?.name?.take(40) ?: "destination",
                    st?.station?.maxPowerKw?.let { String.format(Locale.ROOT, "%.0f", it) } ?: "—",
                    st?.detourKm?.let { String.format(Locale.ROOT, "%.1f km", it) } ?: "—",
                ),
            )
        }
    }

    private companion object {
        const val TOTAL_KM = 681.0
        const val SHORTER = 0.9
    }
}

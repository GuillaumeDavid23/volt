package fr.hexoria.volt.app.smart

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import fr.hexoria.volt.app.VoltChargeAvailability
import fr.hexoria.volt.app.VoltChargeTariffs
import fr.hexoria.volt.app.VoltDeparture
import fr.hexoria.volt.app.VoltFuel
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltRouteAlternatives
import fr.hexoria.volt.app.VoltRouteCharging
import fr.hexoria.volt.app.VoltStationAccess
import fr.hexoria.volt.app.VoltTolls
import fr.hexoria.volt.app.VoltTripPrep
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.StationAccess
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.TariffDefaults
import fr.hexoria.volt.ev.smart.ChargeOption
import fr.hexoria.volt.ev.smart.ChargeStrategies
import fr.hexoria.volt.ev.smart.DepartureOption
import fr.hexoria.volt.ev.smart.DepartureStudy
import fr.hexoria.volt.ev.smart.ElectricStudy
import fr.hexoria.volt.ev.smart.RoadChoice
import fr.hexoria.volt.ev.smart.RouteFigures
import fr.hexoria.volt.ev.smart.SpeedOption
import fr.hexoria.volt.ev.smart.SpeedStudy
import fr.hexoria.volt.ev.smart.TripMoney
import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.TripOption
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * What else could be done with the route shown: other ways to charge, another speed on the motorway. Worked out once
 * the trip is ready, on a thread of its own, so that neither the route nor a new plan ever waits for it; a request
 * that is no longer the current one stops at its next step and its answer is dropped.
 */
object VoltSmartStudies {
    private const val TAG = "VoltSmart"

    /**
     * @param planned the plan shown, estimated the way the others are: the differences compare like with like.
     */
    class Found(
        val planned: RouteFigures?,
        val charges: List<ChargeOption> = emptyList(),
        val speeds: List<SpeedOption> = emptyList(),
        val departures: List<DepartureOption> = emptyList(),
    )

    /** In the background for the system too: the screen and the router come first. */
    private val worker = Executors.newSingleThreadExecutor { work ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            work.run()
        }, "volt-smart")
    }
    private val main = Handler(Looper.getMainLooper())
    private val latest = AtomicInteger()
    private var asked: Any? = null
    private var found: Pair<Any, Found>? = null

    /** The studies of the electric trip shown, null until they are there (the listeners are then told). */
    fun electric(context: Context): Found? {
        val ready = VoltTripPrep.prep.state as? PrepState.Ready ?: return null
        val shown = VoltTripPrep.options.active?.takeIf { it.checked } ?: return null
        val plan = ready.plan ?: return null
        found?.let { (key, value) -> if (key === plan) return value }
        if (asked !== plan) {
            asked = plan
            work(context, ready.generation, plan, shown)
        }
        return null
    }

    private fun work(context: Context, generation: Int, plan: ChargePlan, shown: TripOption) {
        val request = latest.incrementAndGet()
        val variant = VoltRouteAlternatives.variant(shown) ?: return
        val corridor = VoltRouteAlternatives.corridor(shown) ?: return
        val soc = (VoltTripPrep.batteryInput(VoltTripPrep.finishKey()) as? BatteryInput.Use)?.socPercent ?: return
        val study = ElectricStudy(
            VoltTripPrep.profileOfPlan(),
            VoltVehicle.planningEstimator(),
            soc,
            VoltChargeTariffs.plannerPrefs(context, VoltTripPrep.prep.prefs),
            TariffDefaults.filled(VoltGarage.selected(context)?.tariffs ?: EnergyTariffs()),
        )
        val left = VoltTripPrep.excluded.toSet()
        val guessed = VoltRouteCharging.stationsAlong(corridor)
        val access = VoltStationAccess.ask(guessed)
        val toll = VoltTolls.of(context, shown)
        val roads = VoltRouteAlternatives.roads(shown)
        val profile = VoltRouteAlternatives.profile(shown)
        val kinds = VoltRouteAlternatives.kinds(shown)
        val departMs = VoltDeparture.atMs()
        worker.execute {
            val t0 = System.nanoTime()
            val used = plan.stops.map { it.stationOnRoute.station.id }.toSet()
            val stations = VoltChargeAvailability.mark(
                StationAccess.reachable(VoltStationAccess.applied(guessed, access), used)
                    .filterNot { it.station.id in left },
            )
            val road = RoadChoice(shown.id, variant, corridor.segments, stations, roads, toll)
            // The very chargers of the plan, estimated as the other ways are.
            val planned = study.study(road, stations = stations.filter { it.station.id in used })
            if (!planned.figures.feasible || latest.get() != request) return@execute
            val charges = ChargeStrategies(study).compare(road, planned)
            if (latest.get() != request) return@execute
            val eta = variant.facts.totalTimeS
            val motorway = SpeedStudy.motorwayOf(corridor.segments, profile, kinds)
            val speeds = SpeedStudy { segments, s -> study.study(road, segments = segments, etaS = s).figures }
                .compare(corridor.segments, motorway, eta, planned.figures)
            Log.i(TAG, "studies in ${(System.nanoTime() - t0) / NS_PER_MS} ms: ${charges.map { it.way }}")
            fun publish(value: Found) = main.post {
                if (latest.get() != request || !VoltTripPrep.stillAsked(generation)) return@post
                found = plan to value
                VoltTripPrep.notifyChanged()
            }
            publish(Found(planned.figures, charges, speeds))
            // Last: the longest one, and the least often useful.
            val weather = study.estimator.environment.weather
            val times = DepartureStudy.times(departMs, corridor.segments, planned.figures.totalS, weather)
            val departures = DepartureStudy { study.at(it, weather, VoltChargeTariffs.clock(it)).study(road).figures }
                .compare(study.study(road).figures, times) { latest.get() == request }
            Log.i(TAG, "studies and departures in ${(System.nanoTime() - t0) / NS_PER_MS} ms")
            if (!departures.isNullOrEmpty()) publish(Found(planned.figures, charges, speeds, departures))
        }
    }

    /** The speeds of a car that burns fuel: no plan to make, only its consumption again. */
    fun fuel(context: Context, shown: TripOption): Found? {
        val key = listOf(VoltGarage.selected(context), shown)
        found?.let { (k, value) -> if (k == key) return value }
        val variant = VoltRouteAlternatives.variant(shown) ?: return null
        val corridor = VoltRouteAlternatives.corridor(shown) ?: return null
        val motorway = SpeedStudy.motorwayOf(
            corridor.segments,
            VoltRouteAlternatives.profile(shown),
            VoltRouteAlternatives.kinds(shown),
        )
        val toll = RouteFigures.tollOf(shown)
        val usual = RouteFigures(shown, TripMoney(shown.energyCost, toll), VoltRouteAlternatives.roads(shown))
        val speeds = SpeedStudy { segments, s ->
            val cost = VoltFuel.outlook(context, segments)?.cost ?: shown.energyCost
            usual.copy(option = shown.copy(driveS = s, energyCost = cost), money = TripMoney(cost, toll))
        }.compare(corridor.segments, motorway, variant.facts.totalTimeS, usual)
        return Found(usual, speeds = speeds).also { found = key to it }
    }

    private const val NS_PER_MS = 1_000_000
}

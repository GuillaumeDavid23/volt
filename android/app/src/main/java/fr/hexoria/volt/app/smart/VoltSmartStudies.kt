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
import fr.hexoria.volt.app.VoltWeather
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.StationAccess
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.TariffDefaults
import fr.hexoria.volt.ev.energy.WeatherField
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
        /** The hours of the chargers and the battery counted in [departures]. */
        val charging: Boolean = true,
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

    /** The route whose forecast was asked for, for a car that burns fuel. */
    private var forecastFor: RouteCorridor? = null

    /** The studies of the electric trip shown, null until they are there (the listeners are then told). */
    fun electric(context: Context): Found? {
        val ready = VoltTripPrep.prep.state as? PrepState.Ready ?: return null
        val shown = VoltTripPrep.options.active?.takeIf { it.checked } ?: return null
        val plan = ready.plan ?: return null
        found?.let { (key, value) -> if (key === plan) return value }
        if (asked !== plan) {
            work(context, ready.generation, plan, shown)
        }
        return null
    }

    private fun work(context: Context, generation: Int, plan: ChargePlan, shown: TripOption) {
        val variant = VoltRouteAlternatives.variant(shown) ?: return
        val corridor = VoltRouteAlternatives.corridor(shown) ?: return
        val soc = (VoltTripPrep.batteryInput(VoltTripPrep.finishKey()) as? BatteryInput.Use)?.socPercent ?: return
        asked = plan
        val request = latest.incrementAndGet()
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
            if (latest.get() != request) return@execute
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
            val charges = ChargeStrategies(study).compare(road, planned) { latest.get() == request }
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
            val departures = later(study, road, planned.figures.totalS, departMs) { latest.get() == request }
            Log.i(TAG, "studies and departures in ${(System.nanoTime() - t0) / NS_PER_MS} ms")
            if (!departures.isNullOrEmpty()) publish(Found(planned.figures, charges, speeds, departures))
        }
    }

    /** [road] left later, null when no forecast tells of it or when [wanted] turns false: nothing is then planned. */
    private fun later(
        study: ElectricStudy,
        road: RoadChoice,
        totalS: Double,
        departMs: Long,
        wanted: () -> Boolean,
    ): List<DepartureOption>? {
        val weather = study.estimator.environment.weather
        val times = DepartureStudy.times(departMs, road.segments, totalS, weather)
        if (times.isEmpty() || !wanted()) return null
        return DepartureStudy { study.at(it, weather, VoltChargeTariffs.clock(it)).study(road).figures }
            .compare(study.study(road).figures, times, wanted)
    }

    /**
     * A car that burns fuel: no plan to make, only its consumption again, at other speeds at once and at other hours
     * on the worker. The forecast is asked for here, once per route, as an electric trip does for its plan.
     */
    fun fuel(context: Context, shown: TripOption): Found? {
        val weather = VoltVehicle.environment.weather
        val key = listOf(VoltGarage.selected(context), shown, weather, VoltDeparture.plannedMs)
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
        val burns = VoltGarage.selected(context)?.powertrain?.burnsFuel == true
        if (burns && forecastFor !== corridor) {
            forecastFor = corridor
            VoltWeather.refresh(context, corridor) { main.post { VoltTripPrep.notifyChanged() } }
        }
        val road = RoadChoice(shown.id, variant, corridor.segments, emptyList(), usual.roads, toll)
        fuelDepartures(context, road, key, Found(usual, speeds = speeds), weather)
        return found?.second
    }

    private fun fuelDepartures(context: Context, road: RoadChoice, key: Any, now: Found, weather: WeatherField?) {
        val request = latest.incrementAndGet()
        found = key to now
        val departMs = VoltDeparture.atMs()
        val times = DepartureStudy.times(departMs, road.segments, road.variant.facts.totalTimeS, weather)
        if (times.isEmpty()) return
        // The garage and the tank are read here, on the main thread.
        val cars = (times + departMs).associateWith { VoltFuel.study(context, it) ?: return }
        worker.execute {
            if (latest.get() != request) return@execute
            fun at(ms: Long) = cars.getValue(ms).study(road).figures
            val departures = DepartureStudy(::at).compare(at(departMs), times) { latest.get() == request }
            if (departures.isNullOrEmpty()) return@execute
            main.post {
                if (latest.get() != request) return@post
                found = key to Found(now.planned, speeds = now.speeds, departures = departures, charging = false)
                VoltTripPrep.notifyChanged()
            }
        }
    }

    private const val NS_PER_MS = 1_000_000
}

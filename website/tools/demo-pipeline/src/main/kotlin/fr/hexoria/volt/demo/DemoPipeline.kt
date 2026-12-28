package fr.hexoria.volt.demo

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.GridStationIndex
import fr.hexoria.volt.ev.IrvePack
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.charge.ChargePricing
import fr.hexoria.volt.ev.charge.ChargeTariffPack
import fr.hexoria.volt.ev.charge.ChargerFood
import fr.hexoria.volt.ev.charge.PriceOrigin
import fr.hexoria.volt.ev.charge.StationData
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.RouteCostQuote
import fr.hexoria.volt.ev.cost.RouteFacts
import fr.hexoria.volt.ev.cost.TariffDefaults
import fr.hexoria.volt.ev.cost.TripCostEngine
import fr.hexoria.volt.ev.energy.EnergyEngine
import fr.hexoria.volt.ev.energy.EnergyParamsCatalog
import fr.hexoria.volt.ev.energy.EnergyPrediction
import fr.hexoria.volt.ev.energy.RouteWeatherPlan
import fr.hexoria.volt.ev.energy.WeatherField
import fr.hexoria.volt.ev.energy.WeatherPoint
import fr.hexoria.volt.ev.garage.TollClass
import fr.hexoria.volt.ev.range.LearnedConsumption
import fr.hexoria.volt.ev.refuel.LocalTime
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.toll.TollEngine
import fr.hexoria.volt.ev.toll.TollEstimate
import fr.hexoria.volt.ev.toll.TollMatcher
import fr.hexoria.volt.ev.toll.TollTariffFile
import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.EnergyStatus
import fr.hexoria.volt.ev.trip.ExclusionRescue
import fr.hexoria.volt.ev.trip.FirstCharger
import fr.hexoria.volt.ev.trip.PlanCheck
import fr.hexoria.volt.ev.trip.PlanCheckResult
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.RoadDetours
import fr.hexoria.volt.ev.trip.StopPruning
import fr.hexoria.volt.ev.trip.TripKey
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptionId
import fr.hexoria.volt.ev.trip.TripPreparation
import fr.hexoria.volt.ev.trip.UnreachableStop
import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.io.File
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.zip.GZIPInputStream

/*
 * Website demo pipeline, energy and charging step. Replays, for every (scenario, route, vehicle, level, season), the
 * preparation cycle of android/app VoltTripPrep with the unchanged android/libs/ev classes: route without stops ->
 * EVRoutePlanner -> route through the chargers (real router, volt_routing_bench --export_tsv) -> road detours ->
 * StopPruning -> PlanCheck -> retries with raised margins (TripPreparation) -> TripOption and cost. Nothing here
 * computes energy, charge or cost itself: it only wires the engine as the app does and writes what it answers.
 *
 * Usage: run --args="<bench binary> <maps dir> <resources dir> <work dir> <assets dir> <out results.json> <trips.json>"
 * The trips (start, destinations, variants, levels) come from <trips.json>: trips.public.json for the website,
 * trips.internal.json for the internal regression set (never published).
 */

data class Scenario(
    val id: String,
    val fromLat: Double,
    val fromLon: Double,
    val toLat: Double,
    val toLon: Double,
    val variants: List<String> = listOf("motorway", "noMotorway"),
)

data class Season(val id: String, val tempC: Double, val departure: LocalDateTime)

data class Variant(val id: String, val avoid: String)

// noToll: RoutingOptions::Road::Toll, the app's "avoid tolls" setting. Only for the trips that list it.
val VARIANTS = listOf(Variant("motorway", "none"), Variant("noMotorway", "motorway"), Variant("noToll", "toll"))
val DEFAULT_VARIANTS = listOf("motorway", "noMotorway")
val VEHICLES = listOf(VehicleProfile.PEUGEOT_E208_2020, VehicleProfile.PEUGEOT_E208_2023, VehicleProfile.HYUNDAI_KONA_SX2_48)

/** Trips of one set, read from trips.<set>.json (see website/docs/DEMO_PIPELINE.md). */
class Trips(val scenarios: List<Scenario>, val socs: List<Int>)

fun readTrips(file: File): Trips {
    val root = MiniJson.parse(file.readText()) as Map<*, *>
    val origin = root["origin"] as Map<*, *>
    fun d(m: Map<*, *>, k: String) = (m[k] as Number).toDouble()
    val scenarios = (root["categories"] as List<*>).flatMap { c ->
        ((c as Map<*, *>)["trips"] as List<*>).map { t ->
            val trip = t as Map<*, *>
            Scenario(
                trip["id"] as String,
                d(origin, "lat"),
                d(origin, "lon"),
                d(trip, "lat"),
                d(trip, "lon"),
                (trip["variants"] as List<*>?)?.map { it as String } ?: DEFAULT_VARIANTS,
            )
        }
    }
    val socs = (root["socLevels"] as List<*>).map { (it as Number).toInt() }
    return Trips(scenarios, socs)
}
val PARIS: ZoneId = ZoneId.of("Europe/Paris")
val SEASONS = listOf(
    Season("summer", 28.0, LocalDateTime.of(2026, 7, 15, 9, 0)),
    Season("winter", 2.0, LocalDateTime.of(2026, 1, 15, 9, 0)),
)
const val DEPARTURE_MINUTE = 9 * 60

/** A route the router has not built yet: the driver collects them, builds them in one batch, and runs again. */
class NeedRoute(val key: RouteKey) : Exception()

data class RouteKey(val scenario: Scenario, val variant: Variant, val vias: List<Pair<Double, Double>>) {
    val fileId: String by lazy {
        if (vias.isEmpty()) {
            "${scenario.id}-${variant.id}"
        } else {
            val text = vias.joinToString(";") { String.format(Locale.ROOT, "%.6f %.6f", it.first, it.second) }
            val hash = MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") {
                String.format("%02x", it)
            }.take(12)
            "${scenario.id}-${variant.id}-via-$hash"
        }
    }
    val viaText: String get() = vias.joinToString(";") { String.format(Locale.ROOT, "%.6f %.6f", it.first, it.second) }
}

class BuiltRoute(
    val code: String,
    val flat: DoubleArray?,
    val distanceM: Double,
    val timeS: Double,
    val tollM: Double,
    /** Toll booths on the route in driving order, as Framework.nativeGetTollBoothsAlong names them. */
    val tollBooths: List<String>,
)

class Routes(private val dir: File) {
    val pending = LinkedHashSet<RouteKey>()
    private val cache = HashMap<String, BuiltRoute>()

    fun get(key: RouteKey): BuiltRoute {
        cache[key.fileId]?.let { return it }
        val f = File(dir, key.fileId + ".json")
        if (!f.exists()) throw NeedRoute(key)
        val root = MiniJson.parse(f.readText()) as Map<*, *>
        val code = root["code"] as String
        val summary = root["summary"] as Map<*, *>?
        val profile = root["profile"] as List<*>?
        val flat = profile?.let { pts ->
            DoubleArray(pts.size * 5) { i ->
                ((pts[i / 5] as List<*>)[i % 5] as Number?)?.toDouble() ?: Double.NaN
            }
        }
        val r = BuiltRoute(
            code,
            flat,
            (summary?.get("distance_m") as Number?)?.toDouble() ?: Double.NaN,
            (summary?.get("time_s") as Number?)?.toDouble() ?: Double.NaN,
            (summary?.get("toll_m") as Number?)?.toDouble() ?: Double.NaN,
            (root["toll_booths"] as List<*>?)?.map { it as String } ?: emptyList(),
        )
        cache[key.fileId] = r
        return r
    }
}

class Engine(assets: File) {
    val pack = File(assets, "irve_stations.pack").inputStream().use { IrvePack.readGzip(it) }
    val index = GridStationIndex(pack.stations)
    val packDate = IrvePack.sourceDate(pack.header)
    val tariffs = GZIPInputStream(File(assets, "charge_tariffs.tsv.gz").inputStream()).bufferedReader().use {
        ChargeTariffPack.parse(it)
    }

    /** VoltChargeTariffs.pricing for a garage entry without tariffs of its own. */
    val pricing = ChargePricing(
        tariffOf = { station, minute -> tariffs.tariff(station.id, minute) },
        fallback = EnergyTariffs(),
        prefs = ChargeChoicePrefs(),
        usualOf = { tariffs.usual(it.id, it.maxPowerKw) },
    )

    /** VoltMealBreak.food: the places to eat next to the chargers (no meal is asked for here: mealKinds stays empty). */
    val food = GZIPInputStream(File(assets, "charger_food.tsv.gz").inputStream()).bufferedReader().use {
        ChargerFood.parse(it)
    }
    val tollTables = TollTariffFile.parse(File(assets, TollTariffFile.FILE_NAME).readText())
}

/** Result of one combination, ready for demo.json. */
class Outcome(val fields: Map<String, Any?>)

/** One preparation of one trip, mirroring VoltTripPrep step by step (same calls, same order). */
class TripSim(
    private val engine: Engine,
    private val routes: Routes,
    private val scenario: Scenario,
    private val variant: Variant,
    private val profile: VehicleProfile,
    private val soc: Double,
    private val season: Season,
) {
    private val prep = TripPreparation()
    private var planCorridor: RouteCorridor? = null
    private var lastPlan: ChargePlan? = null
    private val excluded = LinkedHashSet<String>()
    private var currentStops: List<ChargeStop> = emptyList()
    private var currentRoute: BuiltRoute? = null
    private var currentCorridor: RouteCorridor? = null
    private var settled: Pair<TripOption, PlanCheckResult>? = null
    private var firstCharger: FirstCharger.Choice? = null
    private val log = ArrayList<String>()
    private var steps = 0

    private val departureMs = season.departure.atZone(PARIS).toInstant().toEpochMilli()

    // Toll tariffs: those in force when the data is generated (the app's System.currentTimeMillis() when no departure
    // is planned), not at the season's nominal date, which may predate the bundled grids.
    private val nowMs = System.currentTimeMillis()

    fun run(): Outcome {
        val base = routes.get(RouteKey(scenario, variant, emptyList()))
        if (base.flat == null) return unavailable("routeur : ${base.code}")
        val corridor = RouteCorridor.fromFlat(base.flat) ?: return unavailable("itinéraire vide")
        configureVehicle(corridor)
        currentRoute = base
        currentCorridor = corridor
        // VoltTripPrep.start
        val battery = BatteryInput.Use(soc, DataOrigin.MANUAL)
        val prefs = PlannerPreferences.of(ChargeChoicePrefs()) // VoltTripInputs.keyFor, nothing chosen by the driver
        val key = TripKey(
            start = TripKey.startPlace(scenario.fromLat, scenario.fromLon),
            finish = TripKey.place(scenario.toLat, scenario.toLon),
            userStops = emptyList(),
            vehicleId = profile.id,
            usableKwh = profile.usableCapacityKwh,
            socPercent = soc.toInt(),
            socOrigin = DataOrigin.MANUAL,
            routing = variant.avoid,
            variant = 0,
            prefs = prefs,
            stationsVersion = engine.packDate,
        )
        val gen = prep.request(key)
        planCorridor = corridor
        val vehicle = VoltVehicle.planningProfile(departureMs)
        val kwh = VoltVehicle.planningEstimator().routeKwh(corridor.segments)
        val reaches = soc - kwh / vehicle.usableCapacityKwh * 100 >= key.prefs.arrivalMinSocPercent
        prep.routeBuilt(gen, battery, reaches)
        if (!prep.stationsFor(gen, StationData.Available(engine.pack.stations.size, engine.packDate))) {
            return unavailable("liste des bornes indisponible")
        }
        plan(gen, corridor, prep.prefs)
        return finish()
    }

    private fun configureVehicle(corridor: RouteCorridor) {
        // VoltSetup.startLearning on a fresh garage entry: physics engine, nothing learned yet.
        VoltVehicle.useLegacyEnergyModel()
        VoltVehicle.use(null, profile)
        VoltVehicle.useEnergyModel(EnergyParamsCatalog.forProfile(profile), LearnedConsumption())
        VoltVehicle.setDeparture(departureMs)
        VoltVehicle.setWeather(fixedWeather(corridor))
    }

    /**
     * The season's fixed temperature as a forecast along the route (no wind, no rain): the app's own input path for
     * weather (VoltWeather -> WeatherField), one point per RouteWeatherPlan sample and hour of the trip.
     */
    private fun fixedWeather(corridor: RouteCorridor): WeatherField {
        val samples = RouteWeatherPlan.samples(corridor.segments, departureMs)
        val points = samples.flatMap { s ->
            (-2..WEATHER_HOURS).map { h ->
                WeatherPoint(s.lat, s.lon, departureMs + h * HOUR_MS, season.tempC, 0.0, Double.NaN, 0.0, departureMs)
            }
        }
        return WeatherField(points, departureMs)
    }

    private fun guard() {
        check(++steps < MAX_STEPS) { "Too many steps: $log" }
    }

    // VoltTripPrep.plan (synchronous here)
    private fun plan(gen: Int, corridor: RouteCorridor, prefs: PlannerPreferences) {
        guard()
        val vehicle = VoltVehicle.planningProfile(departureMs)
        val estimator = VoltVehicle.planningEstimator()
        val left = excluded.toSet()
        val along = corridor.stationsAlong(engine.index)
        // VoltChargeTariffs.plannerPrefs, then no pinned charger.
        val priced = prefs.copy(pricing = engine.pricing, food = engine.food)
            .leavingAt(LocalTime(season.departure.dayOfWeek.value, DEPARTURE_MINUTE))
            .copy(pinnedStationIds = emptySet())
        val all = along.filterNot { it.station.id in left }
        val stations = all // VoltChargeAvailability.mark: no live availability report is used for the demo
        val planner = EVRoutePlanner(vehicle, estimator)
        val first = planner.plan(corridor.segments, soc, stations, priced).takeIf { it.feasible || stations == all }
            ?: planner.plan(corridor.segments, soc, all, priced)
        // StationAccess (the router's answer on each charger, through JNI in the app) is not reproduced: every
        // charger along the route counts as reachable until the router refuses a route through it (onRouteFailed).
        val (plan, _) = ExclusionRescue.choose(first, left, prep.refused) { never ->
            planner.plan(corridor.segments, soc, along.filterNot { it.station.id in never }, priced)
        }
        log += "plan on ${corridor.lengthKm.toInt()} km: feasible=${plan.feasible} stops=${plan.stops.size}"
        // VoltTripInputs.firstCharger: without a plan, a fast charger near the departure the car can still reach.
        firstCharger = if (plan.feasible || corridor.lengthKm <= 0) {
            null
        } else {
            val kwhPerKm = VoltVehicle.planningEstimator().routeKwh(corridor.segments) / corridor.lengthKm
            FirstCharger.pick(
                engine.index.stationsNear(scenario.fromLat, scenario.fromLon, FirstCharger.SEARCH_RADIUS_KM)
                    .filterNot { it.id in prep.refused.alone },
                scenario.fromLat to scenario.fromLon,
                scenario.toLat to scenario.toLon,
                soc,
                VoltVehicle.planningProfile(departureMs),
                kwhPerKm,
            )
        }
        onPlanned(gen, plan)
    }

    // VoltTripPrep.onPlanned
    private fun onPlanned(gen: Int, plan: ChargePlan) {
        if (!prep.isCurrent(gen)) return
        lastPlan = plan
        val needsRoute = prep.planned(gen, plan)
        when {
            needsRoute -> apply(plan.stops)

            currentStops.isNotEmpty() -> {
                if (plan.feasible) prep.clearingStops(gen)
                apply(emptyList())
            }

            else -> if (plan.feasible) settleWithoutStops(gen)
        }
    }

    // VoltTripPrep.apply, then the router's answer (onRouteBuilt / onRouteFailed)
    private fun apply(stops: List<ChargeStop>) {
        guard()
        val vias = stops.map { it.stationOnRoute.station.lat to it.stationOnRoute.station.lon }
        val built = routes.get(RouteKey(scenario, variant, vias))
        currentStops = stops
        if (built.flat == null) {
            log += "route through ${stops.size} stops failed: ${built.code}"
            onRouteFailed()
            return
        }
        val corridor = RouteCorridor.fromFlat(built.flat)!!
        currentRoute = built
        currentCorridor = corridor
        onRouteBuilt(corridor, stops.isEmpty())
    }

    private var repairedFor: ChargePlan? = null

    // VoltTripPrep.onRouteFailed, VoltUnreachableStops.leaveOut (D4)
    private fun onRouteFailed() {
        val finalizing = prep.state as? PrepState.Finalizing ?: return
        val gen = finalizing.generation
        if (repairedFor !== finalizing.plan) {
            repairedFor = finalizing.plan
            apply(finalizing.plan.stops)
            return
        }
        val suspect = UnreachableStop.suspect(finalizing.plan.stops, prep.refused) { false }
        if (suspect != null && planCorridor != null && prep.leaveOutUnreachable(gen)) {
            excluded += finalizing.plan.stops[suspect].stationOnRoute.station.id
            log += "left out an unreachable charger"
            plan(gen, planCorridor!!, prep.prefs)
            return
        }
        prep.buildFailed(gen)
        apply(emptyList())
    }

    private fun onRouteBuilt(corridor: RouteCorridor, noStops: Boolean) {
        val gen = prep.state.generation
        // Also without stops, when the route check took the only one off, as in the app.
        if (prep.state is PrepState.Finalizing) {
            check(gen, corridor)
            return
        }
        if (noStops && prep.stopsCleared(gen)) {
            settleWithoutStops(gen)
            return
        }
        // start(corridor, false): the request is already settled on this route (Unreachable without stops).
        log += "route without stops rebuilt in state ${prep.state::class.simpleName}"
    }

    // VoltTripPrep.check
    private fun check(gen: Int, corridor: RouteCorridor) {
        guard()
        val plan = lastPlan ?: return
        val points = plan.stops.map { it.stationOnRoute.station.lat to it.stationOnRoute.station.lon }
        val placed = corridor.kmOfStops(points)
        if (placed != null && badDetours(gen, corridor, plan, placed)) return
        val km = placed ?: plan.stops.map { it.stationOnRoute.routeKm }.also { log += "stops not placed on the route" }
        val profileOfPlan = VoltVehicle.planningProfile(departureMs)
        val pruned = StopPruning.prune(
            corridor.segments,
            km,
            plan.stops,
            soc,
            profileOfPlan,
            VoltVehicle.planningEstimator(),
            prep.prefs,
            { false },
        )
        if (pruned.changed && prep.canPrune(gen)) {
            val lighter = StopPruning.planWithout(plan, pruned, prep.prefs)
            log += "pruned ${pruned.removed.size} useless stops"
            if (prep.pruned(gen, lighter)) {
                lastPlan = lighter
                apply(lighter.stops)
                return
            }
        }
        val result = PlanCheck.run(corridor.segments, km, plan.stops, soc, profileOfPlan, VoltVehicle.planningEstimator(), prep.prefs)
        val other = TripPreparation.onOtherRoad(planCorridor?.lengthKm, plan, corridor.lengthKm)
        if (prep.checked(gen, result, other)) {
            log += "route check short by ${result.shortfallPercent} points (other road: $other): planning again"
            if (other) planCorridor = corridor
            plan(gen, planCorridor ?: corridor, prep.prefs)
        } else {
            settle(result)
        }
    }

    // VoltTripPrep.badDetours
    private fun badDetours(gen: Int, corridor: RouteCorridor, plan: ChargePlan, placed: List<Double>): Boolean {
        val base = planCorridor ?: return false
        if (!prep.detourCheckAllowed(gen)) return false
        val detours = RoadDetours.perStop(plan.stops.map { it.stationOnRoute.routeKm }, placed, base.lengthKm, corridor.lengthKm)
        val bad = RoadDetours.excessive(detours, plan.stops.map { it.stationOnRoute.detourKm })
        if (bad.isEmpty()) return false
        prep.detourReplanned(gen)
        bad.forEach { excluded += plan.stops[it].stationOnRoute.station.id }
        log += "left out ${bad.size} chargers with a long road detour"
        prep.replanning(gen)
        plan(gen, base, prep.prefs)
        return true
    }

    // VoltTripPrep.settleWithoutStops
    private fun settleWithoutStops(gen: Int) {
        val corridor = currentCorridor ?: return
        val planned = planCorridor
        val check = PlanCheck.run(
            corridor.segments,
            emptyList(),
            emptyList(),
            soc,
            VoltVehicle.planningProfile(departureMs),
            VoltVehicle.planningEstimator(),
            prep.prefs,
        )
        val same = planned == null || TripPreparation.sameRoute(planned.lengthKm, corridor.lengthKm)
        if (prep.settledWithoutStops(gen, check, same)) {
            log += "route without stops planned again"
            planCorridor = corridor
            plan(gen, corridor, prep.prefs)
            return
        }
        if (prep.state is PrepState.Ready) settle(check)
    }

    // VoltTripPrep.settle
    private fun settle(check: PlanCheckResult) {
        val route = currentRoute ?: return
        val distM = route.distanceM
        val timeS = route.timeS
        val tollM = route.tollM
        val tolledKm = tollM.takeIf { it.isFinite() && it >= 0 }?.div(M_PER_KM)
        val facts = RouteFacts(distM / M_PER_KM, timeS, tolledKm)
        val profileOfPlan = VoltVehicle.planningProfile(departureMs)
        val tariffs = TariffDefaults.filled(EnergyTariffs())
        val stops = stopEnergies(check, profileOfPlan)
        val start = check.legs.first().socStart / 100 * profileOfPlan.usableCapacityKwh
        val energy = RouteCostQuote.electric(check.legs.sumOf { it.kwh }, start, stops, tariffs, facts).energy
        val toll = when {
            tolledKm == null -> TollInfo.Unknown
            tolledKm > 0 -> TollInfo.Tolled(tolledKm)
            else -> TollInfo.None
        }
        val option = TripOption.checked(TripOptionId(prep.state.generation, 0), check, timeS, facts.distanceKm, energy, toll, { false }, prep.configured)
        settled = option to check
    }

    private fun stopEnergies(check: PlanCheckResult, p: VehicleProfile): List<ChargeStopEnergy> = check.legs.mapNotNull { leg ->
        val stop = leg.stop ?: return@mapNotNull null
        engine.pricing.stop(stop.stationOnRoute.station, leg.chargedPoints / 100 * p.usableCapacityKwh, leg.chargeTimeS)
    }

    /**
     * VoltRouteCost.priceTolls / VoltTolls.estimate: no toll when the map has (almost) no tolled length, otherwise the
     * booths of the route matched to the bundled grids. Class 1 (a car under 2 m), tariffs valid at [nowMs].
     */
    private fun tollOf(route: BuiltRoute, tolledKm: Double?): Pair<TollEstimate, TollMatcher.Match?> {
        val byLength = RouteCostQuote.toll(tolledKm)
        if (byLength is TollEstimate.NoToll) return byLength to null
        val match = TollMatcher.match(route.tollBooths, engine.tollTables)
        return TollEngine(engine.tollTables).estimate(true, match, TollClass.CLASS_1, nowMs) to match
    }

    private fun unavailable(reason: String) = Outcome(base() + mapOf("status" to "unavailable", "reason" to reason))

    private fun base(): Map<String, Any?> = linkedMapOf(
        "scenario" to scenario.id,
        "route" to variant.id,
        "vehicle" to profile.id,
        "soc" to soc.toInt(),
        "season" to season.id,
    )

    private fun finish(): Outcome {
        val state = prep.state
        val done = settled
        if (state is PrepState.Unreachable || done == null) {
            val reason = when ((state as? PrepState.Unreachable)?.reason) {
                PrepState.Reason.NO_FEASIBLE_PLAN ->
                    "le planificateur ne trouve aucun plan de recharge qui atteint la destination depuis ce niveau " +
                        "avec les bornes du paquet IRVE embarqué (NO_FEASIBLE_PLAN)"
                PrepState.Reason.ROUTE_CHECK_FAILED ->
                    "le contrôle sur l'itinéraire réel passant par les bornes échoue après les nouvelles tentatives " +
                        "(ROUTE_CHECK_FAILED)"
                PrepState.Reason.ROUTE_FAILED -> "le routeur n'a pas construit l'itinéraire passant par les bornes (ROUTE_FAILED)"
                null -> "état final du moteur : ${state::class.simpleName}"
                else -> "état final du moteur : ${state::class.simpleName} ${(state as PrepState.Unreachable).reason}"
            }
            val suggestion = firstCharger?.let {
                linkedMapOf(
                    "name" to (ChargerNames.readable(it.station.name, it.station.network, it.station.town) ?: it.station.name),
                    "operator" to ChargerNames.operator(it.station.network),
                    "irveId" to it.station.id,
                    "lat" to it.station.lat,
                    "lon" to it.station.lon,
                    "powerKw" to it.station.maxPowerKw,
                    "roadKm" to it.roadKm,
                    "arrivePct" to it.arrivalSocPercent,
                )
            }
            return Outcome(
                base() + linkedMapOf(
                    "status" to "unavailable",
                    "reason" to reason,
                    "firstCharger" to suggestion,
                    "engineLog" to log,
                ),
            )
        }
        val (option, check) = done
        val profileOfPlan = VoltVehicle.planningProfile(departureMs)
        val corridor = currentCorridor!!
        val route = currentRoute!!
        val estimator = VoltVehicle.planningEstimator()
        val prediction = EnergyPrediction.of(estimator, corridor.segments, elevationKnown = corridor.segments.isNotEmpty())
        val tariffs = TariffDefaults.filled(EnergyTariffs())
        val stopEnergies = stopEnergies(check, profileOfPlan)
        val start = check.legs.first().socStart / 100 * profileOfPlan.usableCapacityKwh
        val trip = TripCostEngine.electric(start, check.legs.sumOf { it.kwh }, stopEnergies, tariffs)
        val tolledKm = route.tollM.takeIf { it.isFinite() && it >= 0 }?.div(M_PER_KM)
        val (toll, tollMatch) = tollOf(route, tolledKm)
        val cost = RouteCostQuote.electric(
            check.legs.sumOf { it.kwh },
            start,
            stopEnergies,
            tariffs,
            RouteFacts(route.distanceM / M_PER_KM, route.timeS, tolledKm),
        ).copy(toll = toll)
        val stopLegs = check.legs.filter { it.stop != null }
        val stops = option.stops.mapIndexed { i, ts ->
            val s = ts.charge.stationOnRoute.station
            val leg = stopLegs[i]
            val bill = trip.bills[i]
            val origin = engine.pricing.applied(s).origin
            linkedMapOf(
                "id" to s.id,
                "name" to (ChargerNames.readable(s.name, s.network, s.town) ?: s.name),
                "operator" to ChargerNames.operator(s.network),
                "lat" to s.lat,
                "lon" to s.lon,
                "routeKm" to leg.endKm,
                "detourKm" to ts.charge.stationOnRoute.detourKm,
                "powerKw" to s.maxPowerKw,
                "pointCount" to s.pointCount,
                "arrivePct" to ts.charge.arrivalSocPercent,
                "arrivePrudentPct" to leg.prudentArrival,
                "departPct" to ts.charge.departureSocPercent,
                "chargeS" to ts.charge.chargeTimeS,
                "storedKwh" to stopEnergies[i].storedKwh,
                "driveFromStartS" to ts.driveFromStartS,
                "costEur" to (bill.paid as? Money.Known)?.eur,
                // Where the price comes from (ChargePricing.applied), as the app tells a published price from the others.
                "costSource" to when {
                    bill.paid !is Money.Known -> "inconnu"
                    origin == PriceOrigin.STATION -> "QualiCharge, tarif à l'acte publié pour ce point (heure la moins chère)"
                    origin == PriceOrigin.DECLARED -> "prix déclaré dans la fiche IRVE de la station (non daté)"
                    origin == PriceOrigin.OPERATOR -> "prix habituel de l'opérateur (aucun tarif publié pour ce point)"
                    else -> "prix indicatif VoltNav " +
                        (if (stopEnergies[i].kind == ChargerKind.DC) "DC" else "AC") + " (aucun tarif publié pour ce point)"
                },
            )
        }
        val contributions = prediction?.contributions?.asMap()
        val legs = check.legs.map {
            linkedMapOf(
                "startKm" to it.startKm,
                "endKm" to it.endKm,
                "kwh" to it.kwh,
                "socStart" to it.socStart,
                "socArrival" to it.socArrival,
                "prudentArrival" to it.prudentArrival,
                "chargeTo" to it.chargeTo,
            )
        }
        val fields = base() + linkedMapOf(
            "status" to "ok",
            "energyStatus" to when (val e = option.energy) {
                is EnergyStatus.BelowReserve -> linkedMapOf(
                    "kind" to "belowReserve",
                    "arrivalPct" to e.arrivalPercent,
                    "reservePct" to e.reservePercent,
                    "atCharger" to e.atCharger,
                )
                EnergyStatus.WithinReserve -> linkedMapOf("kind" to "withinReserve")
                EnergyStatus.Unreachable -> linkedMapOf("kind" to "unreachable")
                EnergyStatus.NotKept -> linkedMapOf("kind" to "notKept")
            },
            "distanceKm" to option.distanceKm,
            "driveS" to option.driveS,
            "chargeS" to option.chargeS,
            "totalS" to option.totalS,
            "energyKwh" to check.legs.sumOf { it.kwh },
            "arrivalPct" to check.arrivalSocPercent,
            "arrivalPrudentPct" to check.legs.last().prudentArrival,
            "tollKm" to route.tollM / M_PER_KM,
            "stops" to stops,
            "legs" to legs,
            // A short top-up just before arriving that the planner skipped (default) or kept: the two outcomes the app
            // offers the driver (EVRoutePlanner.TopUpChoice). Kept in results.json for the comparison, not published.
            "topUp" to lastPlan?.topUp?.let {
                linkedMapOf(
                    "stationId" to it.stop.stationOnRoute.station.id,
                    "kmBeforeArrival" to it.kmBeforeArrival,
                    "extraS" to it.extraS,
                    "arrivalWithPercent" to it.arrivalWithPercent,
                    "arrivalWithoutPercent" to it.arrivalWithoutPercent,
                    "kept" to it.kept,
                )
            },
            "costEur" to linkedMapOf(
                "energyUsed" to (option.energyCost as? Money.Known)?.eur,
                "energyUsedMissing" to (option.energyCost as? Money.Unknown)?.missing?.toList(),
                "paidOnTheWay" to (trip.paidOnTheWay as? Money.Known)?.eur,
                // Only what the engine prices: null while the toll is unknown or partly priced (never a lower bound).
                "tolls" to (toll.money as? Money.Known)?.eur,
                "total" to (cost.total as? Money.Known)?.eur,
            ),
            "toll" to linkedMapOf(
                "kind" to when (toll) {
                    is TollEstimate.NoToll -> "none"
                    is TollEstimate.Priced -> "priced"
                    is TollEstimate.Partial -> "partial"
                    is TollEstimate.Unknown -> "unknown"
                },
                "reason" to (toll as? TollEstimate.Unknown)?.reason,
                "tables" to (toll as? TollEstimate.Priced)?.tables,
                "booths" to route.tollBooths,
                "unmatched" to tollMatch?.unmatched,
            ),
            "prediction" to prediction?.let {
                linkedMapOf(
                    "engineVersion" to it.engineVersion,
                    "centralKwh" to it.centralKwh,
                    "prudentKwh" to it.prudentKwh,
                    "uncertaintyShare" to it.uncertaintyShare,
                    "paramsOrigin" to it.paramsOrigin.name,
                    "paramSources" to it.paramSources,
                    "weather" to it.weatherKm.mapKeys { k -> k.key.name },
                    "fallbacks" to it.fallbacks,
                    "contributionsWh" to contributions,
                )
            },
            "engineLog" to log,
        )
        return Outcome(fields)
    }

    private companion object {
        const val M_PER_KM = 1000.0
        const val HOUR_MS = 3_600_000L
        const val WEATHER_HOURS = 40
        const val MAX_STEPS = 60
    }
}

/** Builds [keys] with DEMO_JOBS bench processes side by side (default 1); each route is still built alone. */
fun runBench(bench: String, maps: String, res: String, work: File, keys: Collection<RouteKey>, out: File) {
    val jobs = (System.getenv("DEMO_JOBS")?.toIntOrNull() ?: 1).coerceIn(1, keys.size.coerceAtLeast(1))
    val threads = keys.withIndex().groupBy({ it.index % jobs }, { it.value }).values.map { part ->
        Thread { runBenchBatch(bench, maps, res, work, part, out) }.apply { start() }
    }
    threads.forEach { it.join() }
    check(keys.all { File(out, it.fileId + ".json").exists() }) { "Bench failed, see the batch logs in $work" }
}

private fun runBenchBatch(bench: String, maps: String, res: String, work: File, keys: Collection<RouteKey>, out: File) {
    val tsv = File(work, "batch-${System.nanoTime()}-${Thread.currentThread().id}.tsv")
    tsv.writeText(
        keys.joinToString("") {
            String.format(
                Locale.ROOT,
                "%s\t%.6f\t%.6f\t%.6f\t%.6f\t%s\t%s\n",
                it.fileId,
                it.scenario.fromLat,
                it.scenario.fromLon,
                it.scenario.toLat,
                it.scenario.toLon,
                it.variant.avoid,
                it.viaText,
            )
        },
    )
    System.err.println("Routing ${keys.size} routes (${tsv.name})")
    val p = ProcessBuilder(
        bench,
        "--data_path=$maps",
        "--resources_path=$res",
        "--profile=fast",
        "--export_tsv=${tsv.absolutePath}",
        "--export_dir=${out.absolutePath}",
    ).redirectErrorStream(true).redirectOutput(File(work, tsv.name + ".log")).start()
    if (p.waitFor() != 0) System.err.println("Bench failed, see ${tsv.name}.log")
}

fun main(args: Array<String>) {
    require(args.size == 7) { "bench maps res work assets out trips.json" }
    val trips = readTrips(File(args[6]))
    val (bench, maps, res) = Triple(args[0], args[1], args[2])
    val work = File(args[3]).apply { mkdirs() }
    val routesDir = File(work, "routes").apply { mkdirs() }
    val engine = Engine(File(args[4]))
    val routes = Routes(routesDir)
    val combos = trips.scenarios.flatMap { sc ->
        VARIANTS.filter { it.id in sc.variants }.flatMap { v -> VEHICLES.flatMap { p -> trips.socs.flatMap { s -> SEASONS.map { se -> listOf(sc, v, p, s, se) } } } }
    }
    var outcomes: List<Outcome>
    var round = 0
    while (true) {
        round++
        val pending = LinkedHashSet<RouteKey>()
        outcomes = combos.mapNotNull { (sc, v, p, s, se) ->
            try {
                TripSim(engine, routes, sc as Scenario, v as Variant, p as VehicleProfile, (s as Int).toDouble(), se as Season).run()
            } catch (e: NeedRoute) {
                pending += e.key
                null
            }
        }
        System.err.println("Round $round: ${outcomes.size}/${combos.size} done, ${pending.size} routes to build")
        if (pending.isEmpty()) break
        check(round < 20) { "No convergence" }
        runBench(bench, maps, res, work, pending, routesDir)
    }
    val meta = linkedMapOf(
        "energyEngineVersion" to EnergyEngine.VERSION,
        "irvePackHeader" to engine.pack.header,
        "irvePackDate" to engine.packDate,
        "irveStations" to engine.pack.stations.size,
        "chargeTariffsGenerated" to engine.tariffs.generated,
        "seasons" to SEASONS.map { mapOf("id" to it.id, "outsideC" to it.tempC, "departure" to it.departure.toString()) },
        "vehicles" to VEHICLES.map {
            val params = EnergyParamsCatalog.forProfile(it)
            linkedMapOf(
                "id" to it.id,
                "name" to it.displayName,
                "usableKwh" to it.usableCapacityKwh,
                "massKg" to it.massKg,
                "maxAcKw" to it.maxAcKw,
                "dcPeakKw" to it.dcCurve.points.maxOf { p -> p.second },
                "paramsOrigin" to params.origin.name,
                "paramSources" to params.sources,
                "heater" to params.heater.name,
                "cdA" to params.cdA,
            )
        },
        "plannerDefaults" to PlannerPreferences().let {
            linkedMapOf(
                "arrivalMinSocPercent" to it.arrivalMinSocPercent,
                "stationMinSocPercent" to it.stationMinSocPercent,
                "maxChargeSocPercent" to it.maxChargeSocPercent,
                "minStationPowerKw" to it.minStationPowerKw,
                "stopOverheadS" to it.stopOverheadS,
            )
        },
    )
    File(args[5]).writeText(Json.write(linkedMapOf("meta" to meta, "results" to outcomes.map { it.fields })))
    System.err.println("Wrote ${outcomes.size} results to ${args[5]}")
}

object Json {
    fun write(v: Any?): String = StringBuilder().also { emit(it, v) }.toString()

    private fun emit(sb: StringBuilder, v: Any?) {
        when (v) {
            null -> sb.append("null")
            is String -> sb.append(MiniJson.quote(v))
            is Boolean -> sb.append(v)
            is Int, is Long -> sb.append(v)
            is Double -> if (v.isFinite()) sb.append(String.format(Locale.ROOT, "%.6g", v).let { trim(it) }) else sb.append("null")
            is Number -> emit(sb, v.toDouble())
            is Map<*, *> -> {
                sb.append('{')
                v.entries.forEachIndexed { i, e ->
                    if (i > 0) sb.append(',')
                    sb.append(MiniJson.quote(e.key.toString())).append(':')
                    emit(sb, e.value)
                }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('[')
                v.forEachIndexed { i, e ->
                    if (i > 0) sb.append(',')
                    emit(sb, e)
                }
                sb.append(']')
            }
            else -> sb.append(MiniJson.quote(v.toString()))
        }
    }

    private fun trim(s: String): String {
        if (s.contains('e') || s.contains('E')) return s.toDouble().toString()
        return if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
    }
}

package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.app.smart.VoltSmart
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.RouteCostQuote
import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.cost.TariffDefaults
import fr.hexoria.volt.ev.routing.EconomyCandidate
import fr.hexoria.volt.ev.routing.RouteShape
import fr.hexoria.volt.ev.smart.RoadFigures
import fr.hexoria.volt.ev.trip.RouteValidation
import fr.hexoria.volt.ev.trip.RouteWay
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptionId
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * A charging plan for every route the router proposes, not only the active one: an alternative that looks slower
 * can need one charge less. Each becomes a [TripOption] of [VoltTripPrep.options], tagged with the request
 * generation and its variant index, so a late answer for an older request is dropped. Planned with the same vehicle
 * model, preferences and excluded chargers as the active route, and validated by its rules ([RouteValidation]: check
 * against the configured reserves, margins raised and planned again when short), so a card never says « no charging
 * stop » for a route arriving under the reserve. The router finds them after its first route, which is shown and
 * planned meanwhile, and keeps them while VoltNav's chargers are on the way.
 */
object VoltRouteAlternatives {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Generation of the last request: the worker drops the plans of an older one instead of finishing them. */
    private val latest = AtomicInteger(Int.MIN_VALUE)

    /** Variants and geometry of the last route without stops for the current destination. */
    private var cached: List<Pair<RouteVariant, RouteCorridor?>> = emptyList()

    /** Their points as the JNI gives them, in the same order. */
    private var profiles: List<DoubleArray?> = emptyList()

    /** Their shapes, in the same order; read only for the economic profile. */
    private var shapes: List<RouteShape?> = emptyList()

    /** The kind of road at each point, in the same order; read only for the smart planner. */
    private var kinds: List<IntArray?> = emptyList()
    private var roads: List<RoadFigures?> = emptyList()

    /** Which way each of them goes, in the same order, for the cards. */
    internal var ways: List<RouteWay> = emptyList()
        private set

    /**
     * The routes the router offers for this trip, the direct one first; VoltNav's chargers on the way change nothing to
     * them. None with a stop of the driver: the router's other routes do not go there.
     */
    internal fun offered(): List<RouteVariant> = if (VoltAutoStops.userStops().isNotEmpty()) {
        emptyList()
    } else {
        RouteVariant.fromFlat(Framework.nativeGetRouteVariants())
    }

    /** The roads of one of them, without any charger. */
    internal fun corridor(option: TripOption): RouteCorridor? = cached.getOrNull(option.variant)?.second

    /** The points of one of them ([Framework.nativeGetRouteVariantEnergyProfile]), without any charger. */
    internal fun profile(option: TripOption): DoubleArray? = profiles.getOrNull(option.variant)

    /** A new destination: the alternatives of the previous one are meaningless. */
    fun forget() {
        cached = emptyList()
        profiles = emptyList()
        shapes = emptyList()
        kinds = emptyList()
        roads = emptyList()
        ways = emptyList()
    }

    /** What one of them drives on, for the smart planner; null when the map does not say. */
    internal fun roads(option: TripOption): RoadFigures? = roads.getOrNull(option.variant)

    internal fun kinds(option: TripOption): IntArray? = kinds.getOrNull(option.variant)

    internal fun variant(option: TripOption): RouteVariant? = cached.getOrNull(option.variant)?.first

    /** The roads of [variants] for a car that needs no plan, whose routes are not read by [refresh]. */
    internal fun readShapes(variants: List<RouteVariant>) {
        if (cached.map { it.first.copy(active = false) } != variants.map { it.copy(active = false) }) read(variants)
    }

    /** [option] for the economic choice, charging included; null when its geometry is not known. */
    internal fun economy(option: TripOption): EconomyCandidate? {
        val (variant, corridor) = cached.getOrNull(option.variant) ?: return null
        val kwh = VoltVehicle.planningEstimator().routeKwh((corridor ?: return null).segments)
        val shape = shapes.getOrNull(option.variant)
        return EconomyCandidate(
            option.totalS,
            option.distanceKm,
            kwh,
            option.energyCost,
            shape?.minorKm,
            variant.facts.tolledKm,
            shape?.uTurns ?: 0,
        )
    }

    /** Index of the shown route among the router's variants (0 when it offers one route). */
    fun activeVariant(): Int = cached.indexOfFirst { it.first.active }.coerceAtLeast(0)

    /** Which way each of the router's [variants] goes. */
    internal fun waysOf(variants: List<RouteVariant>): List<RouteWay> {
        val roads = if (variants.size > 1) Framework.nativeGetRouteVariantRoads() else null
        return variants.mapIndexed { i, v -> RouteWay(roads?.getOrNull(i)?.toList().orEmpty(), v.motorwayKm) }
    }

    /** Reads the geometry on the main thread, where the routing session lives; the plans are made off it. */
    private fun read(variants: List<RouteVariant>) {
        profiles = variants.indices.map { Framework.nativeGetRouteVariantEnergyProfile(it) }
        cached = variants.indices.map { i -> variants[i] to profiles[i]?.let { RouteCorridor.fromFlat(it) } }
        ways = waysOf(variants)
        // Both profiles need the same native array and heading scan. Share only within this read.
        val smart = VoltTripPrep.appContext?.let(VoltSmart::isOn) == true
        val economic = VoltEconomyRoute.isOn()
        val types = if (smart || economic) {
            variants.indices.map { Framework.nativeGetRouteVariantRoadProfile(it) }
        } else {
            emptyList()
        }
        val geometry = types.mapIndexed { i, k -> RouteShape.of(profiles[i], k) }
        shapes = if (economic) geometry else emptyList()
        kinds = if (smart) types else emptyList()
        roads = kinds.mapIndexed { i, k -> RoadFigures.fromShape(profiles[i], k, geometry[i]) }
    }

    /**
     * Plans every variant for request [generation]. Nothing when the router offers a single route. [routeIsTheTrip]
     * false while the route goes through VoltNav's charging stops: alone, it is not the trip's direct route (Amiens
     * 50 %: « 57 min · 61 km » through the old charger), so the geometry of the last route without them is kept.
     */
    @Suppress("LongParameterList")
    fun refresh(
        context: Context,
        generation: Int,
        soc: Double,
        prefs: PlannerPreferences,
        excluded: Set<String>,
        routeIsTheTrip: Boolean,
    ) {
        latest.set(generation)
        val offered = offered()
        if (routeIsTheTrip || offered.size > 1) read(offered)
        val routes = cached.takeIf { it.size >= 2 }
        if (routes == null) {
            VoltTripPrep.trace.timeline.variantsReady(cached.size)
            return
        }
        val vehicle = VoltVehicle.planningProfile()
        val estimator = VoltVehicle.planningEstimator()
        val tariffs = TariffDefaults.filled(VoltGarage.selected(context)?.tariffs ?: EnergyTariffs())
        val priced = VoltChargeTariffs.plannerPrefs(context, prefs)
        val pricing = VoltChargeTariffs.pricing(VoltGarage.selected(context))
        val smart = VoltSmart.isOn(context)
        worker.execute {
            val options = routes.mapIndexedNotNull { i, (v, corridor) ->
                // A newer request replaced this one: its plans would be thrown away on the main thread anyway.
                if (latest.get() != generation) return@execute
                if (corridor == null) return@mapIndexedNotNull null
                val stations = VoltChargeAvailability.mark(
                    VoltRouteCharging.stationsAlong(corridor).filterNot { it.station.id in excluded },
                )
                val planner = EVRoutePlanner(vehicle, estimator)
                val validated = RouteValidation.validate(corridor.segments, soc, vehicle, estimator, priced) {
                    planner.plan(corridor.segments, soc, stations, it)
                }
                val plan = validated.plan
                val kwh = estimator.routeKwh(corridor.segments)
                val stops = plan.stops.map {
                    val stored = (it.departureSocPercent - it.arrivalSocPercent) / 100 * vehicle.usableCapacityKwh
                    pricing.stop(it.stationOnRoute.station, stored, it.chargeTimeS)
                }
                val start = soc / 100 * vehicle.usableCapacityKwh
                val energy = RouteCostQuote.electric(kwh, start, stops, tariffs, v.facts).energy
                TripOption.estimate(
                    TripOptionId(generation, i),
                    v.active,
                    plan,
                    corridor.segments,
                    energy,
                    v.toll,
                    validation = validated,
                    // As announced once the route is built: the speeds of its segments alone would flatter the others.
                    etaS = v.facts.totalTimeS.takeIf { smart },
                )
            }
            main.post {
                if (VoltTripPrep.prep.isCurrent(generation)) VoltTripPrep.trace.timeline.variantsReady(options.size)
                if (VoltTripPrep.prep.isCurrent(generation) && VoltTripPrep.options.offer(options)) {
                    VoltTripPrep.notifyChanged()
                    VoltTripVariants.considerPreferred()
                }
            }
        }
    }

    /** Makes [option] the active route; the preparation cycle then plans it as any new route. */
    @JvmStatic
    fun select(option: TripOption): Boolean = Framework.nativeSelectRouteVariant(option.variant)
}

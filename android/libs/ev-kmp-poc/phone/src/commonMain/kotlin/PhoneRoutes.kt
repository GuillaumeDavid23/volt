package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.RouteCostQuote
import fr.hexoria.volt.ev.cost.RouteFacts
import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.cost.StationTariff
import fr.hexoria.volt.ev.cost.TariffDefaults
import fr.hexoria.volt.ev.trip.PlanCheckResult
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.RouteChoice
import fr.hexoria.volt.ev.trip.RouteValidation
import fr.hexoria.volt.ev.trip.RouteWay
import fr.hexoria.volt.ev.trip.TripKey
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptionId
import fr.hexoria.volt.ev.trip.TripOptions
import fr.hexoria.volt.ev.trip.TripSheet
import kotlin.concurrent.Volatile

/**
 * The routes proposed for the trip being prepared, as VoltRouteAlternatives, VoltDriveRoutes and VoltPreferredRoute
 * on Android: every one planned with its charges, the best one shown by itself once per trip, never over the choice of
 * the driver. The router finds them after its first route and says so by [variantsReady]. Not here yet: the economic
 * profile. Main thread only, but for what is given to [PhoneMap.background].
 */
class PhoneRoutes internal constructor(
    private val phone: VoltPhone,
    private val map: PhoneMap,
    private val charging: PhoneCharging,
    private val clock: () -> Long,
) {
    private class Variant(val facts: RouteVariant, val corridor: RouteCorridor?)

    private val options = TripOptions()
    private val choice = RouteChoice()

    /** The routes to the destination without VoltNav's chargers on the way. */
    private var known = emptyList<Variant>()
    private var ways = emptyList<RouteWay>()

    /** The last request to plan the routes of: the work for an older one stops. */
    @Volatile
    private var latest = 0

    /** Trip and level the best route was shown by itself for, taken back for, and those the driver chose one for. */
    private var autoFor: String? = null
    private var revertedFor: String? = null
    private var driverFor: String? = null

    /** Search of the router for other routes, for the trip whose destination is [noneFor] when it found none. */
    private var searching = false
    private var noneFor: String? = null

    /** The route the driver chose could not be kept: told until another choice or another trip. */
    var isChoiceRefused: Boolean = false
        private set

    /** Called when [routes] may have changed. */
    var onChange: (() -> Unit)? = null

    /** Called when another route than the first one of the router is shown by itself: said to the driver. */
    var onSwitch: (() -> Unit)? = null

    // What the screens show

    /** Empty when there is no choice. */
    val routes: List<PhoneRoute>
        get() {
            val all = if (isElectric) options.all else driven
            val shown = all.firstOrNull { it.active } ?: return emptyList()
            return TripSheet.cards(shown, all, ways).mapIndexed { i, card -> PhoneRoute(card, shown, ('A' + i).toString()) }
        }

    val isSearching: Boolean get() = searching && applies
    val foundNone: Boolean get() = !isSearching && applies && noneFor != null && noneFor == charging.finish()

    private val applies get() = !phone.isNavigating && phone.route != null
    private val isElectric get() = phone.selected?.toEnergyProfile() != null

    /** The routes of a car without charges to plan. */
    private var driven = emptyList<TripOption>()

    /** False when the trip changed since the route was shown. */
    fun choose(route: PhoneRoute): Boolean {
        if (!isElectric) return map.selectVariant(route.option.variant)
        val option = options.all.firstOrNull { it.id == route.option.id } ?: return false
        if (!charging.isAsked()) return false
        driverFor = keyOf(charging.key)
        isChoiceRefused = false
        choice.chose(option, charging.finish(), options.generation)
        charging.take(option.variant, corridor(option))
        return true
    }

    // The router

    /** The routes the router offers, none with a stop of the driver: the others do not go there. */
    private fun offered(): List<RouteVariant> =
        if (charging.hasDriverStops()) emptyList() else RouteVariant.fromFlat(map.variants())

    internal fun isActive(variant: Int): Boolean = offered().getOrNull(variant)?.active == true

    private fun read(offered: List<RouteVariant>) {
        known = offered.mapIndexed { i, v -> Variant(v, map.variantProfile(i)?.let(RouteCorridor::fromFlat)) }
        val roads = if (offered.size > 1) map.variantRoads() else emptyList()
        ways = offered.mapIndexed { i, v -> RouteWay(roads.getOrNull(i).orEmpty(), v.motorwayKm) }
    }

    /** The search of the router for other routes is over. */
    fun variantsReady() {
        searching = false
        if (!applies) return
        val offered = offered()
        noneFor = charging.finish().takeIf { offered.size == 1 && offered.first().facts.distanceKm < MAX_SEARCHED_KM }
        if (isElectric) charging.variantsReady() else drive()
        changed()
    }

    /** The router answered with a route, or with none ([found] false). Before the preparation of its charges. */
    internal fun routeBuilt(found: Boolean) {
        val direct = found && map.points().size == 2
        if (direct) noneFor = null
        searching = found && applies && (direct || searching) && offered().size == 1
        if (!isElectric) drive()
    }

    // A car without charges to plan

    private fun drive() {
        val offered = if (applies) offered() else emptyList()
        read(offered)
        driven = known.mapIndexed { i, v ->
            TripOption.drive(TripOptionId(0, i), v.facts, phone.routeCost(v.facts.facts, v.corridor) ?: UNKNOWN_FUEL)
        }
        if (driven.size < 2) return
        val trip = "${charging.finish()} ${map.roadChoice()} ${phone.selected?.id}"
        if (trip == autoFor) return
        autoFor = trip
        val better = TripOptions().apply { offer(driven) }.preferred() ?: return
        map.main {
            if (trip == autoFor && map.selectVariant(better.variant)) onSwitch?.invoke()
        }
    }

    // An electric trip, prepared by PhoneCharging

    internal fun corridor(option: TripOption): RouteCorridor? = known.getOrNull(option.variant)?.corridor

    /** Another destination: the routes to the previous one mean nothing. */
    internal fun forget() {
        known = emptyList()
        ways = emptyList()
        choice.clear()
        isChoiceRefused = false
    }

    /** The planning is over: the same trip asked again starts afresh. */
    internal fun closed() {
        forget()
        driven = emptyList()
        options.reset(options.generation)
        searching = false
        noneFor = null
        autoFor = null
        revertedFor = null
        driverFor = null
    }

    internal fun requested(generation: Int, key: TripKey) = options.reset(generation, keyOf(key))

    /**
     * Plans every route for the request [generation]. [isDirect] false while the route goes through VoltNav's
     * chargers: alone it is not the direct one of the trip, and the routes known before stay.
     */
    internal fun refresh(
        generation: Int,
        soc: Double,
        profile: VehicleProfile,
        prefs: PlannerPreferences,
        isDirect: Boolean,
        stationsAlong: (RouteCorridor) -> List<StationOnRoute>,
    ) {
        latest = generation
        val offered = offered()
        if (isDirect || offered.size > 1) read(offered)
        val routes = known.takeIf { it.size > 1 } ?: return
        val estimator = VoltVehicle.planningEstimator(clock())
        val costs = StopCosts(profile)
        map.background {
            val planned = routes.mapIndexedNotNull { i, v ->
                // Its plans would be dropped on the main thread anyway.
                if (latest != generation) return@background
                val corridor = v.corridor ?: return@mapIndexedNotNull null
                val stations = stationsAlong(corridor)
                val planner = EVRoutePlanner(profile, estimator)
                val valid = RouteValidation.validate(corridor.segments, soc, profile, estimator, prefs) {
                    planner.plan(corridor.segments, soc, stations, it)
                }
                val stops = valid.plan.stops
                    .map { costs.energy(it, it.departureSocPercent - it.arrivalSocPercent, it.chargeTimeS) }
                val cost = costs.of(estimator.routeKwh(corridor.segments), soc, stops, v.facts.facts)
                TripOption.estimate(
                    TripOptionId(generation, i), v.facts.active, valid.plan, corridor.segments, cost, v.facts.toll,
                    validation = valid,
                )
            }
            map.main {
                if (charging.isCurrent(generation) && options.offer(planned)) {
                    changed()
                    considerPreferred()
                }
            }
        }
    }

    /** The route really built through its chargers, checked leg by leg. */
    internal fun settle(
        generation: Int,
        check: PlanCheckResult,
        profile: VehicleProfile,
        configured: PlannerPreferences,
        isDriverStop: (ChargeStop) -> Boolean,
    ) {
        val built = RouteVariant.fromFlat(map.builtRoute()).firstOrNull() ?: return
        val costs = StopCosts(profile)
        val stops = check.legs.mapNotNull { leg -> leg.stop?.let { costs.energy(it, leg.chargedPoints, leg.chargeTimeS) } }
        val cost = costs.of(check.legs.sumOf { it.kwh }, check.legs.first().socStart, stops, built.facts)
        val active = known.indexOfFirst { it.facts.active }.coerceAtLeast(0)
        options.settle(
            TripOption.checked(
                TripOptionId(generation, active), check, built.facts.totalTimeS, built.facts.distanceKm, cost, built.toll,
                isDriverStop, configured,
            ),
        )
        considerPreferred()
    }

    /** What the driver pays for a trip, with the published price of each charger when there is one. */
    private inner class StopCosts(private val profile: VehicleProfile) {
        private val tariffs = TariffDefaults.filled(phone.selected?.tariffs ?: EnergyTariffs())
        private val published = charging.known?.tariffs

        fun energy(stop: ChargeStop, points: Double, chargeS: Double): ChargeStopEnergy {
            val station = stop.stationOnRoute.station
            val kind = if (station.maxPowerKw > AC_MAX_KW) ChargerKind.DC else ChargerKind.AC
            val tariff: StationTariff? = published?.tariff(station.id)
            return ChargeStopEnergy((points / 100 * profile.usableCapacityKwh).coerceAtLeast(0.0), chargeS / 60, kind, tariff)
        }

        fun of(kwh: Double, soc: Double, stops: List<ChargeStopEnergy>, facts: RouteFacts): Money =
            RouteCostQuote.electric(kwh, soc / 100 * profile.usableCapacityKwh, stops, tariffs, facts).energy
    }

    /** The preparation moved on: the route the driver chose is kept, or it is said that it could not be. */
    internal fun judge(state: PrepState, plannedKm: Double?, trip: String?) {
        when (val outcome = choice.judge(state, plannedKm, trip)) {
            is RouteChoice.Outcome.NotKept -> {
                isChoiceRefused = true
                options.notKept(outcome.variant)
            }

            RouteChoice.Outcome.Kept -> isChoiceRefused = false

            null -> Unit
        }
    }

    /**
     * The first route of the router is its fastest drive: another one may clearly beat it once charging is counted.
     * Taken back once, when the route really built does not keep what was estimated.
     */
    private fun considerPreferred() {
        val generation = options.generation
        val key = keyOf(charging.key) ?: return
        if (!charging.isReady || key == driverFor || key == revertedFor) return
        val better = options.preferred() ?: return
        if (key == autoFor) {
            if (!better.checked) return
            revertedFor = key
        } else {
            autoFor = key
        }
        map.main {
            if (generation == options.generation && charging.isAsked()) {
                charging.take(better.variant, corridor(better))
                onSwitch?.invoke()
            }
        }
    }

    private fun keyOf(k: TripKey?): String? =
        k?.run { listOf(start, finish, userStops, vehicleId, socPercent, routing, prefs.choice).toString() }

    internal fun changed() {
        onChange?.invoke()
    }

    private companion object {
        const val AC_MAX_KW = 22.0

        /** The router looks for no other route beyond this distance (index_router.cpp). */
        const val MAX_SEARCHED_KM = 300.0
        val UNKNOWN_FUEL = Money.unknown(EnergyTariffs.FUEL_PRICE)
    }
}

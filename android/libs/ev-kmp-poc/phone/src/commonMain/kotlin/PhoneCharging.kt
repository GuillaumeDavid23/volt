package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.AccessCheck
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStopMarks
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.StationAccess
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.AvailabilityPolicy
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.charge.ChargePricing
import fr.hexoria.volt.ev.charge.ChargeReplanner
import fr.hexoria.volt.ev.charge.Replan
import fr.hexoria.volt.ev.charge.StationData
import fr.hexoria.volt.ev.charge.StatusShown
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.TariffDefaults
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.DriverChoices
import fr.hexoria.volt.ev.trip.ExclusionRescue
import fr.hexoria.volt.ev.trip.FirstCharger
import fr.hexoria.volt.ev.trip.PlanCheck
import fr.hexoria.volt.ev.trip.PlanCheckResult
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.ResumeLevelHold
import fr.hexoria.volt.ev.trip.ResumedStops
import fr.hexoria.volt.ev.trip.RoadDetours
import fr.hexoria.volt.ev.trip.StopPruning
import fr.hexoria.volt.ev.trip.StopReplacement
import fr.hexoria.volt.ev.trip.TripKey
import fr.hexoria.volt.ev.trip.TripPreparation
import fr.hexoria.volt.ev.trip.TripRequest
import fr.hexoria.volt.ev.trip.TripSnapshot
import fr.hexoria.volt.ev.trip.UnreachableStop
import java.io.File
import kotlin.math.roundToInt

/**
 * The charges of an electric trip on the iPhone and CarPlay: the cycle of VoltTripPrep on Android (route, level,
 * chargers, route through them, check leg by leg), over the same [TripPreparation], [EVRoutePlanner] and [PlanCheck].
 * Only what depends on the app goes through [PhoneMap].
 *
 * Main thread only, but for what is given to [PhoneMap.background].
 */
class PhoneCharging internal constructor(
    private val phone: VoltPhone,
    private val map: PhoneMap,
    folder: String,
    private val clock: () -> Long,
) {
    /** A stop VoltNav put on the route, known by its place and never by its title. */
    private class Auto(val latitude: Double, val longitude: Double, val stop: ChargeStop)

    private val prep = TripPreparation()
    private val choices = DriverChoices()
    private val choicesFile = File(folder, "volt_driver_choices.txt")
    private var chargers: PhoneChargers? = null
    internal val known: PhoneChargers? get() = chargers
    private var isLoading = false
    private val waiting = ArrayList<() -> Unit>()
    private var data: StationData = StationData.Loading
    private var reports: PhoneReports? = null

    private var autos = emptyList<Auto>()
    private var chargersChosen = emptyList<Pair<Double, Double>>()
    private var expected: List<String>? = null
    private var planCorridor: RouteCorridor? = null
    private var planProfile: VehicleProfile? = null
    private var lastPlan: ChargePlan? = null
    private var lastCheck: PlanCheckResult? = null
    private var firstCharger: FirstCharger.Choice? = null
    private var assumeFullFor: String? = null
    private var topUpAnswer: Pair<String, Boolean>? = null
    private var repairedFor: ChargePlan? = null
    private var strippedFor: Int? = null
    private var replacement: Pair<String, String>? = null
    private var reverted = false

    /** A route chosen while the router could not take it: the trip, and the number of the route. */
    private var pendingVariant: Pair<TripRequest, Int>? = null

    /** A trip taken up again: its stops are checked on the route rebuilt from here before anything is planned. */
    private var resuming: TripSnapshot? = null

    /** The level its card announced, for its destination. */
    private var levelHold: Pair<String, ResumeLevelHold>? = null

    /** The routes to choose from. */
    val routes = PhoneRoutes(phone, map, this, clock)

    /** What follows the arrival, once the app has given it. */
    internal var stay: PhoneStay? = null

    internal val key: TripKey? get() = prep.key
    internal val isReady: Boolean get() = prep.state is PrepState.Ready

    /** Called when [plan] may have changed. */
    var onChange: (() -> Unit)? = null

    // Chargers

    /** Null when the file of the app cannot be read: said, and tried again when the driver asks. */
    fun chargersLoaded(loaded: PhoneChargers?) {
        chargers = loaded
        data = loaded?.let { StationData.loaded(it.count, it.date) } ?: StationData.Error("unreadable")
        if (applies() && prep.stationsChanged(data)) inputsChanged() else changed()
        isLoading = false
        val waited = waiting.toList()
        waiting.clear()
        waited.forEach { it() }
    }

    /** At once, unless the file is being read: a few seconds at the start of the app. */
    internal fun afterLoading(then: () -> Unit) {
        if (isLoading) waiting += then else then()
    }

    fun chargersLoading() {
        isLoading = true
        data = StationData.Loading
        if (prep.stationsChanged(data)) inputsChanged() else changed()
    }

    fun charger(latitude: Double, longitude: Double): PhoneCharger? =
        chargers?.at(latitude, longitude, map.minuteOfWeek())

    /** A charger out of service leaves the plan, the others only tell their last report. */
    fun reportsReceived(received: PhoneReports) {
        reports = received
        inputsChanged()
        changed()
    }

    // What the screens show

    private fun applies(): Boolean = !phone.isNavigating && phone.selected?.toEnergyProfile() != null && phone.route != null

    val plan: PhonePlan
        get() {
            val state = if (applies()) prep.state else PrepState.Idle
            val ready = state as? PrepState.Ready
            val shown = when (state) {
                is PrepState.Ready -> state.plan
                is PrepState.Finalizing -> state.plan
                else -> null
            }
            val check = ready?.check
            val lowFirst = ready?.plan?.takeIf { it.lowFirstLeg }?.stops?.firstOrNull()?.arrivalSocPercent
            return PhonePlan(
                state = kind(state),
                stops = shown?.let { stops(it, check) }.orEmpty(),
                arrivalPercent = check?.arrivalSocPercent?.roundToInt()?.coerceAtLeast(0),
                departurePercent = level()?.roundToInt(),
                reservePercent = prep.configured.arrivalMinSocPercent.roundToInt(),
                chargeS = check?.chargeTimeS ?: 0.0,
                assumesFull = assumeFullFor != null && assumeFullFor == finish(),
                lowFirstLegPercent = lowFirst?.let { (check?.legs?.firstOrNull()?.socArrival ?: it).toInt() },
                isTight = check?.comfortable == false,
                topUp = ready?.plan?.topUp?.let(::PhoneTopUp),
                firstCharger = firstCharger?.takeIf { state is PrepState.Unreachable }?.let(::PhoneFirstCharger),
                replacementReverted = reverted,
            )
        }

    private fun kind(state: PrepState): PhonePlanState = when (state) {
        is PrepState.Idle -> PhonePlanState.NONE

        is PrepState.Routing -> PhonePlanState.ROUTING

        is PrepState.NeedsBattery -> PhonePlanState.ASKS_LEVEL

        is PrepState.WaitingForStations -> PhonePlanState.LOADING_CHARGERS

        is PrepState.Planning -> if (state.chargingNeeded) PhonePlanState.SEARCHING else PhonePlanState.CHECKING

        is PrepState.Finalizing -> PhonePlanState.FINALIZING

        is PrepState.Ready -> PhonePlanState.READY

        is PrepState.Unreachable -> when (state.reason) {
            PrepState.Reason.STATIONS_UNAVAILABLE, PrepState.Reason.STATIONS_ERROR -> PhonePlanState.NO_CHARGERS
            PrepState.Reason.ROUTE_FAILED -> PhonePlanState.ROUTE_FAILED
            else -> PhonePlanState.UNREACHABLE
        }
    }

    /** The figures of the check on the route really built, once it is there. */
    private fun stops(plan: ChargePlan, check: PlanCheckResult?): List<PhoneStop> {
        val tariffs = TariffDefaults.filled(phone.selected?.tariffs ?: EnergyTariffs())
        val isDrivers = driverStop()
        return plan.stops.map { stop ->
            val id = stop.stationOnRoute.station.id
            val leg = check?.legs?.firstOrNull { it.stop?.stationOnRoute?.station?.id == id }
            val km = leg?.endKm ?: stop.stationOnRoute.routeKm
            PhoneStop(
                stop,
                km.roundToInt(),
                (leg?.socArrival ?: stop.arrivalSocPercent).roundToInt().coerceAtLeast(0),
                (leg?.chargeTo ?: stop.departureSocPercent).roundToInt(),
                leg?.chargeTimeS ?: stop.chargeTimeS,
                profile().usableCapacityKwh,
                tariffs.publicDcEurPerKwh?.value,
                report(id, km),
                leg?.let { reached -> check.legs.takeWhile { it !== reached }.sumOf { it.driveS + it.chargeTimeS } + reached.driveS },
                isDrivers(stop),
            )
        }
    }

    /** What the last report says of a charger [km] ahead. */
    internal fun report(id: String, km: Double): PhoneReport {
        val now = clock()
        return PhoneReport(AvailabilityPolicy.explain(reports?.stations?.get(id), reports != null, now, km * S_PER_KM), now)
    }

    // What the driver asks

    /** « Simuler un départ batterie pleine »: for this destination only, never kept as a reading. */
    fun assumeFull() {
        assumeFullFor = finish()
        inputsChanged()
    }

    /** « Retirer »: this charger is not proposed again for this destination. */
    fun remove(stationId: String) {
        val point = points().firstOrNull { !it.passed && isStop(it) && auto(it)?.id == stationId } ?: return
        choices.exclude(stationId)
        keepChoices()
        map.removeStop(point.index)
        rebuild()
    }

    fun keepTopUp(keep: Boolean) {
        topUpAnswer = finish()?.let { it to keep }
        inputsChanged()
    }

    /** « Recharger d'abord à … »: the charger becomes a stop of the driver, and the trip is planned through it. */
    fun goByFirstCharger() {
        val first = firstCharger ?: return
        firstCharger = null
        chargersChosen = chargersChosen + (first.station.lat to first.station.lon)
        val along = StationOnRoute(first.station, first.roadKm, 0.0)
        map.addStop(view(ChargeStop(along, first.arrivalSocPercent, first.arrivalSocPercent, 0.0)))
        rebuild()
    }

    /** Chargers able to take the place of [stationId], best first; none when the trip changed meanwhile. */
    fun replacements(stationId: String, done: (List<PhoneReplacement>) -> Unit) {
        val ready = prep.state as? PrepState.Ready
        val plan = ready?.plan
        val corridor = planCorridor
        val index = chargers
        val soc = level()
        if (plan == null || corridor == null || index == null || soc == null) return done(emptyList())
        val gen = ready.generation
        val profile = profile()
        val estimator = VoltVehicle.planningEstimator(clock())
        val prefs = priced(prep.prefs)
        val excluded = choices.excluded.toSet()
        val known = reports
        val now = clock()
        map.background {
            val all = corridor.stationsAlong(index.index).filterNot { it.station.id in excluded }
            val along = known?.mark(all, now) ?: all
            val found = StopReplacement.choices(corridor.segments, plan, stationId, along, soc, profile, estimator, prefs)
            map.main {
                val current = prep.isCurrent(gen) && prep.state is PrepState.Ready
                done(if (current) found.map { PhoneReplacement(it, stationId) } else emptyList())
            }
        }
    }

    /** False when the trip changed since the choice was shown. */
    fun replace(choice: PhoneReplacement): Boolean {
        val gen = prep.state.generation
        val newId = choice.station.id
        if (!stillAsked(gen) || !prep.replaced(gen, choice.choice.plan)) return false
        choices.replaced(choice.replacedId, newId)
        keepChoices()
        replacement = choice.replacedId to newId
        reverted = false
        lastPlan = choice.choice.plan
        lastCheck = null
        apply(choice.choice.plan.stops)
        changed()
        return true
    }

    // Stops still ahead, for the guidance

    fun chargesAhead(): Int = points().count { !it.passed && isStop(it) }

    /** Time planned at these stops, to add to the one of the router. */
    fun chargeAheadS(): Double = points().filterNot { it.passed }.mapNotNull(::auto).sumOf { charge ->
        lastCheck?.legs?.firstOrNull { it.stop?.stationOnRoute?.station?.id == charge.id }?.chargeTimeS
            ?: charge.stop.chargeTimeS
    }

    // After a charge of the guidance

    /** A stop where the car charges, passed or not. */
    internal fun isCharge(p: PhonePoint): Boolean = isStop(p)

    /** The charge planned at [p], with the figures of the check when it has them. */
    internal fun chargeAt(p: PhonePoint): ChargeStop? = auto(p)?.let { charge ->
        val leg = lastCheck?.legs?.firstOrNull { it.stop?.stationOnRoute?.station?.id == charge.id }
        val to = leg?.chargeTo ?: return@let charge.stop
        charge.stop.copy(arrivalSocPercent = leg.socArrival, departureSocPercent = to)
    }

    /**
     * What the rest of the guidance becomes with the level confirmed at the charger. The route stays as it is, and
     * the stops ahead get their new figures. Null without a guidance, or when the trip changed meanwhile.
     */
    internal fun afterCharge(soc: Double, remainingKm: Double?, done: (Replan?, wayBackPercent: Double?) -> Unit) {
        val corridor = phone.route.takeIf { phone.isNavigating }
        val index = chargers
        val vehicle = phone.selected
        if (corridor == null || index == null || vehicle?.toEnergyProfile() == null || remainingKm == null) {
            return done(null, null)
        }
        val trip = asked()
        val travelledKm = (corridor.lengthKm - remainingKm).coerceAtLeast(0.0)
        val stops = points().filter { !it.passed && isStop(it) }
            .map { ChargeReplanner.RouteStop(it.latitude, it.longitude, auto(it)?.id) }
        val now = clock()
        val profile = VoltVehicle.planningProfile(now)
        val estimator = VoltVehicle.planningEstimator(now).goingOnAt(now)
        val prefs = priced(PlannerPreferences.of(vehicle.chargeChoice))
        val wished = stay?.onRoute(prefs) ?: prefs
        val usual = whileDriving(prefs)
        val wayBack = stay?.wayBackPercent(corridor, soc)
        val excluded = choices.excluded.toSet()
        val known = reports
        map.background {
            val along = corridor.stationsAlong(index.index)
            val all = known?.mark(along, now) ?: along
            val planned = ChargeReplanner.matching(all, stops)
            val replanner = ChargeReplanner(EVRoutePlanner(profile, estimator))
            var rest = ChargeReplanner.Trip(
                corridor.segments, travelledKm, soc, all, planned, excluded, wished, usual, wayBack,
            )
            var result = replanner.replan(rest)
            repeat(MAX_ACCESS_CHECKS) {
                val unknown = (result as? Replan.NewStops)?.plan?.stops?.map { it.stationOnRoute }.orEmpty()
                    .filter { it.nearFastRoad && it.access == AccessCheck.NOT_ASKED }
                val stations = checked(rest.stations, unknown) ?: return@repeat
                rest = rest.copy(stations = stations)
                result = replanner.replan(rest)
            }
            val kept = (result as? Replan.OnTrack)?.stops ?: ChargeReplanner.kept(rest, profile, estimator).stops
            map.main {
                val isSame = phone.isNavigating && phone.route === corridor && asked() == trip
                if (isSame) follow(kept)
                done(result.takeIf { isSame }, wayBack)
            }
        }
    }

    // A charge added while driving

    internal fun whileDriving(prefs: PlannerPreferences) = stay?.whileDriving(prefs) ?: prefs

    /** Chargers taken off for this destination. */
    internal val excluded: Set<String> get() = choices.excluded.toSet()

    /** The chargers along a route with their last report, to call in the background. */
    internal fun marked(now: Long): (RouteCorridor) -> List<StationOnRoute> {
        val index = chargers
        val known = reports
        return { route ->
            val along = index?.let { route.stationsAlong(it.index) }.orEmpty()
            known?.mark(along, now) ?: along
        }
    }

    /** The levels shown before leaving, when they were made for this route with the real level. */
    internal fun seenBeforeLeaving(route: RouteCorridor): (Boolean) -> Double? {
        val legs = lastCheck?.legs.orEmpty()
        val isSame = legs.isNotEmpty() && TripPreparation.sameRoute(legs.last().endKm, route.lengthKm)
        if (!isSame || assumeFullFor != null && assumeFullFor == finish()) return { null }
        return { atStop -> (if (atStop) legs.first() else legs.last()).socArrival }
    }

    /** VoltNav's own stop about to be put on the route followed. */
    internal fun planned(stop: ChargeStop) {
        val station = stop.stationOnRoute.station
        autos = autos.filterNot { it.id == station.id } + Auto(station.lat, station.lon, stop)
    }

    private fun follow(stops: List<ChargeStop>) {
        autos = autos.map { auto ->
            stops.firstOrNull { it.stationOnRoute.station.id == auto.id }
                ?.let { Auto(auto.latitude, auto.longitude, it) } ?: auto
        }
        lastCheck = null
        changed()
    }

    // The trip taken up again

    /** The chargers chosen or taken off come back, and the stops are checked instead of a new plan. */
    internal fun resumeFrom(trip: TripSnapshot, level: ResumeLevelHold) {
        keepChoices(trip)
        routes.forget()
        resuming = trip
        levelHold = TripKey.place(trip.destination.lat, trip.destination.lon) to level
    }

    internal fun keepChoices(trip: TripSnapshot) {
        choices.restore(TripKey.place(trip.destination.lat, trip.destination.lon), trip.pinnedIds, trip.excludedIds)
        keepChoices()
    }

    internal fun forgetChoices() {
        choices.forDestination(null, null, clock())
        choicesFile.delete()
        resuming = null
        levelHold = null
    }

    /** Chargers kept and taken off for this destination. */
    internal fun choicesFor(latitude: Double, longitude: Double): Pair<List<String>, List<String>> {
        if (choices.destination != TripKey.place(latitude, longitude)) return emptyList<String>() to emptyList()
        return choices.pinned.toList() to choices.excluded.toList()
    }

    /** The charger planned at a stop; from the kept trip as long as nothing is planned. */
    internal fun stationAt(p: PhonePoint): String? = auto(p)?.id
        ?: resuming?.stops?.firstOrNull { near(it.lat, it.lon, p.latitude, p.longitude) }?.chargeId

    /** The stops of the trip all still on the route are checked from here; else it is planned again. */
    private fun checkResumed(gen: Int, corridor: RouteCorridor, soc: Double, trip: TripSnapshot) {
        val index = chargers ?: return
        val driveS = corridor.segments.sumOf { if (it.speedKmh > 0) it.lengthKm / it.speedKmh * S_PER_H else 0.0 }
        map.background {
            val plan = ResumedStops.plan(trip, corridor.stationsAlong(index.index), driveS)
            map.main {
                if (stillAsked(gen)) {
                    if (plan == null) {
                        plan(gen, corridor, soc, prep.prefs)
                    } else {
                        autos = plan.stops.map { Auto(it.stationOnRoute.station.lat, it.stationOnRoute.station.lon, it) }
                        lastPlan = plan
                        lastCheck = null
                        if (prep.planned(gen, plan, accepted = true)) check(gen, corridor, accepted = true)
                    }
                    changed()
                }
            }
        }
    }

    // Route points

    private fun points() = map.points()

    internal fun finish(): String? =
        points().lastOrNull()?.takeIf { it.kind == PhonePointKind.FINISH }?.let { TripKey.place(it.latitude, it.longitude) }

    private val Auto.id get() = stop.stationOnRoute.station.id

    /** One place for the route, which the router refuses to build through twice. */
    private fun near(lat1: Double, lon1: Double, lat2: Double, lon2: Double) =
        kmBetween(lat1, lon1, lat2, lon2) <= SAME_PLACE_KM

    /** The charge planned at [p]: VoltNav's own stop, or a stop of the driver at the same charger. */
    private fun auto(p: PhonePoint): Auto? = autos.firstOrNull { near(it.latitude, it.longitude, p.latitude, p.longitude) }

    private fun isOwn(p: PhonePoint): Boolean = p.kind == PhonePointKind.STOP &&
        chargersChosen.none { (lat, lon) -> near(lat, lon, p.latitude, p.longitude) } &&
        // Without what was planned (a route from before the app was closed), the title tells.
        (auto(p)?.let { isAdded(it) } ?: (autos.isEmpty() && ChargingStopMarks.isChargingStop(p.title)))

    private fun isStop(p: PhonePoint) = p.kind == PhonePointKind.STOP && (auto(p) != null || isOwn(p))

    /** Stations of the plan that are also the driver's own stops: charged at, never taken off. */
    private var atDriverStops = emptySet<String>()

    private fun isAdded(a: Auto) = a.id !in atDriverStops

    private fun ownAhead() = points().filter { !it.passed && isOwn(it) }

    private fun driverStops() = points().filter { it.kind == PhonePointKind.STOP && !isOwn(it) }

    internal fun hasDriverStops(): Boolean = driverStops().isNotEmpty()

    /** Stops a check never takes off. */
    private fun driverStop(): (ChargeStop) -> Boolean {
        val theirs = driverStops().filterNot { it.passed }
        val pinned = choices.pinned.toSet()
        return { stop ->
            val s = stop.stationOnRoute.station
            s.id in pinned || theirs.any { near(it.latitude, it.longitude, s.lat, s.lon) }
        }
    }

    private fun asked(): TripRequest? {
        val points = points()
        if (points.size < 2) return null
        val (start, finish) = points.first() to points.last()
        return TripRequest(
            start = TripKey.startPlace(start.latitude, start.longitude),
            finish = TripKey.place(finish.latitude, finish.longitude),
            userStops = driverStops().map { TripKey.place(it.latitude, it.longitude) },
            vehicleId = phone.selected?.id,
            routing = map.roadChoice(),
        )
    }

    private fun stillAsked(gen: Int) = prep.answers(gen, asked())

    internal fun isAsked(): Boolean = stillAsked(prep.state.generation)

    internal fun isCurrent(gen: Int): Boolean = prep.isCurrent(gen)

    // The cycle

    /** The router answered: the route is already the one of [VoltPhone.routeBuilt]. */
    fun routeBuilt() {
        val corridor = phone.route
        routes.routeBuilt(found = corridor != null)
        if (!applies() || corridor == null) {
            pendingVariant = null
            if (!phone.isNavigating) prep.reset()
            return changed()
        }
        chargersChosen = chargersChosen.filter { (lat, lon) ->
            points().any { it.kind == PhonePointKind.STOP && near(it.latitude, it.longitude, lat, lon) }
        }
        val own = ownAhead().map { TripKey.place(it.latitude, it.longitude) }
        val gen = prep.state.generation
        val waiting = expected.takeIf { stillAsked(gen) }
        expected = null
        when {
            waiting != null && prep.state is PrepState.Finalizing && own == waiting -> check(gen, corridor)

            waiting?.isEmpty() == true && own.isEmpty() && prep.stopsCleared(gen) -> {
                level()?.let { planRoutes(gen, it, isDirect = true) }
                settleWithoutStops(gen, corridor)
            }

            // Built again by this choice, and answered by another call.
            selectPending() -> return

            // The chargers were chosen on the older roads, and hide the other routes.
            resuming == null && own.isNotEmpty() && roadsChanged() -> apply(emptyList())

            else -> start(corridor, own.isNotEmpty())
        }
        changed()
    }

    /**
     * No route. [needsMaps]: the way through the chargers crosses a region whose map is not there. The app offers it,
     * and the trip is planned meanwhile without these chargers, never left waiting. True when another route follows:
     * false, this trip has none.
     */
    fun routeFailed(needsMaps: Boolean): Boolean {
        routes.routeBuilt(found = false)
        pendingVariant = null
        if (!applies()) return false
        val gen = prep.state.generation
        val stale = prep.key != null && !stillAsked(gen)
        val finalizing = (prep.state as? PrepState.Finalizing).takeUnless { stale }
        expected = null
        when {
            finalizing == null && (needsMaps || ownAhead().isEmpty() || strippedFor == gen) -> return false

            finalizing == null -> {
                // A road option changed under a ready plan: once, again without VoltNav's stops.
                strippedFor = gen
                apply(emptyList())
            }

            !needsMaps && repairedFor !== finalizing.plan -> {
                repairedFor = finalizing.plan
                apply(finalizing.plan.stops)
            }

            else -> leaveOutOrGiveUp(gen, finalizing.plan)
        }
        changed()
        return true
    }

    /** The level, the car or a preference changed: planned again on the route already built. */
    internal fun inputsChanged() {
        if (!applies()) return
        val corridor = planCorridor.takeIf { prep.key != null } ?: phone.route ?: return
        start(corridor, ownAhead().isNotEmpty())
        changed()
    }

    /** The route is gone, or the guidance starts. */
    internal fun closed(navigating: Boolean) {
        if (!navigating) {
            assumeFullFor = null
            autos = emptyList()
            atDriverStops = emptySet()
            chargersChosen = emptyList()
            pendingVariant = null
            routes.closed()
        }
        expected = null
        prep.reset()
        changed()
    }

    // The other routes

    /** They come after the first one, whose own plan is not redone. */
    internal fun variantsReady() {
        val soc = level() ?: return
        if (isAsked()) planRoutes(prep.state.generation, soc, isDirect = true)
    }

    private fun planRoutes(gen: Int, soc: Double, isDirect: Boolean) {
        val index = chargers ?: return
        val excluded = choices.excluded.toSet()
        val known = reports
        val now = clock()
        routes.refresh(gen, soc, profile(), priced(prep.configured), isDirect) { corridor ->
            val all = corridor.stationsAlong(index.index).filterNot { it.station.id in excluded }
            known?.mark(all, now) ?: all
        }
    }

    /**
     * Makes a route of the trip the one shown. With chargers on the way the router keeps the choice for its next build:
     * the trip is planned on the [roads] of the route, then built once. When it can not, the chargers are taken off first.
     */
    internal fun take(variant: Int, roads: RouteCorridor?) {
        val isDirect = ownAhead().isEmpty()
        if ((isDirect || roads != null) && map.selectVariant(variant)) {
            if (!isDirect && roads != null) {
                expected = null
                start(roads, false)
                changed()
            }
            return
        }
        pendingVariant = asked()?.let { it to variant }
        ownAhead().map { it.index }.sortedDescending().forEach(map::removeStop)
        autos = emptyList()
        atDriverStops = emptySet()
        rebuild()
    }

    private fun selectPending(): Boolean {
        val (trip, variant) = pendingVariant ?: return false
        pendingVariant = null
        // Already the route built: it is planned as it is.
        if (routes.isActive(variant)) return false
        return asked()?.sameTripAs(trip) == true && map.selectVariant(variant)
    }

    private fun roadsChanged(): Boolean {
        val asked = asked() ?: return false
        val before = prep.key ?: return false
        return before.finish == asked.finish && before.routing != asked.routing
    }

    private fun changed() {
        if (applies()) routes.judge(prep.state, planCorridor?.lengthKm, finish())
        routes.changed()
        onChange?.invoke()
    }

    private fun battery(finish: String?): BatteryInput {
        val now = VoltVehicle.snapshot(nowMs = clock())
        val isFull = finish != null && finish == assumeFullFor
        val held = levelHold?.takeIf { it.first == finish && !isFull }?.second?.input(now.battery, now.usable, clock())
        return held ?: BatteryInput.choose(now.battery, now.usable, isFull)
    }

    private fun level(): Double? = (battery(finish()) as? BatteryInput.Use)?.socPercent

    private fun profile() = planProfile ?: VoltVehicle.planningProfile(clock())

    internal fun pricing(vehicle: GarageVehicle?): ChargePricing {
        val tariffs = chargers?.tariffs
        return ChargePricing(
            tariffOf = { station, minute -> tariffs?.tariff(station.id, minute) },
            fallback = vehicle?.tariffs ?: EnergyTariffs(),
            prefs = vehicle?.chargeChoice ?: ChargeChoicePrefs(),
            usualOf = { tariffs?.usual(it.id, it.maxPowerKw) },
        )
    }

    internal fun priced(prefs: PlannerPreferences) =
        prefs.copy(pricing = pricing(phone.selected)).leavingAt(localTime(map.minuteOfWeek()))

    private fun start(corridor: RouteCorridor, hasOwnStops: Boolean) {
        val asked = asked() ?: return
        val vehicle = phone.selected ?: return
        val from = points().first().let { it.latitude to it.longitude }
        if (choices.forDestination(asked.finish, savedChoices(), clock(), from)) {
            replacement = null
            reverted = false
            resuming = null
            routes.forget()
            if (assumeFullFor != asked.finish) assumeFullFor = null
        }
        resuming?.remainingKm?.let { phone.wayDriven(it - corridor.lengthKm) }
        val battery = battery(asked.finish)
        val use = battery as? BatteryInput.Use
        if (use != null) stay?.prepare(corridor, use.socPercent)
        val key = TripKey(
            asked.start, asked.finish, asked.userStops, asked.vehicleId,
            VoltVehicle.profile.usableCapacityKwh, use?.socPercent?.roundToInt(), use?.origin, asked.routing, 0,
            PlannerPreferences.of(vehicle.chargeChoice)
                .copy(keepLastTopUp = topUpAnswer?.takeIf { it.first == asked.finish }?.second)
                .let { stay?.applied(it, asked.finish) ?: it }
                .startingFrom(VoltVehicle.freshBattery(clock()).takeUnless { use == null || use.assumedFull }),
            "${chargers?.date}/${chargers?.tariffs?.generated}/${reports?.readAtMs}",
        )
        if (key == prep.key && isSettled(corridor, hasOwnStops)) return
        val gen = prep.request(key)
        routes.requested(gen, key)
        firstCharger = null
        planCorridor = corridor
        VoltVehicle.setDeparture(clock())
        val profile = VoltVehicle.planningProfile(clock())
        planProfile = profile
        val kwh = VoltVehicle.planningEstimator(clock()).routeKwh(corridor.segments)
        val reaches = use?.let {
            it.socPercent - kwh / profile.usableCapacityKwh * 100 >= key.prefs.arrivalMinSocPercent
        }
        prep.routeBuilt(gen, battery, reaches)
        if (use == null || !prep.stationsFor(gen, data)) return
        val trip = resuming
        resuming = null
        if (trip != null && hasOwnStops) return checkResumed(gen, corridor, use.socPercent, trip)
        plan(gen, corridor, use.socPercent, prep.prefs)
        planRoutes(gen, use.socPercent, isDirect = !hasOwnStops)
    }

    private fun isSettled(corridor: RouteCorridor, hasOwnStops: Boolean): Boolean {
        val planned = planCorridor?.lengthKm ?: corridor.lengthKm
        if (!hasOwnStops && !TripPreparation.sameRoute(planned, corridor.lengthKm)) return false
        return when (val state = prep.state) {
            is PrepState.Ready -> onRouteAsPlanned(state.plan?.stops.orEmpty(), hasOwnStops)
            is PrepState.Unreachable -> !hasOwnStops
            else -> false
        }
    }

    private fun onRouteAsPlanned(stops: List<ChargeStop>, hasOwnStops: Boolean): Boolean =
        hasOwnStops == stops.any { it.stationOnRoute.station.id !in atDriverStops } &&
            stopPoints(stops) != null && chargesAhead() == stops.size

    private fun plan(gen: Int, corridor: RouteCorridor, soc: Double, prefs: PlannerPreferences) {
        val index = chargers ?: return
        planCorridor = corridor
        val profile = profile()
        val estimator = VoltVehicle.planningEstimator(clock())
        val excluded = choices.excluded.toSet()
        val refused = prep.refused
        val ends = points().let { it.first() to it.last() }
        val along = corridor.stationsAlong(index.index)
        if (choices.dropPinnedNotAhead(along.map { it.station.id }.toSet()).isNotEmpty()) keepChoices()
        val pinned = choices.pinned.toSet()
        val priced = priced(prefs).copy(pinnedStationIds = pinned)
        val known = reports
        val now = clock()
        map.background {
            val planner = EVRoutePlanner(profile, estimator)
            fun planAmong(stations: List<StationOnRoute>) = planner.plan(corridor.segments, soc, stations, priced)
            fun planWith(candidates: List<StationOnRoute>): Pair<ChargePlan, List<String>> {
                // A charger the router found no way to is only kept when the trip needs it.
                val reachable = StationAccess.reachable(candidates, pinned)
                val all = reachable.filterNot { it.station.id in excluded }
                val stations = known?.mark(all, now) ?: all
                // A report can be wrong: it never makes the trip impossible.
                val first = planAmong(stations).takeIf { it.feasible || stations == all } ?: planAmong(all)
                val chosen = ExclusionRescue.choose(first, excluded, refused) { never ->
                    planAmong(reachable.filterNot { it.station.id in never })
                }
                if (chosen.first.feasible || reachable.size == candidates.size) return chosen
                return ExclusionRescue.choose(
                    planAmong(candidates.filterNot { it.station.id in excluded }),
                    excluded,
                    refused,
                ) { never -> planAmong(candidates.filterNot { it.station.id in never }) }
            }
            val asked = checked(along, StationAccess.candidates(along)) ?: along
            val (_, settled) = StationAccess.settle(
                asked,
                planWith(asked),
                stopsOf = { (plan, _) -> plan.stops.map { it.stationOnRoute } },
                ask = ::checked,
                plan = ::planWith,
            )
            val (plan, released) = settled
            val rescue = if (plan.feasible || corridor.lengthKm <= 0) {
                null
            } else {
                val (from, to) = ends
                val near = index.index.stationsNear(from.latitude, from.longitude, FirstCharger.SEARCH_RADIUS_KM)
                    .filterNot { it.id in refused.alone }
                val kwhPerKm = estimator.routeKwh(corridor.segments) / corridor.lengthKm
                FirstCharger.pick(
                    near, from.latitude to from.longitude, to.latitude to to.longitude, soc, profile, kwhPerKm,
                )
            }
            map.main {
                // Too late when the trip changed or was closed meanwhile.
                if (stillAsked(gen)) {
                    if (choices.release(released).isNotEmpty()) keepChoices()
                    firstCharger = rescue
                    planned(gen, plan)
                    changed()
                }
            }
        }
    }

    /** Background: [along] with what the router says of [asked]; null when there is nothing to ask. */
    internal fun checked(along: List<StationOnRoute>, asked: List<StationOnRoute>): List<StationOnRoute>? {
        if (asked.isEmpty()) return null
        val flat = map.access(StationAccess.encode(asked), StationAccess.BUDGET_S, StationAccess.BUDGET_S + WAIT_MARGIN_S)
        return StationAccess.apply(along, StationAccess.decode(asked, flat), asked.map { it.station.id }.toSet())
    }

    private fun planned(gen: Int, plan: ChargePlan) {
        if (!plan.feasible && revert(neverAgain = false)) {
            planAgain(gen)
            return
        }
        lastPlan = plan
        lastCheck = null
        when {
            prep.planned(gen, plan) -> apply(plan.stops)

            ownAhead().isNotEmpty() -> {
                // The stops of an older plan never stay on the route.
                if (plan.feasible) prep.clearingStops(gen)
                apply(emptyList())
            }

            plan.feasible -> phone.route?.let { settleWithoutStops(gen, it) }
        }
    }

    private fun planAgain(gen: Int): Boolean {
        val corridor = planCorridor ?: return false
        val soc = level() ?: return false
        plan(gen, corridor, soc, prep.prefs)
        return true
    }

    /** The charger the driver chose leaves no trip: the one it replaced is back, and it is said. */
    private fun revert(neverAgain: Boolean): Boolean {
        val (oldId, newId) = replacement ?: return false
        replacement = null
        choices.revert(oldId, newId)
        if (neverAgain) choices.exclude(newId)
        keepChoices()
        reverted = true
        return planCorridor != null && level() != null
    }

    /** @param accepted the stops are those of a trip taken up, not of a new plan. */
    private fun check(gen: Int, corridor: RouteCorridor, accepted: Boolean = false) {
        val plan = lastPlan ?: return
        val soc = level() ?: return start(corridor, true)
        val points = stopPoints(plan.stops) ?: return leaveOutOrGiveUp(gen, plan)
        val placed = corridor.kmOfStops(points.map { it.latitude to it.longitude })
        if (placed != null && leftOutBadDetours(gen, corridor, plan, placed)) return
        val km = placed ?: plan.stops.map { it.stationOnRoute.routeKm }
        val estimator = VoltVehicle.planningEstimator(clock())
        val pruned = StopPruning.prune(
            corridor.segments, km, plan.stops, soc, profile(), estimator, prep.prefs, driverStop(),
        )
        if (pruned.changed && prep.canPrune(gen)) {
            val lighter = StopPruning.planWithout(plan, pruned, prep.prefs)
            if (prep.pruned(gen, lighter)) {
                lastPlan = lighter
                lastCheck = null
                return apply(lighter.stops)
            }
        }
        val stops = pruned.onRouteOf(plan.stops)
        val result = PlanCheck.run(corridor.segments, km, stops, soc, profile(), estimator, prep.prefs)
        lastCheck = result
        val other = TripPreparation.onOtherRoad(planCorridor?.lengthKm, plan, corridor.lengthKm)
        if (prep.checked(gen, result, other, accepted)) {
            plan(gen, planCorridor.takeUnless { other } ?: corridor, soc, prep.prefs)
        } else if (isReady) {
            routes.settle(gen, result, profile(), prep.configured, driverStop())
        }
    }

    private fun settleWithoutStops(gen: Int, corridor: RouteCorridor) {
        val soc = level() ?: return
        val planned = planCorridor
        val estimator = VoltVehicle.planningEstimator(clock())
        val check =
            PlanCheck.run(corridor.segments, emptyList(), emptyList(), soc, profile(), estimator, prep.prefs)
        lastCheck = check
        val same = planned == null || TripPreparation.sameRoute(planned.lengthKm, corridor.lengthKm)
        if (prep.settledWithoutStops(gen, check, same)) {
            plan(gen, corridor, soc, prep.prefs)
        } else if (isReady) {
            routes.settle(gen, check, profile(), prep.configured) { false }
        }
    }

    /** The real way to a charger is far longer than estimated (other carriageway): planned again without it. */
    private fun leftOutBadDetours(gen: Int, corridor: RouteCorridor, plan: ChargePlan, placed: List<Double>): Boolean {
        val base = planCorridor ?: return false
        if (!prep.detourCheckAllowed(gen)) return false
        val detours =
            RoadDetours.perStop(plan.stops.map { it.stationOnRoute.routeKm }, placed, base.lengthKm, corridor.lengthKm)
        val bad = RoadDetours.excessive(detours, plan.stops.map { it.stationOnRoute.detourKm })
            .map { plan.stops[it].stationOnRoute.station.id }.filterNot { it in choices.pinned }
        if (bad.isEmpty()) return false
        prep.detourReplanned(gen)
        bad.forEach(choices::exclude)
        keepChoices()
        prep.replanning(gen)
        return planAgain(gen)
    }

    private fun leaveOutOrGiveUp(gen: Int, plan: ChargePlan) {
        if (!refusedReplacement(gen, plan) && !leftOut(gen, plan)) {
            prep.buildFailed(gen)
            apply(emptyList())
        }
    }

    private fun refusedReplacement(gen: Int, plan: ChargePlan): Boolean {
        val newId = replacement?.second ?: return false
        if (plan.stops.none { it.stationOnRoute.station.id == newId }) return false
        return prep.leaveOutUnreachable(gen) && revert(neverAgain = true) && planAgain(gen)
    }

    private fun leftOut(gen: Int, plan: ChargePlan): Boolean {
        val suspect = UnreachableStop.suspect(plan.stops, prep.refused, driverStop()) ?: return false
        if (planCorridor == null || level() == null || !prep.leaveOutUnreachable(gen)) return false
        val ids = plan.stops.map { it.stationOnRoute.station.id }
        choices.exclude(ids.firstOrNull { it in choices.excluded } ?: ids[suspect])
        keepChoices()
        return planAgain(gen)
    }

    /** The point of each planned stop, null when one is not on the route. */
    private fun stopPoints(stops: List<ChargeStop>): List<PhonePoint>? {
        val ahead = points().filter { it.kind == PhonePointKind.STOP && !it.passed }
        return stops.map { s ->
            val station = s.stationOnRoute.station
            ahead.firstOrNull { near(it.latitude, it.longitude, station.lat, station.lon) } ?: return null
        }
    }

    internal fun view(stop: ChargeStop) = PhoneStop(
        stop,
        stop.stationOnRoute.routeKm.roundToInt(),
        stop.arrivalSocPercent.roundToInt(),
        stop.departureSocPercent.roundToInt(),
        stop.chargeTimeS,
        profile().usableCapacityKwh,
        null,
        PhoneReport(StatusShown.NotChecked, clock()),
        null,
        false,
    )

    /** Puts [stops] in place of VoltNav's own still ahead, the driver's stay, and builds once. */
    private fun apply(stops: List<ChargeStop>) {
        ownAhead().map { it.index }.sortedDescending().forEach(map::removeStop)
        val theirs = driverStops()
        val taken = points().map { it.latitude to it.longitude }.toMutableList()
        val placed = ArrayList<ChargeStop>()
        val shared = HashSet<String>()
        for (stop in stops) {
            val s = stop.stationOnRoute.station
            // Never two points at one place: the router refuses such a route.
            when {
                theirs.any { near(it.latitude, it.longitude, s.lat, s.lon) } -> shared += s.id

                taken.none { (lat, lon) -> near(lat, lon, s.lat, s.lon) } -> {
                    taken += s.lat to s.lon
                    placed += stop
                }

                else -> choices.exclude(s.id)
            }
        }
        autos = stops.filter { it.stationOnRoute.station.id in shared || it in placed }
            .map { Auto(it.stationOnRoute.station.lat, it.stationOnRoute.station.lon, it) }
        atDriverStops = shared
        placed.forEach { map.addStop(view(it)) }
        rebuild()
        expected = ownAhead().map { TripKey.place(it.latitude, it.longitude) }
    }

    private fun rebuild() {
        expected = null
        map.build()
    }

    private fun savedChoices(): String? = choicesFile.takeIf { it.isFile }?.readText()

    private fun keepChoices() {
        choicesFile.writeText(choices.encode(clock()).orEmpty())
        phone.tripChanges()
    }

    companion object {
        /** How the title of a stop put by VoltNav begins, on both phones. */
        const val MARK = ChargingStopMarks.TITLE_PREFIX
        private const val SAME_PLACE_KM = 0.03
        private const val WAIT_MARGIN_S = 1.0
        private const val MAX_ACCESS_CHECKS = 3

        /** At 100 km/h, to tell a stop too far ahead for a report. */
        private const val S_PER_KM = 36.0
        private const val S_PER_H = 3600.0
    }
}

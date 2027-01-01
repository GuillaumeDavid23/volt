package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.ArrivalEstimate
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DrivingDetector
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.PriorityVehicleDataProvider
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.SocEstimator
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.RouteCostQuote
import fr.hexoria.volt.ev.cost.RouteFacts
import fr.hexoria.volt.ev.energy.EnergyEngine
import fr.hexoria.volt.ev.energy.EnergyParamsCatalog
import fr.hexoria.volt.ev.energy.FuelModel
import fr.hexoria.volt.ev.energy.FuelUse
import fr.hexoria.volt.ev.energy.HeaterKind
import fr.hexoria.volt.ev.energy.MissingFigure
import fr.hexoria.volt.ev.energy.RefuelNeed
import fr.hexoria.volt.ev.RouteAheadSource
import fr.hexoria.volt.ev.energy.TripEnergyOutlook
import fr.hexoria.volt.ev.energy.TripEnergyPlanner
import fr.hexoria.volt.ev.energy.TripMemory
import fr.hexoria.volt.ev.energy.TripTarget
import fr.hexoria.volt.ev.garage.CatalogChoice
import fr.hexoria.volt.ev.garage.CatalogSource
import fr.hexoria.volt.ev.garage.DrivenStretches
import fr.hexoria.volt.ev.garage.FuelTank
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageFile
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.HybridKind
import fr.hexoria.volt.ev.garage.ManualLevels
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.garage.VehicleCatalog
import fr.hexoria.volt.ev.range.ConsumptionLearner
import fr.hexoria.volt.ev.range.LearnedConsumption
import fr.hexoria.volt.ev.range.RangeEstimator
import fr.hexoria.volt.ev.trip.ChargeSessions
import fr.hexoria.volt.ev.trip.OpenSession
import fr.hexoria.volt.ev.trip.TripKey
import fr.hexoria.volt.ev.trip.TripSnapshot
import fr.hexoria.volt.ev.ui.HomeVehicleSummary
import java.io.File
import kotlin.math.roundToInt

/** The catalogue of vehicles, slow to read: made off the main thread, then used from it. */
class PhoneCatalog(json: String) {
    private val catalog = VehicleCatalog.parse(json)
    val sources: List<CatalogSource> get() = catalog.sources

    /** Nothing typed gives VoltNav's own profiles. */
    fun search(query: String): List<PhoneChoice> = catalog.search(query).map(::PhoneChoice)
}

/**
 * Garage, battery level and energy of a route for the iPhone and CarPlay. It only puts together the classes that
 * Android uses, in the order VoltSetup, VoltGarage and VoltFuel of the Android app do: no rule of the model is here.
 *
 * Main thread only: the locks of the shared code do nothing here (docs/volt/IOS.md).
 *
 * @param folder writable directory of the app that holds the garage, in the format of Android.
 */
class VoltPhone(private val folder: String, private val clock: () -> Long) {
    constructor(folder: String) : this(folder, System::currentTimeMillis)

    private val manual = ManualVehicleDataProvider(clock)
    private val estimate = SocEstimator(
        { VoltVehicle.followedKwh(it, nowMs = clock()) },
        { VoltVehicle.profile.usableCapacityKwh },
        clock,
        rawKwhFor = { VoltVehicle.followedKwh(it, raw = true, nowMs = clock()) },
        standingKwh = { ms, at, raw -> VoltVehicle.standingKwh(ms, at, raw, clock()) },
        limits = { SocEstimator.Limits.of(VoltVehicle.profile) },
    )
    private val weather = PhoneWeather(File(folder, "volt_weather_cache.txt"), clock)
    private val learner = ConsumptionLearner(
        { VoltVehicle.profile.usableCapacityKwh },
        weather::here,
    ) { learned -> learningFor?.let { recordLearning(it, learned) } }
    private var learningFor: String? = null
    private val motion = DrivingDetector()
    private val stretches = DrivenStretches(::burnt)

    private var garage: Garage = GarageFile.read(file(GarageFile.FILE_NAME))
    private var corridor: RouteCorridor? = null
    private var navigating = false

    /** Where the last route ends, as [TripKey.place]. */
    private var destination: String? = null
    private var charging: PhoneCharging? = null
    private var resume: PhoneResume? = null
    private var charge: PhoneCharge? = null
    private var traffic: PhoneTraffic? = null
    private var assist: PhoneAssist? = null
    private var alerts: PhoneAlerts? = null
    private var enRoute: PhoneEnRoute? = null
    private var enRouteFuel: PhoneEnRouteFuel? = null
    private var tripNotes: PhoneTripNotes? = null
    private var announcer: PhoneAnnouncer? = null
    private var tripKm = 0.0
    private var estimateSavedAtMs = 0L

    /** Called when the garage or the level changed, whoever asked for it. */
    var onChange: (() -> Unit)? = null

    init {
        manual.restoreFrom(read(LEVEL_FILE))
        garage.selectedId?.let { id ->
            levels().run { estimateAfterRestart(id, manual.lastBattery, clock())?.let { estimate.resume(it, seenAt(id)) } }
        }
        // From the typed level on, not once it expired: closed before that, the trip would come back without a level.
        estimate.addListener { _, battery -> if (battery?.origin == DataOrigin.ESTIMATED) keepEstimate() }
        VoltVehicle.routeAhead = RouteAheadSource { remainingKm ->
            corridor?.takeIf { navigating }?.segmentsAhead(remainingKm)
        }
        VoltVehicle.routeLengthKm = { corridor?.lengthKm }
        rememberTrip()
        start()
    }

    internal val selected: GarageVehicle? get() = garage.selected
    internal val route: RouteCorridor? get() = corridor
    internal val isNavigating: Boolean get() = navigating
    internal val now: Long get() = clock()

    /** The charges of the trips, on the route of [map]. */
    fun chargingOn(map: PhoneMap): PhoneCharging = PhoneCharging(this, map, folder, clock).also { charging = it }

    /** What follows the arrival, for the plans of [charging]. */
    fun stayOn(map: PhoneMap, charging: PhoneCharging, places: PhonePlaces): PhoneStay =
        PhoneStay(this, map, charging, places, folder, clock).also { charging.stay = it }

    /** The charge under way, and the questions on the level after a stop. */
    fun chargeOn(map: PhoneMap, charging: PhoneCharging): PhoneCharge =
        PhoneCharge(this, map, charging, folder, clock).also { charge = it }

    /** The fuel stops of the trips, on the same route. */
    fun refuelOn(map: PhoneMap): PhoneRefuel = PhoneRefuel(this, map, folder, clock)

    /** The nearest chargers and fuel stations, from the files of both. */
    fun nearestOn(map: PhoneMap, charging: PhoneCharging, refuel: PhoneRefuel): PhoneNearest =
        PhoneNearest(this, map, charging, refuel)

    /** The trip kept while the app is closed. */
    fun resumeOn(map: PhoneMap, charging: PhoneCharging, trips: PhoneTripMap): PhoneResume =
        PhoneResume(this, map, charging, trips, folder, clock).also { resume = it }

    /** The events of the roads. */
    fun trafficOn(map: PhoneMap, roads: PhoneTrafficMap): PhoneTraffic =
        PhoneTraffic(map, roads, folder, clock).also { traffic = it }

    /** The danger zones and the speed warnings of the guidance. */
    fun assistOn(map: PhoneAssistMap, speaker: PhoneSpeaker): PhoneAssist =
        PhoneAssist(map, announcer(speaker), clock).also { assist = it }

    /** The alerts of the guidance, said by the same voice. */
    fun alertsOn(map: PhoneMap, speaker: PhoneSpeaker): PhoneAlerts =
        PhoneAlerts(this, map, announcer(speaker), clock).also { alerts = it }

    /** The charges proposed while driving, said by the same voice. */
    fun enRouteOn(map: PhoneMap, charging: PhoneCharging, adder: PhoneStopAdder, speaker: PhoneSpeaker): PhoneEnRoute =
        PhoneEnRoute(this, map, charging, adder, PhoneStopQueue(this, map, adder, clock), announcer(speaker), clock)
            .also { enRoute = it }

    /** The same for a car with a tank; its stops are added by the queue of [charges]. */
    fun enRouteFuelOn(
        map: PhoneMap,
        refuel: PhoneRefuel,
        charges: PhoneEnRoute,
        adder: PhoneStopAdder,
        speaker: PhoneSpeaker,
    ): PhoneEnRouteFuel = PhoneEnRouteFuel(this, map, refuel, adder, charges.queue, announcer(speaker), clock)
        .also { enRouteFuel = it }

    /** The reports of a tester. */
    fun reportsOn(map: PhoneMap, testers: PhoneTesters): PhoneTesterReports =
        PhoneTesterReports(this, testers, map, clock)

    /** What the driver says of a trip once it is over. */
    fun notesOn(testers: PhoneTesters): PhoneTripNotes =
        PhoneTripNotes(this, testers, folder, clock).also { tripNotes = it }

    private fun announcer(speaker: PhoneSpeaker) =
        announcer ?: PhoneAnnouncer(speaker, clock).also { announcer = it }

    /** The chargers, the car or the level of the trip changed. */
    internal fun tripChanges() {
        resume?.changed()
    }

    /** The open charge, when it belongs to [trip]. */
    internal fun chargeOf(trip: TripSnapshot): ChargeSession? =
        charge?.takeIf { trip.charging && ChargeSessions.belongsTo(it.openSession, trip) }?.session

    /** As the router displays it, null before it does. */
    internal fun wayDriven(km: Double) = estimate.wayDriven(km)

    internal val awaitsWay: Boolean get() = estimate.awaitsWay

    internal fun remainingKm(): Double? = resume?.remainingKm

    internal val isAtCharge: Boolean get() = charge?.isAtCharge == true

    internal fun liveTripId(): String? = resume?.liveTripId()

    /** Changes of the route since the start of the guidance, null out of it. */
    internal val recalculations: Int? get() = tripNotes?.recalculations

    internal fun charged(session: ChargeSession, tripId: String?) {
        tripNotes?.charged(session.startMs, tripId)
    }

    internal fun chargeChanged(started: Boolean, session: OpenSession) {
        resume?.charging(started, session)
    }

    /** What the engine takes on the route, when the tank does not lead to its end with the reserve. */
    internal fun fuelToAdd(): FuelUse? {
        val vehicle = garage.selected?.takeIf { it.powertrain.burnsFuel } ?: return null
        val route = corridor ?: return null
        return outlook(vehicle, route.segments).fuel?.takeIf { it.refuel == RefuelNeed.NEEDED }
    }

    /** What the engine takes on the [remainingKm] of the guidance. */
    internal fun fuelAhead(remainingKm: Double): FuelUse? {
        val vehicle = garage.selected?.takeIf { it.powertrain.burnsFuel } ?: return null
        return corridor?.let { outlook(vehicle, it.segmentsAhead(remainingKm)).fuel }
    }

    private fun outlook(vehicle: GarageVehicle, road: List<RouteSegment>): TripEnergyOutlook {
        val battery = VoltVehicle.freshBattery(clock())?.socPercent.takeIf { vehicle.batteryProfile() != null }
        return planner(vehicle).outlook(road, tank(vehicle.id).level(), battery)
    }

    /** What a car with an engine takes on a route, null while its consumption is missing. */
    internal fun routeCost(facts: RouteFacts, route: RouteCorridor?): Money? {
        val vehicle = garage.selected?.takeIf { it.powertrain.burnsFuel } ?: return null
        val outlook = route?.let { outlook(vehicle, it.segments) } ?: return null
        val whole = vehicle.powertrain == Powertrain.PLUG_IN_HYBRID
        if (whole || MissingFigure.CONSUMPTION in outlook.missing) return outlook.cost
        val liters = outlook.fuel?.let { Sourced.estimated(it.averageL100km) }
        return RouteCostQuote.fuel(facts, liters, vehicle.tariffs)?.energy
    }

    // Garage

    /** The active vehicle first, as on Android. */
    val vehicles: List<PhoneVehicle>
        get() = garage.vehicles.sortedByDescending { it.id == garage.selectedId }.map(::view)

    val activeVehicle: PhoneVehicle? get() = garage.selected?.let(::view)

    private fun view(v: GarageVehicle) =
        PhoneVehicle(v, v.id == garage.selectedId, if (v.powertrain.burnsFuel) tank(v.id).level() else null)

    fun add(choice: PhoneChoice, id: String) = update {
        it.put(
            when (val c = choice.choice) {
                is CatalogChoice.Curated -> GarageVehicle.fromProfile(c.profile, id)
                is CatalogChoice.Open -> VehicleCatalog.toVehicle(c.entry, id)
            },
        )
    }

    /** A car typed by hand. An electric one needs [PhoneFigures.usableKwh]; the form checked it. */
    fun addTyped(id: String, name: String, powertrain: Powertrain, fuel: FuelType, figures: PhoneFigures) = update {
        val kwh = figures[PhoneField.USABLE_KWH]
        val liters = figures[PhoneField.LITERS_PER_100KM]
        it.put(
            when (powertrain) {
                Powertrain.ELECTRIC ->
                    GarageEntries.manualElectric(id, name, requireNotNull(kwh), figures.whKm, figures[PhoneField.DC_KW])

                Powertrain.PLUG_IN_HYBRID -> GarageEntries.manualPlugIn(id, name, fuel, kwh, liters)

                Powertrain.DIESEL -> GarageEntries.manualFuel(id, name, powertrain, FuelType.DIESEL, liters)

                else -> GarageEntries.manualFuel(id, name, powertrain, fuel, liters)
            }.corrected(tankLiters = figures[PhoneField.TANK_LITERS]),
        )
    }

    /** What the driver typed becomes theirs, the other figures keep their source. A null fuel or hybrid stays. */
    fun edit(id: String, name: String, heater: HeaterKind?, fuel: FuelType?, hybrid: HybridKind?, typed: PhoneFigures) =
        update { garage ->
            garage.edit(id) { now ->
                val named = now.copy(name = name.ifBlank { now.name }, heater = heater)
                val fixed = (fuel?.let(named::runningOn) ?: named).corrected(
                    usableKwh = typed[PhoneField.USABLE_KWH],
                    consumptionWhKm = typed.whKm,
                    maxDcKw = typed[PhoneField.DC_KW],
                    maxAcKw = typed[PhoneField.AC_KW],
                    liters100km = typed[PhoneField.LITERS_PER_100KM],
                    tankLiters = typed[PhoneField.TANK_LITERS],
                    healthPercent = typed[PhoneField.HEALTH_PERCENT],
                )
                val kind = hybrid ?: return@edit fixed
                fixed.copy(fuel = fixed.fuel?.copy(hybrid = kind.takeIf { it != HybridKind.UNKNOWN }))
            }
        }

    fun remove(id: String) {
        update { it.remove(id) }
        writeTanks(tanks() - id)
    }

    /** During guidance the app asks the driver first. */
    fun select(id: String) = update { it.select(id, navigating, confirmedWhileNavigating = true) }

    fun forgetLearning(id: String) {
        val vehicle = garage.vehicle(id) ?: return
        val cleared = vehicle.learned.cleared()
        recordLearning(id, cleared)
        if (learningFor == id) learner.reset(cleared)
    }

    private fun recordLearning(id: String, learned: LearnedConsumption) {
        save(garage.edit(id) { it.copy(learned = learned) })
        if (garage.selectedId == id) VoltVehicle.restoreLearning(learned)
    }

    private fun save(changed: Garage) {
        garage = changed
        GarageFile.write(file(GarageFile.FILE_NAME), changed)
    }

    private fun update(change: (Garage) -> Garage) {
        val before = garage
        val after = change(before)
        if (after == before) return
        val switched = before.selectedId != after.selectedId
        if (switched) {
            charge?.leavingVehicle()
            tripChanged()
        }
        save(after)
        if (switched) {
            switchLevel(before.selectedId, after.selectedId)
            charge?.vehicleChanged()
            start()
        } else if (energyOf(before) != energyOf(after)) {
            start()
        }
        inputsChanged()
    }

    private fun inputsChanged() {
        charging?.inputsChanged()
        tripChanges()
        onChange?.invoke()
    }

    private fun energyOf(g: Garage) = g.selected?.let {
        listOf(it.batteryProfile(), it.powertrain, it.heater, it.battery?.applicableHealthPercent)
    }

    /** A level typed or estimated for a vehicle stays its own, and comes back with it while it is valid. */
    private fun switchLevel(from: String?, to: String?) {
        val now = clock()
        val leaving = ManualLevels.leaving(manual.lastBattery, estimate.lastBattery, now)
        val (levels, back) = levels().switchVehicle(from, leaving, to, now)
        write(LEVELS_FILE, levels.encode(now))
        manual.clear()
        estimate.clear()
        when {
            back == null -> Unit
            back.estimated -> estimate.resume(back.asEstimate())
            else -> manual.restore(back.socPercent, back.timestampMs, back.validUntilMs)
        }
        saveManual()
    }

    /** The sources and the model of the active vehicle. */
    private fun start() {
        val vehicle = garage.selected
        val followed = GarageEntries.batteryProfile(garage, VehicleProfile.GENERIC_EV)
        manual.healthPercent = vehicle?.battery?.applicableHealthPercent
        val hub = PriorityVehicleDataProvider(listOf(manual, estimate), clock).takeIf { followed != null }
        hub?.addListener { _, battery -> battery?.let(estimate::anchor) }
        VoltVehicle.use(hub, followed ?: VoltVehicle.profile)
        val knowledge = (vehicle?.learned ?: LearnedConsumption()).forEngine(EnergyEngine.VERSION)
        val params = EnergyParamsCatalog.forProfile(VoltVehicle.profile, vehicle?.catalogId, vehicle?.heater)
        VoltVehicle.useEnergyModel(params, knowledge, vehicle?.battery?.dashboardWhKm)
        weather.publish()
        learner.reset(knowledge)
        learningFor = vehicle?.id
        // Between two levels of a plug-in hybrid the engine may have driven: nothing to learn on the battery.
        estimate.onSegment = if (vehicle == null || VoltVehicle.profile.plugInHybrid) null else learner::onSegment
    }

    // Level

    fun level(): PhoneLevel {
        val vehicle = garage.selected
        val telemetry = VoltVehicle.snapshot(nowMs = clock())
        val shown = telemetry.battery.takeIf { vehicle?.powertrain?.hasBattery != false }
        val rangeKm = telemetry.rangeKm ?: vehicle?.let(::electricKm)
        val summary = HomeVehicleSummary.of(shown, telemetry.status, rangeKm, telemetry.measured)
        return PhoneLevel(telemetry, summary, vehicle?.let(::fuelOf))
    }

    fun enterLevel(percent: Int) {
        if (charge?.pluggedIn == true) {
            estimate.charged()
            VoltVehicle.tripEnergy.afterCharge()
        }
        manual.enter(percent.toDouble())
        saveManual()
        manual.lastBattery?.let(estimate::anchor)
        charge?.levelGiven()
        inputsChanged()
    }

    internal val estimated: BatteryState? get() = estimate.lastBattery

    /** Whether [level] still helps after a few minutes of driving. */
    internal fun carriesOn(level: BatteryState): Boolean = estimate.carriesOn(level)

    /** « Toujours à 58 % ? Oui »: nothing is learned from it. */
    internal fun agree(percent: Int) = estimate.agree { enterLevel(percent) }

    /** The level after a charge nobody confirmed: an estimate, which replaces the level typed before. */
    internal fun resumeEstimate(level: BatteryState) {
        manual.clear()
        saveManual()
        VoltVehicle.tripEnergy.afterCharge()
        estimate.resume(level)
        inputsChanged()
    }

    /** A probable charge nobody confirmed: the level goes on as if the car had not charged, to be confirmed. */
    internal fun doubt() {
        estimate.doubt()
        inputsChanged()
    }

    internal fun notCharged() {
        estimate.notCharged()
        inputsChanged()
    }

    private fun saveManual() {
        val b = manual.lastBattery
        write(LEVEL_FILE, b?.let { "${it.socPercent};${it.timestampMs};${it.validUntilMs ?: ""}" }.orEmpty())
    }

    private fun ManualVehicleDataProvider.restoreFrom(text: String) {
        val f = text.split(';')
        val percent = f[0].toDoubleOrNull() ?: return
        restore(percent, f.getOrNull(1)?.toLongOrNull() ?: return, f.getOrNull(2)?.toLongOrNull())
    }

    /** What the trip showed of the consumption outlives a change of stops, and VoltNav itself, as on Android. */
    private fun rememberTrip() {
        val memories = VoltVehicle.tripMemories
        memories.last = TripMemory.decode(read(TRIP_ENERGY_FILE))
        memories.target = { garage.selectedId?.let { TripTarget(it, destination) } }
        var savedAtMs = 0L
        memories.onChange = { memory ->
            if (memory.atMs - savedAtMs !in 0..<ESTIMATE_SAVE_EVERY_MS) {
                savedAtMs = memory.atMs
                write(TRIP_ENERGY_FILE, memory.encode())
            }
        }
    }

    private fun keepEstimate() {
        val now = clock()
        val id = garage.selectedId ?: return
        if (now - estimateSavedAtMs < ESTIMATE_SAVE_EVERY_MS) return
        estimateSavedAtMs = now
        write(LEVELS_FILE, levels().leave(id, estimate.lastBattery, estimate.lastSeen).encode(now))
    }

    private fun levels() = ManualLevels.decode(read(LEVELS_FILE))

    // Fuel

    fun enterFuel(vehicleId: String, liters: Double) {
        val most = garage.vehicle(vehicleId)?.fuel?.tankLiters?.value ?: Double.MAX_VALUE
        keepTank(vehicleId, tank(vehicleId).confirmed(liters.coerceAtMost(most), Provenance.MANUAL, clock()))
        onChange?.invoke()
    }

    /** A stop at the pump, 0 for what was not typed; false when neither the litres nor the full tank's size is known. */
    fun filled(vehicleId: String, liters: Double, toFull: Boolean, odometerKm: Double): Boolean {
        val vehicle = garage.vehicle(vehicleId) ?: return false
        val size = vehicle.fuel?.tankLiters?.value
        val typed = liters.takeIf { it > 0 }
        val added = typed ?: size?.takeIf { toFull } ?: return false
        val odometer = odometerKm.takeIf { it > 0 && typed != null }
        val (tank, sample) = tank(vehicleId).filled(added, toFull, size, odometer, clock())
        keepTank(vehicleId, tank)
        sample?.takeIf { vehicle.powertrain != Powertrain.PLUG_IN_HYBRID }?.let { s ->
            update { g -> g.edit(vehicleId) { it.copy(learnedFuel = it.learnedFuel.plus(s)) } }
        }
        onChange?.invoke()
        return true
    }

    /** « Oui, plein fait »: without the size of the tank, the level is unknown again rather than guessed. */
    internal fun filledUp() {
        val vehicle = garage.selected?.takeIf { it.powertrain.burnsFuel } ?: return
        if (filled(vehicle.id, 0.0, toFull = true, odometerKm = 0.0)) return
        keepTank(vehicle.id, FuelTank())
        onChange?.invoke()
    }

    private fun fuelOf(vehicle: GarageVehicle): PhoneFuel? {
        if (!vehicle.powertrain.burnsFuel) return null
        val level = tank(vehicle.id).level() ?: return PhoneFuel(null, null, null)
        val percent = vehicle.fuel?.tankLiters?.value?.let { (level.value / it * 100).roundToInt().coerceIn(0, 100) }
        return PhoneFuel(PhoneFigure(level.value, level.provenance), rangeOn(vehicle, level.value), percent)
    }

    private fun planner(vehicle: GarageVehicle): TripEnergyPlanner {
        val followed = vehicle.batteryProfile() != null
        return TripEnergyPlanner(
            vehicle,
            VoltVehicle.environment,
            VoltVehicle.estimator.takeIf { followed },
            VoltVehicle.capacity(clock()).effectiveKwh.takeIf { followed },
        )
    }

    /** Range of a plug-in hybrid on its battery, on a flat road; null for another car or an unknown level. */
    private fun electricKm(vehicle: GarageVehicle): Double? {
        if (vehicle.powertrain != Powertrain.PLUG_IN_HYBRID || vehicle.batteryProfile() == null) return null
        val flat = List(MOST_ELECTRIC_KM) { RouteSegment(1.0, RangeEstimator.RANGE_SPEED_KMH) }
        return planner(vehicle).electricKm(flat, VoltVehicle.freshBattery(clock())?.socPercent)
    }

    private fun rangeOn(vehicle: GarageVehicle, liters: Double): Int? {
        val engine = FuelModel.forVehicle(vehicle) ?: return null
        val environment = VoltVehicle.environment.copy(cabinCold = false)
        val per100 = engine.liters(listOf(RouteSegment(100.0, RangeEstimator.RANGE_SPEED_KMH)), environment)
        return (liters / per100 * 100 / RANGE_STEP_KM).toInt() * RANGE_STEP_KM
    }

    private fun burnt(km: Double, speedKmh: Double) {
        val vehicle = garage.selected?.takeIf { it.powertrain.burnsFuel } ?: return
        val engine = FuelModel.forVehicle(vehicle) ?: return
        val onBattery = vehicle.powertrain == Powertrain.PLUG_IN_HYBRID &&
            TripEnergyOutlook.onBattery(VoltVehicle.freshBattery(clock())?.socPercent)
        if (onBattery) return keepTank(vehicle.id, tank(vehicle.id).drove(km, 0.0, 0.0))
        val cold = tripKm < FuelModel.WARM_UP_KM
        val environment = VoltVehicle.environment.copy(departureMs = clock(), cabinCold = cold)
        tripKm += km
        val liters = engine.liters(listOf(RouteSegment(km, speedKmh)), environment)
        val model = liters / vehicle.learnedFuel.effectiveFactor
        keepTank(vehicle.id, tank(vehicle.id).drove(km, liters, model))
    }

    private fun tripChanged() {
        stretches.flush()
        tripKm = 0.0
    }

    private var knownTanks: Map<String, FuelTank>? = null

    private fun tanks(): Map<String, FuelTank> = knownTanks ?: read(TANKS_FILE).lines().filter { '|' in it }
        .associate { it.substringBefore('|') to FuelTank.decode(it.substringAfter('|')) }.also { knownTanks = it }

    private fun tank(id: String) = tanks()[id] ?: FuelTank()

    private fun keepTank(id: String, tank: FuelTank) = writeTanks(tanks() + (id to tank))

    private fun writeTanks(tanks: Map<String, FuelTank>) {
        knownTanks = tanks
        write(TANKS_FILE, tanks.entries.joinToString("\n") { "${it.key}|${it.value.encode()}" })
    }

    // Route and guidance

    /**
     * The car route now on screen or followed: latitude, longitude, distance (m), time (s) and altitude (m, NaN when
     * unknown) of each point, as the router gives them. Null when it is gone or not a route for a car.
     */
    fun routeBuilt(flat: DoubleArray?) {
        corridor = flat?.let(RouteCorridor::fromFlat)
        if (flat != null && corridor != null) {
            destination = TripKey.place(flat[flat.size - POINT_FIELDS], flat[flat.size - POINT_FIELDS + 1])
        }
        traffic?.routeBuilt(flat)
        assist?.routeBuilt()
        enRoute?.routeBuilt()
        enRouteFuel?.routeBuilt()
        if (navigating && corridor != null) tripNotes?.recalculated()
        VoltVehicle.routeChanged(clock())
        if (!navigating) VoltVehicle.setDeparture(clock())
        if (corridor == null) charging?.closed(navigating)
    }

    fun setNavigating(active: Boolean) {
        if (navigating == active) return
        navigating = active
        tripChanged()
        VoltVehicle.setNavigating(active, clock())
        updateDriving()
        if (active) charging?.closed(true) else stopped()
        val trip = resume?.guidance(active, charge?.openSession)
        if (trip != null) charge?.settle(trip)
        if (trip != null) resume?.settled(charge?.openSession)
        if (active) tripNotes?.started(trip, corridor?.lengthKm) else tripNotes?.stopped()
    }

    private fun stopped() {
        traffic?.stopped()
        assist?.stopped()
        alerts?.stopped()
        enRoute?.stopped()
        enRouteFuel?.stopped()
    }

    /** Energy of the route being prepared; null without a vehicle, a route or the figures it takes. */
    fun trip(): PhoneTrip? {
        val vehicle = garage.selected ?: return null
        val route = corridor ?: return null
        val now = clock()
        val battery = VoltVehicle.freshBattery(now)
        if (vehicle.powertrain.burnsFuel) {
            val followed = vehicle.batteryProfile() != null
            val outlook = outlook(vehicle, route.segments)
            val use = outlook.battery?.takeIf { followed && it.kwh > 0 }
            val left = use?.arrivalPercent?.let { PhoneArrival(PhoneArrivalKind.OK, it.roundToInt()) }
            return PhoneTrip(battery?.socPercent?.roundToInt().takeIf { followed }, left, use?.kwh, null, outlook)
        }
        if (vehicle.toEnergyProfile() == null) return null
        val kwh = VoltVehicle.planningEstimator(now).routeKwh(route.segments)
        val weather = VoltVehicle.energyReport(route.segments, route.hasAltitudes, now)?.prediction?.mainWeather
        val start = battery?.socPercent
        val left = start?.let { it - kwh / VoltVehicle.planningProfile(now).usableCapacityKwh * 100 }
        val arrival = if (left == null) null else PhoneArrival.of(ArrivalEstimate.of(left, start, simulated = false))
        return PhoneTrip(start?.roundToInt(), arrival, kwh, weather, null)
    }

    /**
     * Battery left at the destination, [remainingKm] as the router displays it. Null without a usable level or for a
     * plug-in hybrid, which still has its engine, and during a charge: the level is the one before. No figure while
     * charges are planned ahead: it depends on them.
     */
    fun arrival(remainingKm: Double, remainingS: Double, completionPercent: Double): PhoneArrival? {
        if (garage.selected?.toEnergyProfile() == null || charge?.isRunning == true) return null
        val km = VoltVehicle.remainingKm(remainingKm, completionPercent)
        return PhoneArrival.of(VoltVehicle.arrivalEstimate(km, remainingS, (charging?.chargesAhead() ?: 0) > 0, clock()))
    }

    /**
     * One position, [speedMps] and [accuracyM] below 0 when it does not tell them. [timeMs] on a clock that never jumps.
     */
    fun moved(latitude: Double, longitude: Double, speedMps: Double, accuracyM: Double, timeMs: Long) {
        if (speedMps >= 0) followed(latitude, longitude, speedMps, timeMs)
        charge?.moved(latitude, longitude, speedMps, accuracyM, timeMs, motion.driving)
    }

    private fun followed(latitude: Double, longitude: Double, speedMps: Double, timeMs: Long) {
        weather.at(latitude, longitude)
        announcer?.listen()
        estimate.onFix(speedMps, timeMs, SocEstimator.Position(latitude, longitude), charge?.stood)
        stretches.onFix(speedMps, timeMs)
        if (motion.onFix(speedMps, timeMs)) updateDriving()
    }

    private fun updateDriving() {
        val driving = navigating || motion.driving
        val kwhPerKm = VoltVehicle.estimator.segmentKwh(RouteSegment(1.0, BUDGET_SPEED_KMH))
        val budget = ManualVehicleDataProvider.drivingBudgetMs(
            VoltVehicle.capacity(clock()).effectiveKwh,
            kwhPerKm * BUDGET_SPEED_KMH,
        )
        manual.setDriving(budget.takeIf { driving })
        saveManual()
    }

    // Weather

    /** Addresses of the forecasts the route needs, for the app to download: empty when they are known or turned off. */
    fun forecastsToAsk(): List<String> = corridor?.let { weather.missing(it.segments) }.orEmpty()

    fun forecastReceived(address: String, json: String) = weather.received(address, json)

    /** Turned off, nothing is asked and what was kept is deleted. */
    fun setWeatherOnline(on: Boolean) = weather.turn(on)

    private fun file(name: String) = File(folder, name)

    private fun read(name: String): String = file(name).takeIf { it.isFile }?.readText().orEmpty()

    private fun write(name: String, text: String) = file(name).writeText(text)

    private companion object {
        const val TRIP_ENERGY_FILE = "volt_trip_energy.txt"

        /** Values of a route point in [routeBuilt]. */
        const val POINT_FIELDS = 5
        const val LEVEL_FILE = "volt_level.txt"
        const val LEVELS_FILE = "volt_levels.txt"
        const val TANKS_FILE = "volt_tanks.txt"
        const val ESTIMATE_SAVE_EVERY_MS = 30_000L
        const val BUDGET_SPEED_KMH = 90.0

        /** Beyond the battery of any plug-in hybrid. */
        const val MOST_ELECTRIC_KM = 300
    }
}

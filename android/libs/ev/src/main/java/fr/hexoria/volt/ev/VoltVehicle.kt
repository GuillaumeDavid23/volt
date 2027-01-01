package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.energy.EnergyEngine
import fr.hexoria.volt.ev.energy.EnergyEnvironment
import fr.hexoria.volt.ev.energy.EnergyParamsCatalog
import fr.hexoria.volt.ev.energy.EnergyPrediction
import fr.hexoria.volt.ev.energy.EnergyReport
import fr.hexoria.volt.ev.energy.FollowedRoad
import fr.hexoria.volt.ev.energy.GaugeBehaviour
import fr.hexoria.volt.ev.energy.GaugeTrip
import fr.hexoria.volt.ev.energy.GaugeWatch
import fr.hexoria.volt.ev.energy.InTripEnergy
import fr.hexoria.volt.ev.energy.InTripEstimate
import fr.hexoria.volt.ev.energy.JammedRoad
import fr.hexoria.volt.ev.energy.OutsideTemperature
import fr.hexoria.volt.ev.energy.PhysicsEnergyModel
import fr.hexoria.volt.ev.energy.ShownArrival
import fr.hexoria.volt.ev.energy.SocSource
import fr.hexoria.volt.ev.energy.SteadyArrival
import fr.hexoria.volt.ev.energy.TripMemories
import fr.hexoria.volt.ev.energy.VehicleEnergyParams
import fr.hexoria.volt.ev.energy.WeatherField
import fr.hexoria.volt.ev.range.DashboardFigures
import fr.hexoria.volt.ev.range.LearnedConsumption
import fr.hexoria.volt.ev.range.RangeEstimate
import fr.hexoria.volt.ev.range.RangeEstimator
import fr.hexoria.volt.ev.range.SpeedBand
import kotlin.math.roundToInt

/** See [VoltVehicle.telemetryStatus]. */
enum class TelemetryStatus {
    /** No adapter or simulator configured: VoltNav has no battery level. */
    NO_SOURCE,

    /** A source is configured but has not produced a trusted battery level yet. */
    WAITING,

    /** Fresh measure from the car. */
    LIVE_MEASURED,

    /** Fresh value from the simulator, never a measure. */
    LIVE_SIMULATED,

    /** Value typed by the driver, less than [BatteryState.MANUAL_MAX_AGE_MS] old. */
    MANUAL,

    /** Computed from the last reliable level and the distance driven since ([SocEstimator]), never a measure. */
    ESTIMATED,

    /** Last known value too old or too uncertain: shown with its age and a "?", estimates that depend on it hidden. */
    STALE,
}

/**
 * Process-wide vehicle state shared by the phone UI and Android Auto.
 * The app picks the provider (OBD adapter or simulator) at startup; screens only read from here.
 */
object VoltVehicle {
    @JvmStatic
    var profile: VehicleProfile = VehicleProfile.GENERIC_EV
        private set

    @JvmStatic
    var estimator = EnergyConsumptionEstimator(profile)
        private set

    @JvmStatic
    var provider: VehicleDataProvider? = null
        private set

    @JvmStatic
    fun use(newProvider: VehicleDataProvider?, newProfile: VehicleProfile = profile) {
        provider?.stop()
        if (newProfile != profile) {
            // What was learned on another vehicle never carries over: the app restores this one's factor.
            profile = newProfile
            dashboardPrior = 1.0
            energyParams = energyParams?.let { EnergyParamsCatalog.forProfile(newProfile) }
            estimator = build(null, 1.0)
            consumptionLearned = false
            setEnvironment(environment.copy(packReadingC = null))
            restartTripEnergy(System.currentTimeMillis())
            tripEnergy.gauge = GaugeBehaviour()
            gaugeWatch.finish()
            forgetArrival()
        }
        provider = newProvider
        newProvider?.start()
    }

    /**
     * Whether the estimator's factor rests on real driving of this vehicle: the range then uses that consumption
     * instead of the mild-to-cold weather band ([fr.hexoria.volt.ev.range.RangeEstimator]).
     */
    @JvmStatic
    var consumptionLearned: Boolean = false
        private set

    /** Applies the consumption factor learned on the current vehicle's trips (1.0 = model as is, nothing learned). */
    @JvmStatic
    fun restoreCorrectionFactor(factor: Double) {
        estimator = build(estimator.learned, factor)
        consumptionLearned = factor != 1.0
    }

    /**
     * Physical parameters of the current vehicle: set by the app to switch every estimate to the physics engine
     * ([EnergyEngine.VERSION]); null keeps the Alpha 1-3 model ([EnergyEngine.LEGACY_VERSION]).
     */
    @JvmStatic
    var energyParams: VehicleEnergyParams? = null
        private set

    /** Conditions around the car (forecasts, temperatures, departure): see [EnergyEnvironment]. */
    @JvmStatic
    var environment: EnergyEnvironment = EnergyEnvironment()
        private set

    /** In-trip correction of the arrival ([InTripEnergy]); its meter hook is set by the OBD2 layer when available. */
    @JvmField
    val tripEnergy = InTripEnergy(ArrivalEstimate.LOW_ARRIVAL_SOC_PERCENT)

    /** What the last guidance showed, for a trip whose stops change, stopped and started again, or closed. */
    @JvmField
    val tripMemories = TripMemories()

    /** Judges the displayed level of the current vehicle on every measured trip; [onGaugeTrip] keeps the result. */
    private val gaugeWatch = GaugeWatch()

    @Volatile
    @JvmStatic
    var onGaugeTrip: ((GaugeTrip) -> Unit)? = null

    /** The arrival shown while navigating, held against sub-point wander ([SteadyArrival]). */
    private val steadyArrival = SteadyArrival()

    /** The arrival the guidance screens were last given; null before one, on a new route and outside guidance. */
    @Volatile
    @JvmStatic
    var shownArrival: ShownArrival? = null
        private set

    private fun forgetArrival() {
        steadyArrival.reset()
        shownArrival = null
    }

    @Volatile
    private var navigating = false

    private val followedRoad = FollowedRoad()
    private val jammedRoad = JammedRoad()

    /** Remaining route segments for the arrival estimate, set by the app during navigation; null = flat estimate. */
    @Volatile
    @JvmStatic
    var routeAhead: RouteAheadSource? = null

    /** Length of the route being followed (km), set by the app; null when unknown ([RemainingDistance]). */
    @Volatile
    @JvmStatic
    var routeLengthKm: (() -> Double?)? = null

    /** What is driven of that same route (km), set by the app; null when unknown. */
    @Volatile
    @JvmStatic
    var routeDrivenKm: (() -> Double?)? = null

    /** The distance left for the estimates: [displayedKm] of the router made precise ([RemainingDistance]). */
    @JvmStatic
    fun remainingKm(displayedKm: Double, completionPercent: Double): Double {
        val lengthKm = routeLengthKm?.invoke() ?: return displayedKm
        return RemainingDistance.km(displayedKm, lengthKm, completionPercent, routeDrivenKm?.invoke())
    }

    /** Starting correction from the driver's dashboard ([DashboardFigures]); 1.0 without. */
    private var dashboardPrior = 1.0

    /**
     * Switches to the physics engine with [params] and what was [learned] on this vehicle (migrated if older).
     * [dashboardWhKm] is the mean consumption its dashboard shows, when the driver gave it.
     */
    @JvmStatic
    @JvmOverloads
    fun useEnergyModel(params: VehicleEnergyParams, learned: LearnedConsumption, dashboardWhKm: Double? = null) {
        energyParams = params
        dashboardPrior = DashboardFigures.prior(PhysicsEnergyModel(params), dashboardWhKm)
        val knowledge = learned.forEngine(EnergyEngine.VERSION)
        estimator = build(knowledge, knowledge.effectiveFactor)
        consumptionLearned = knowledge.active
    }

    /**
     * New knowledge learned on the current vehicle: the physics engine takes the bands and windows, the legacy one
     * the single factor.
     */
    @JvmStatic
    fun restoreLearning(learned: LearnedConsumption) {
        if (energyParams == null) return restoreCorrectionFactor(learned.effectiveFactor)
        val knowledge = learned.forEngine(EnergyEngine.VERSION)
        estimator = build(knowledge, knowledge.effectiveFactor)
        consumptionLearned = knowledge.active
    }

    /** Back to the Alpha 1-3 model and a neutral environment (tests, or a vehicle without energy figures). */
    @JvmStatic
    fun useLegacyEnergyModel() {
        energyParams = null
        dashboardPrior = 1.0
        environment = EnergyEnvironment()
        routeAhead = null
        tripEnergy.reset()
        forgetArrival()
        estimator = build(null, 1.0)
        consumptionLearned = false
    }

    /** New weather along the route (MET Norway forecasts or cache); null forgets it. */
    @JvmStatic
    fun setWeather(field: WeatherField?) = setEnvironment(environment.copy(weather = field))

    /**
     * Navigation started ([active]) or stopped. Rebuilt routes of a started trip do not count the whole cabin
     * warm-up again: the arrival counts what is left of it. Both start and stop begin a new in-trip correction, from
     * what the same trip already showed ([TripMemory]): what the route preview observed never counts for the trip, and
     * the OBD2 meter is reset at the same moment (EnergyLabRecorder).
     */
    @JvmStatic
    fun setNavigating(active: Boolean, nowMs: Long = System.currentTimeMillis()) {
        navigating = active
        followedRoad.reset()
        gaugeWatch.finish()?.let { trip -> onGaugeTrip?.invoke(trip) }
        forgetArrival()
        restartTripEnergy(nowMs)
        setEnvironment(environment.copy(cabinCold = !active, departureMs = nowMs))
    }

    private fun restartTripEnergy(nowMs: Long) {
        tripEnergy.reset()
        lastInTrip = null
        val memory = tripMemories.look(nowMs)
        if (memory == null) jammedRoad.reset() else tripEnergy.resume(memory)
    }

    /**
     * Energy of [step], just driven without a measure of the battery: what [SocEstimator] takes off the level. Counted
     * as the arrival counts the route ([FollowedRoad]), so that only the driving makes a difference between the two.
     *
     * @param raw without what was learned on this vehicle, which the learning compares to.
     */
    @JvmStatic
    @JvmOverloads
    fun followedKwh(step: RouteSegment, raw: Boolean = false, nowMs: Long = System.currentTimeMillis()): Double {
        val est = estimator
        val here = followedRoad.placed(step, est.environment, nowMs)
        if (navigating) followedRoad.drives(step, nowMs)
        val heat = if (navigating) followedRoad.warmUpKwh(est, here, nowMs) else 0.0
        return heat + if (raw) est.rawSegmentKwh(here) else est.segmentKwh(here)
    }

    /**
     * Energy of [ms] stopped in guidance at [at] (lights, queue, toll): the electronics and the climate control, which
     * the route counts over its driving time only. 0 while charging, the charger pays; [SocEstimator] stops asking
     * after a few minutes, when the car is probably switched off.
     */
    @JvmStatic
    @JvmOverloads
    fun standingKwh(
        ms: Double,
        at: SocEstimator.Position?,
        raw: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): Double {
        val est = estimator
        val model = est.physics?.takeIf { navigating && charging?.invoke(nowMs) == null } ?: return 0.0
        val here = RouteSegment(
            0.0,
            PhysicsEnergyModel.MIN_SPEED_KMH,
            lat = at?.lat ?: Double.NaN,
            lon = at?.lon ?: Double.NaN,
        )
        val c = est.environment.resolve(followedRoad.placed(here, est.environment, nowMs), TripConditions()).first
        val kwh = (model.params.baseAuxKw + model.hvacKw(c.outsideTempC)) * ms / MS_PER_H
        return if (raw) kwh else (kwh * est.levelFactor(here)).also(tripEnergy::stood)
    }

    /** Departure time of a planned trip (forecast at the time of passage). */
    @JvmStatic
    fun setDeparture(departureMs: Long) = setEnvironment(environment.copy(departureMs = departureMs))

    private fun setEnvironment(env: EnergyEnvironment) {
        environment = env
        estimator = estimator.withEnvironment(env)
    }

    private fun build(learned: LearnedConsumption?, factor: Double): EnergyConsumptionEstimator {
        val params = energyParams ?: return EnergyConsumptionEstimator(profile, factor)
        val known = learned?.startingFrom(dashboardPrior)
        return EnergyConsumptionEstimator(profile, factor, PhysicsEnergyModel(params), environment, known)
    }

    /**
     * Energy report of [segments] for the lab screen, with the current battery reading; null with the legacy
     * engine or an empty route.
     */
    @JvmStatic
    @JvmOverloads
    fun energyReport(
        segments: List<RouteSegment>,
        elevationKnown: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): EnergyReport? {
        val battery = freshBattery(nowMs)
        val est = withOutside(estimator, battery, nowMs)
        val prediction = EnergyPrediction.of(est, segments, elevationKnown) ?: return null
        val kwhPerPoint = BatteryCapacity.of(profile.usableCapacityKwh, battery).kwhPerPoint
        return EnergyReport.of(nowMs, prediction, battery?.socPercent, socSource(battery), kwhPerPoint, lastInTrip)
    }

    @Volatile
    private var lastInTrip: InTripEstimate? = null

    /**
     * [estimator] for planning a trip from here, with the car's own outside temperature when it is reliable: the
     * same conditions as the arrival shown in guidance, so the two agree. It counts what the trip showed so far as the
     * guidance does, also while its stops are changed; what a preview observed never counts.
     */
    @JvmStatic
    @JvmOverloads
    fun planningEstimator(nowMs: Long = System.currentTimeMillis()): EnergyConsumptionEstimator =
        withOutside(estimator, freshBattery(nowMs), nowMs).withTripRatio(inTripRatio(nowMs))

    /**
     * The battery capacity every figure of the current vehicle uses ([BatteryCapacity]): from the fresh reading
     * (checked energy, validated SoH) or the catalogue. Planner, range, arrival, lab and telemetry read this one.
     */
    @JvmStatic
    @JvmOverloads
    fun capacity(nowMs: Long = System.currentTimeMillis()): BatteryCapacity =
        BatteryCapacity.of(profile.usableCapacityKwh, freshBattery(nowMs))

    /**
     * The route being followed changed (new destination, stop added or removed, reroute): the in-trip correction
     * closes its window on the old route, so a prediction is never compared with another route's distance.
     */
    @JvmStatic
    @JvmOverloads
    fun routeChanged(nowMs: Long = System.currentTimeMillis()) {
        // Perhaps to another destination: in guidance the trip goes on, else what is known of it is looked at again.
        if (navigating) {
            tripMemories.look(nowMs)
            tripEnergy.routeChanged()
        } else {
            restartTripEnergy(nowMs)
        }
        forgetArrival()
    }

    /** [e] with the car's outside temperature when it is reliable and recent ([OutsideTemperature]). */
    private fun withOutside(e: EnergyConsumptionEstimator, battery: BatteryState?, nowMs: Long) =
        if (e.physics == null) {
            e
        } else {
            OutsideTemperature.of(battery, nowMs)?.let {
                e.withEnvironment(e.environment.copy(measuredOutsideC = it.tempC, measuredOutsideAtMs = it.atMs))
            } ?: e
        }

    /**
     * Central and prudent arrival levels for the remaining part of a route, the same figures as [arrivalEstimate]
     * (which shows the central one and warns on the prudent one); null without fresh battery data. Telemetry and lab.
     */
    @JvmStatic
    @JvmOverloads
    fun arrivalRange(remainingKm: Double, remainingS: Double, nowMs: Long = System.currentTimeMillis()): ArrivalRange? {
        val battery = freshBattery(nowMs)?.takeUnless { profile.plugInHybrid } ?: return null
        val (central, prudent) = Model(profile, estimator, consumptionLearned, nowMs)
            .arrivalPair(battery, remainingKm, remainingS) ?: return null
        return ArrivalRange(central, prudent, battery.socPercent, battery.origin)
    }

    /** Observed over predicted consumption on the current trip (1.0 before enough driving). */
    @JvmStatic
    @JvmOverloads
    fun inTripRatio(nowMs: Long = System.currentTimeMillis()): Double =
        lastInTrip?.takeIf { navigating }?.ratio ?: tripMemories.counting(nowMs)?.ratio ?: 1.0

    /** The latest in-trip correction, for the lab screen; null outside navigation. */
    @JvmStatic
    fun inTripEstimate(): InTripEstimate? = lastInTrip

    private fun socSource(b: BatteryState?) = when (b?.origin) {
        null -> SocSource.NONE
        DataOrigin.MEASURED -> SocSource.OBD2
        DataOrigin.MANUAL -> SocSource.MANUAL
        DataOrigin.ESTIMATED -> SocSource.ESTIMATED
        DataOrigin.SIMULATED -> SocSource.SIMULATED
    }

    /**
     * Where the battery level shown to the driver comes from right now. Every consumer (range, planner, arrival
     * estimate, phone UI, Android Auto) reads [freshBattery]; this only names the situation for the UI.
     */
    @JvmStatic
    @JvmOverloads
    fun telemetryStatus(nowMs: Long = System.currentTimeMillis()): TelemetryStatus = snapshot(nowMs = nowMs).status

    /**
     * Last battery reading usable for calculations, or null when none, stale ([BatteryState.isStale]) or from a
     * source that is display-only ([TelemetrySource.usableForCalculations]).
     */
    @JvmStatic
    @JvmOverloads
    fun freshBattery(nowMs: Long = System.currentTimeMillis()): BatteryState? {
        val source = provider ?: return null
        source.refresh()
        return source.lastBattery?.takeIf { it.usableAt(nowMs) }?.also(::notePackTemperature)
    }

    /** Keeps the last battery temperature read on the car for every estimate, plans included. */
    private fun notePackTemperature(battery: BatteryState) {
        val temp = battery.packTempReadingC?.takeIf { battery.origin == DataOrigin.MEASURED } ?: return
        val env = environment
        val recent = battery.timestampMs - env.packReadingAtMs < PACK_NOTE_MS
        if (recent && env.packReadingC == temp) return
        setEnvironment(env.copy(packReadingC = temp, packReadingAtMs = battery.timestampMs))
    }

    /**
     * Everything a screen needs about the battery, read **once** from the provider: the reading, whether it may be
     * used, the status and the estimates computed from that same reading. Prefer it to several calls to
     * [freshBattery], [arrivalEstimate] or [telemetryStatus], whose source may change between two reads.
     *
     * @param remainingKm remaining route length, or null outside navigation (no arrival estimate then).
     */
    @JvmStatic
    @JvmOverloads
    fun snapshot(
        remainingKm: Double? = null,
        remainingS: Double? = null,
        chargingStopsAhead: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): VehicleTelemetry {
        // Vehicle model and estimator read once too: a profile switch mid-way cannot mix two cars.
        val model = Model(profile, estimator, consumptionLearned, nowMs)
        val source = provider
            ?: return VehicleTelemetry(
                nowMs,
                TelemetryStatus.NO_SOURCE,
                ConnectionState.DISCONNECTED,
                null,
                false,
                null,
                null,
                model.profile,
            )
        source.refresh()
        val read = (source as? BaseVehicleDataProvider)?.snapshot
            ?: TelemetrySnapshot(source.connectionState, source.lastBattery)
        val battery = read.battery
        val usable = battery?.usableAt(nowMs) == true
        if (usable) battery?.let(::notePackTemperature)
        val status = when {
            battery == null || !battery.source.usableForCalculations -> TelemetryStatus.WAITING
            battery.isStale(nowMs) -> TelemetryStatus.STALE
            battery.origin == DataOrigin.SIMULATED -> TelemetryStatus.LIVE_SIMULATED
            battery.origin == DataOrigin.MANUAL -> TelemetryStatus.MANUAL
            battery.origin == DataOrigin.ESTIMATED -> TelemetryStatus.ESTIMATED
            else -> TelemetryStatus.LIVE_MEASURED
        }
        val fresh = battery?.takeIf { usable }
        val arrival = if (fresh != null && remainingKm != null && remainingS != null) {
            model.arrival(fresh, remainingKm, remainingS, chargingStopsAhead)
        } else {
            null
        }
        return VehicleTelemetry(
            nowMs,
            status,
            read.state,
            battery,
            usable,
            arrival,
            fresh?.let(model::range),
            model.profile,
        )
    }

    /** A charge in progress that nothing reads on the car: the level now and the arrival once it is over. */
    class Charging(val now: BatteryState, val arrival: ArrivalEstimate?)

    /** The charge in progress at a time, told by the app; null without one. */
    @JvmStatic
    @Volatile
    var charging: ((Long) -> Charging?)? = null

    /**
     * [snapshot] for the screens of the guidance. During a charge the last level given is the one from before plugging
     * in: they show the estimate of the charge instead, unless the car or its simulator tells the level. Shown only:
     * what records or learns keeps [snapshot]. Main thread.
     */
    @JvmStatic
    @JvmOverloads
    fun shown(
        remainingKm: Double? = null,
        remainingS: Double? = null,
        chargingStopsAhead: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): VehicleTelemetry {
        val read = snapshot(remainingKm, remainingS, chargingStopsAhead, nowMs)
        if (read.origin == DataOrigin.MEASURED || read.origin == DataOrigin.SIMULATED) return read
        val charge = charging?.invoke(nowMs) ?: return read
        return read.copy(
            status = TelemetryStatus.ESTIMATED,
            battery = charge.now,
            usable = true,
            arrival = when {
                remainingKm == null -> null
                chargingStopsAhead -> ArrivalEstimate.ChargingPlanned(simulated = false)
                else -> charge.arrival
            },
            range = Model(profile, estimator, consumptionLearned, nowMs).range(charge.now),
        )
    }

    /**
     * Estimated SoC at arrival for the remaining part of a route, or null without fresh battery data or with
     * inputs that are not usable numbers. The result is negative when the battery runs out before arrival.
     */
    @JvmStatic
    @JvmOverloads
    fun arrivalSocPercent(remainingKm: Double, remainingS: Double, nowMs: Long = System.currentTimeMillis()): Double? =
        freshBattery(nowMs)?.let { arrivalSocFor(it, remainingKm, remainingS, nowMs) }

    /**
     * What the navigation screens may show about the destination, or null without fresh battery data.
     *
     * @param chargingStopsAhead charging stops planned by Volt are still ahead on the route; the arrival SoC then
     * depends on charging and is not estimated.
     */
    @JvmStatic
    @JvmOverloads
    fun arrivalEstimate(
        remainingKm: Double,
        remainingS: Double,
        chargingStopsAhead: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): ArrivalEstimate? = freshBattery(nowMs)?.let {
        Model(profile, estimator, consumptionLearned, nowMs).arrival(it, remainingKm, remainingS, chargingStopsAhead)
    }

    /**
     * Vehicle model for charge planning: [profile] with the usable capacity this battery really has, when a fresh
     * reading shows less than the new-battery figure (checked energy, or SoH): the planner converts kWh into
     * percent with it, so an aged battery is never planned as new. Never more than [profile]'s capacity.
     */
    @JvmStatic
    @JvmOverloads
    fun planningProfile(nowMs: Long = System.currentTimeMillis()): VehicleProfile {
        val p = profile
        val capacity = BatteryCapacity.of(p.usableCapacityKwh, freshBattery(nowMs)).effectiveKwh
        return if (capacity.isFinite() && capacity > 0 && capacity < p.usableCapacityKwh) {
            p.copy(usableCapacityKwh = capacity)
        } else {
            p
        }
    }

    /** VoltNav's range in km ([RangeEstimator]), or null without fresh battery data. */
    @JvmStatic
    @JvmOverloads
    fun rangeKm(nowMs: Long = System.currentTimeMillis()): Double? =
        freshBattery(nowMs)?.let { Model(profile, estimator, consumptionLearned, nowMs).range(it) }?.km

    private fun arrivalSocFor(battery: BatteryState, remainingKm: Double, remainingS: Double, nowMs: Long): Double? =
        Model(profile, estimator, consumptionLearned, nowMs).arrivalSoc(battery, remainingKm, remainingS)

    private fun watchGauge(battery: BatteryState) {
        if (!navigating || battery.origin != DataOrigin.MEASURED) return
        gaugeWatch.observe(battery.socPercent, battery.timestampMs, tripEnergy.meter?.observed())
    }

    /** One vehicle model and its estimator, so every estimate of a snapshot uses the same car. */
    private class Model(
        val profile: VehicleProfile,
        val estimator: EnergyConsumptionEstimator,
        val learned: Boolean,
        val nowMs: Long,
    ) {
        fun arrivalSoc(battery: BatteryState, remainingKm: Double, remainingS: Double): Double? =
            if (profile.plugInHybrid) null else arrivalPair(battery, remainingKm, remainingS)?.first

        /**
         * Central and prudent arrival SoC. The legacy engine has no prudent figure (both equal). Never asked for a
         * plug-in hybrid, nor is its range: they would count the battery alone, and it still has its engine.
         */
        fun arrivalPair(battery: BatteryState, remainingKm: Double, remainingS: Double): Pair<Double, Double>? {
            if (!isUsable(remainingKm) || !isUsable(remainingS)) return null
            if (remainingKm == 0.0 || remainingS == 0.0) return battery.socPercent to battery.socPercent
            val est = estimatorFor(battery)
            val ahead = routeAhead?.segmentsAhead(remainingKm)?.takeIf { it.isNotEmpty() }
            val flat = RouteSegment(remainingKm, remainingKm / (remainingS / S_PER_H))
            val next = ahead?.firstOrNull() ?: flat
            lookAt(ahead, next, remainingKm)
            val heat = warmUpLeftKwh(est, next)
            tripEnergy.heatAhead(heat)
            val kwh = est.routeKwh(ahead ?: listOf(flat)) + heat
            val capacity = BatteryCapacity.of(profile.usableCapacityKwh, battery).effectiveKwh
            val central = (battery.socPercent - kwh / capacity * PERCENT).takeIf { it.isFinite() } ?: return null
            if (est.physics == null) return central to central
            val error = battery.errorPoints
            val share = est.planningShare(next) * if (ahead == null) NO_ROUTE_WIDENING else 1.0
            tripEnergy.levelFactor = est.levelFactor(next)
            tripEnergy.baseShare = share
            tripEnergy.measured = !guessed(battery)
            val bands = byBand(est, ahead)
            watchGauge(battery)
            val trip = tripEnergy.observe(battery.socPercent, kwh, capacity / PERCENT, error, bands)
            lastInTrip = trip
            if (navigating) tripMemories.note(trip, tripEnergy, nowMs)
            if (trip != null && trip.predictedKwh > 0) {
                return trip.centralArrivalSocPercent to trip.prudentArrivalSocPercent
            }
            // No evidence yet (or a typed level still held): the in-trip figure is counted from the level's last
            // change, so it does not climb while the level does not move; the model's share stays.
            val shown = trip?.centralArrivalSocPercent?.takeIf { it.isFinite() } ?: central
            return shown to shown - kwh.coerceAtLeast(0.0) * share / capacity * PERCENT - error
        }

        private fun lookAt(ahead: List<RouteSegment>?, next: RouteSegment, remainingKm: Double) {
            tripEnergy.jammedShare = 0.0
            if (!navigating) return
            followedRoad.on(ahead?.firstOrNull(), nowMs)
            jammedRoad.at(remainingKm, next.speedKmh, nowMs)
            tripEnergy.jammedShare = jammedRoad.share
        }

        private fun guessed(battery: BatteryState) =
            battery.origin == DataOrigin.ESTIMATED || battery.origin == DataOrigin.MANUAL

        private fun warmUpLeftKwh(est: EnergyConsumptionEstimator, next: RouteSegment) =
            if (navigating) followedRoad.warmUpLeftKwh(est, next, nowMs) else 0.0

        /** Energy of [segments] by [SpeedBand], which stands for the kind of road; null without a route. */
        private fun byBand(est: EnergyConsumptionEstimator, segments: List<RouteSegment>?): DoubleArray? {
            if (segments == null) return null
            val kwh = DoubleArray(SpeedBand.entries.size)
            segments.forEach { s -> SpeedBand.of(s.speedKmh)?.let { kwh[it.ordinal] += est.segmentKwh(s) } }
            return kwh
        }

        /** The estimator with the outside temperature of this reading, when reliable and recent. */
        private fun estimatorFor(battery: BatteryState) = withOutside(estimator, battery, nowMs)

        fun arrival(
            battery: BatteryState,
            remainingKm: Double,
            remainingS: Double,
            chargingStopsAhead: Boolean,
        ): ArrivalEstimate? {
            if (profile.plugInHybrid) return null
            val simulated = battery.origin == DataOrigin.SIMULATED
            if (chargingStopsAhead) return ArrivalEstimate.ChargingPlanned(simulated)
            val pair = arrivalPair(battery, remainingKm, remainingS) ?: return null
            // Guidance only: a route preview or a comparison is never held to another route's figure.
            val (arrival, prudent) = if (navigating) steadyArrival.steady(pair.first, pair.second) else pair
            if (navigating) {
                shownArrival = ShownArrival(nowMs, pair.first, pair.second, arrival, prudent, battery.socPercent)
            }
            return ArrivalEstimate.of(arrival, battery.socPercent, simulated, prudent)
        }

        fun range(battery: BatteryState): RangeEstimate? = if (profile.plugInHybrid) {
            null
        } else {
            RangeEstimator.estimate(battery, profile.usableCapacityKwh, estimator, learned, nowMs)
        }
    }

    /**
     * Short label for small screens: "62 %", "62 % → 18 %", "62 % → ⚠ 8 %" (low), "62 % → ⚠ −12 %"
     * (battery runs out) or "62 % → ⚡" (charging planned). Simulated data gets a "SIM" tag, a stale reading is
     * shown with "?" and no arrival, so it can never pass for a live measure.
     */
    @JvmStatic
    @JvmOverloads
    fun shortLabel(arrival: ArrivalEstimate? = null, nowMs: Long = System.currentTimeMillis()): String? =
        shortLabelOf(snapshot(nowMs = nowMs).copy(arrival = arrival))

    /** [shortLabel] from one [snapshot]: the tag, the "?" and the arrival come from the same reading. */
    @JvmStatic
    fun shortLabelOf(t: VehicleTelemetry): String? {
        val battery = t.battery ?: return null
        val now = "${battery.socPercent.roundToInt()} %" + if (t.usable) "" else " ?"
        val tag = when (battery.origin) {
            DataOrigin.SIMULATED -> "SIM "
            DataOrigin.MANUAL, DataOrigin.ESTIMATED -> TYPED_TAG
            else -> ""
        }
        val arrival = t.arrival
        val suffix = if (!t.usable || arrival == null) "" else arrivalSuffix(arrival)
        return tag + now + suffix
    }

    /**
     * Android Auto name (PR #7) of [shortLabelOf] (PR #9): one implementation, so the "✎" tag of a level that is
     * not measured is never lost on the car screen.
     */
    @JvmStatic
    fun shortLabel(telemetry: VehicleTelemetry): String? = shortLabelOf(telemetry)

    /** The level alone for a screen that draws where it comes from ([isMeasured]): "62 %", "62 % ?", "SIM 62 %". */
    @JvmStatic
    fun levelLabel(t: VehicleTelemetry): String? = shortLabelOf(t.copy(arrival = null))?.removePrefix(TYPED_TAG)

    /** Read on the car, not typed nor estimated. */
    @JvmStatic
    fun isMeasured(t: VehicleTelemetry): Boolean = t.battery?.origin == DataOrigin.MEASURED

    private fun arrivalSuffix(arrival: ArrivalEstimate): String = when (arrival) {
        is ArrivalEstimate.ChargingPlanned -> " → ⚡"

        // After the arrow: the level on arrival, always a forecast.
        is ArrivalEstimate.Ok -> " → ${percent(arrival.socPercent)}"

        is ArrivalEstimate.Low -> " → ⚠ ${percent(arrival.socPercent)}"

        is ArrivalEstimate.Insufficient -> " → ⚠ ${percent(arrival.socPercent)}"
    }

    /** Whole percent with a real minus sign, so a deficit never reads as 0 %. */
    @JvmStatic
    fun percent(value: Double): String {
        val rounded = value.roundToInt()
        return if (value < 0 && rounded == 0) {
            "−0 %"
        } else if (rounded < 0) {
            "−${-rounded} %"
        } else {
            "$rounded %"
        }
    }

    private fun isUsable(value: Double) = value.isFinite() && value >= 0

    private const val MS_PER_H = 3_600_000.0
    private const val PERCENT = 100.0
    private const val TYPED_TAG = "✎ "

    private const val PACK_NOTE_MS = 10 * 60_000L
    private const val S_PER_H = 3600.0

    /** No route ahead (flat average-speed estimate, no climbs): the margin is widened. */
    private const val NO_ROUTE_WIDENING = 1.3
}

/** See [VoltVehicle.arrivalRange]: the battery reading it starts from, with its origin. */
data class ArrivalRange(
    val centralSocPercent: Double,
    val prudentSocPercent: Double,
    val socPercent: Double,
    val origin: DataOrigin,
)

/** The route still ahead, cut where the car is: [RouteCorridor.segmentsAhead] of the route being followed. */
fun interface RouteAheadSource {
    fun segmentsAhead(remainingKm: Double): List<RouteSegment>?
}

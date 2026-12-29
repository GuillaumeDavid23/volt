package fr.hexoria.volt.ev.energy.campaign

import fr.hexoria.volt.ev.BaseVehicleDataProvider
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.GivenHealth
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.PriorityVehicleDataProvider
import fr.hexoria.volt.ev.RouteAheadSource
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.SocEstimator
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ArrivalNow
import fr.hexoria.volt.ev.charge.ChargeReplanner
import fr.hexoria.volt.ev.charge.ChargeWatch
import fr.hexoria.volt.ev.energy.EnergyParamsCatalog
import fr.hexoria.volt.ev.energy.PhysicsEnergyModel
import fr.hexoria.volt.ev.energy.TripTarget
import fr.hexoria.volt.ev.energy.WeatherField
import fr.hexoria.volt.ev.energy.WeatherPoint
import fr.hexoria.volt.ev.range.LearnedConsumption
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * One trip of a [ReferenceCar], second by second, with the engine wired as VoltSetup does it (levels typed, read by
 * an adapter, estimated in between). Every ten seconds the guidance reads the level and the arrival: [seen] keeps them
 * with the ones of the reference. SYNTHETIC routes.
 *
 * @param healthPercent battery health the driver gave, null when unknown.
 */
class SimulatedTrip(
    private val car: ReferenceCar,
    private val profile: VehicleProfile,
    private val healthPercent: Double? = null,
) {
    /** @param news something the engine was just told: a level, a charge, another route. */
    data class Reading(
        val drivenKm: Double,
        val level: BatteryState?,
        val arrival: ArrivalNow?,
        val truth: Double,
        val truthAtEnd: Double,
        val news: Boolean,
        val gps: Boolean,
        val verdict: ChargeWatch.Verdict?,
    )

    val seen = ArrayList<Reading>()
    var truth = 0.0
        private set
    private var now = 1_700_000_000_000L
    private var route = emptyList<RouteSegment>()
    private var routeKm = 0.0
    private var atKm = 0.0
    private var totalKm = 0.0
    private var news = false
    private var gps = true
    private var adapter = false
    private var typed = ManualVehicleDataProvider { now }
    private var obd = Adapter()
    private var estimate = estimator()
    private var watch = ChargeWatch(RESERVE, RESERVE)

    private class Adapter : BaseVehicleDataProvider() {
        override fun start() = Unit

        override fun stop() = Unit

        fun read(percent: Double, atMs: Long, health: GivenHealth) {
            val battery = BatteryState(
                percent,
                atMs,
                DataOrigin.MEASURED,
                source = TelemetrySource.OBD2,
                trust = DataTrust.VALIDATED_ON_VEHICLE,
            )
            publish(ConnectionState.CONNECTED, health.on(battery))
        }

        fun lost() = publish(ConnectionState.DISCONNECTED)
    }

    private fun estimator() = SocEstimator(
        { VoltVehicle.followedKwh(it, nowMs = now) },
        { VoltVehicle.profile.usableCapacityKwh },
        { now },
        standingKwh = { ms, at, raw -> VoltVehicle.standingKwh(ms, at, raw, now) },
    )

    init {
        VoltVehicle.tripMemories.target = { TripTarget(profile.id, "destination") }
        wire()
        VoltVehicle.useEnergyModel(EnergyParamsCatalog.forProfile(profile), LearnedConsumption())
        val from = if (car.headwindKmh < 0) 180.0 else 0.0
        val wind = abs(car.headwindKmh) / KMH_PER_MPS / PhysicsEnergyModel.WIND_AT_CAR_HEIGHT
        val rain = if (car.rainWhKm > 0) PhysicsEnergyModel.HEAVY_RAIN_MM_H else 0.0
        val hours = List(HOURS) { now + it * MS_PER_MIN * 60 }
        VoltVehicle.setWeather(
            WeatherField(
                hours.flatMap { hour ->
                    List(PLACES) { WeatherPoint(LAT + it * PLACES_DEG, LON, hour, car.tempC, wind, from, rain, now) }
                },
                now,
            ),
        )
    }

    private fun wire() {
        typed.healthPercent = healthPercent
        val hub = PriorityVehicleDataProvider(listOf(obd, typed, estimate)) { now }
        val follower = estimate
        hub.addListener { _, battery -> battery?.let(follower::anchor) }
        VoltVehicle.use(hub, profile)
    }

    /** The driver types the level of the dashboard, a whole number; at the start the car may really have [real]. */
    fun type(percent: Double = truth, real: Double = percent) {
        truth = if (seen.isEmpty()) real else truth
        typed.enter(percent.roundToInt().toDouble())
        val power = VoltVehicle.estimator.segmentKwh(RouteSegment(PACE, PACE))
        typed.setDriving(ManualVehicleDataProvider.drivingBudgetMs(profile.usableCapacityKwh, power))
        news = true
    }

    /** The adapter reads the battery, every [READ_S] seconds from now on, until [unplug]. */
    fun plug(percent: Double = truth) {
        truth = percent
        adapter = true
        read()
        news = true
    }

    fun unplug() {
        adapter = false
        obd.lost()
    }

    private fun read() = obd.read((truth * 2).roundToInt() / 2.0, now, GivenHealth(healthPercent))

    /** Another route from here: at the start, after a detour, a missed exit or an added stop. */
    fun follow(vararg segments: RouteSegment) {
        val first = route.isEmpty()
        route = segments.map { it.copy(lat = LAT, lon = LON, headingDeg = 0.0) }
        routeKm = route.sumOf { it.lengthKm }
        atKm = 0.0
        VoltVehicle.routeAhead = RouteAheadSource { left -> ChargeReplanner.remaining(route, routeKm - left) }
        if (first) VoltVehicle.setNavigating(true, now) else VoltVehicle.routeChanged()
        news = true
    }

    /** A stop added, removed or replaced: the guidance stops for the preparation, then goes on along [segments]. */
    fun changeStops(vararg segments: RouteSegment) {
        VoltVehicle.setNavigating(false, now)
        now += PREPARATION_S * MS_PER_S
        follow(*segments)
        VoltVehicle.setNavigating(true, now)
        watch.restart()
    }

    /** No position for [minutes], the car still driving: a long tunnel, a phone without a view of the sky. */
    fun blind(minutes: Int) {
        gps = false
        drive(minutes / MIN_PER_H * speed())
        gps = true
    }

    /** Parked, plugged in, then the level read on the dashboard when leaving, or by the adapter. */
    fun charge(to: Double, minutes: Int) {
        now += minutes * MS_PER_MIN
        truth = to
        if (adapter) {
            read()
        } else {
            VoltVehicle.tripEnergy.afterCharge()
            type(to)
        }
        watch.restart()
        news = true
    }

    /** The app is killed and comes back [minutes] later with what it keeps on disk, the car not moving. */
    fun killed(minutes: Int) {
        val kept = estimate.lastBattery
        val last = typed.lastBattery
        VoltVehicle.setNavigating(false, now)
        now += minutes * MS_PER_MIN
        obd = Adapter()
        typed = ManualVehicleDataProvider { now }
        estimate = estimator()
        wire()
        last?.let { typed.restore(it.socPercent, it.timestampMs, it.validUntilMs) }
        if (estimate.lastBattery == null) kept?.let(estimate::resume)
        VoltVehicle.setNavigating(true, now)
    }

    private fun segment(): RouteSegment {
        var km = 0.0
        return route.first { s ->
            km += s.lengthKm
            atKm < km
        }
    }

    private fun speed() = segment().speedKmh

    fun drive(km: Double = routeKm) {
        val end = minOf(atKm + km, routeKm - END_KM)
        var s = 0
        while (atKm < end && truth > 0) {
            val here = segment()
            val step = here.speedKmh / S_PER_H
            now += MS_PER_S
            atKm += step
            totalKm += step
            truth =
                (
                    truth - car.points(
                        step,
                        here.speedKmh,
                        here.elevationDeltaM * step / here.lengthKm,
                    )
                    ).coerceIn(0.0, 100.0)
            if (gps) {
                estimate.onFix(
                    here.speedKmh / KMH_PER_MPS,
                    now,
                    SocEstimator.Position(LAT + totalKm / KM_PER_DEGREE, LON),
                )
            }
            if (adapter && s % READ_S == 0) read()
            if (s++ % LOOK_S == 0) look()
        }
    }

    private fun look() {
        val left = ChargeReplanner.remaining(route, atKm)
        val leftKm = routeKm - atKm
        val level = VoltVehicle.freshBattery(now)
        val arrival = VoltVehicle.arrivalRange(leftKm, left.sumOf { it.lengthKm / it.speedKmh } * S_PER_H, now)
            ?.let { ArrivalNow(now, leftKm, it.centralSocPercent, it.prudentSocPercent) }
        val atEnd = truth - left.sumOf { car.points(it.lengthKm, it.speedKmh, it.elevationDeltaM) }
        val told = arrival?.let { watch.update(it, null) }
        seen += Reading(totalKm, level, arrival, truth, atEnd, news, gps, told)
        news = false
    }

    companion object {
        private const val LAT = 49.0
        private const val LON = 2.0
        private const val HOURS = 24

        /** The same forecast all along the way north, as the app keeps one every few tens of kilometres. */
        private const val PLACES = 40
        private const val PLACES_DEG = 0.25
        const val RESERVE = 10.0
        private const val PREPARATION_S = 15
        const val READ_S = 5
        const val LOOK_S = 10
        private const val PACE = 90.0
        private const val END_KM = 0.2
        private const val S_PER_H = 3600.0
        private const val MIN_PER_H = 60.0
        private const val KMH_PER_MPS = 3.6
        private const val KM_PER_DEGREE = 111.195 // the road goes straight north
        private const val MS_PER_S = 1000L
        private const val MS_PER_MIN = 60_000L

        /** Leaves nothing behind for the other tests. */
        fun over() {
            VoltVehicle.tripMemories.target = null
            VoltVehicle.tripMemories.last = null
            VoltVehicle.routeAhead = null
            VoltVehicle.setWeather(null)
            VoltVehicle.setNavigating(false)
            VoltVehicle.useLegacyEnergyModel()
            VoltVehicle.use(null, VehicleProfile.GENERIC_EV)
        }
    }
}

package fr.hexoria.volt.ev.energy.campaign

import fr.hexoria.volt.ev.BaseVehicleDataProvider
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.PriorityVehicleDataProvider
import fr.hexoria.volt.ev.RouteAheadSource
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.SocEstimator
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeReplanner
import fr.hexoria.volt.ev.energy.EnergyParamsCatalog
import fr.hexoria.volt.ev.energy.TripTarget
import fr.hexoria.volt.ev.range.LearnedConsumption
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A few slow kilometres say nothing of 200 km of fast road, with the distance as the router tells it. SYNTHETIC. */
class SlowStartTest {
    private var now = 1_700_000_000_000L
    private val car = VehicleProfile.PEUGEOT_E208_2020
    private val typed = ManualVehicleDataProvider { now }
    private val adapter = object : BaseVehicleDataProvider() {
        override fun start() = Unit
        override fun stop() = Unit
        fun read(percent: Double) = publish(
            ConnectionState.CONNECTED,
            BatteryState(
                percent,
                now,
                DataOrigin.MEASURED,
                source = TelemetrySource.OBD2,
                trust = DataTrust.VALIDATED_ON_VEHICLE,
            ),
        )
    }
    private val estimate = SocEstimator(
        { VoltVehicle.followedKwh(it, nowMs = now) },
        { car.usableCapacityKwh },
        { now },
    )
    private var route = emptyList<RouteSegment>()
    private var lengthKm = 0.0
    private var atKm = 0.0

    /** Driven on the routes before this one, which the percentage of the router goes on counting. */
    private var beforeKm = 0.0
    private var level = 0.0

    @After
    fun over() {
        VoltVehicle.routeLengthKm = null
        VoltVehicle.routeDrivenKm = null
        SimulatedTrip.over()
    }

    private fun start(percent: Double, vararg segments: RouteSegment) {
        val hub = PriorityVehicleDataProvider(listOf(adapter, typed, estimate)) { now }
        hub.addListener { _, battery -> battery?.let(estimate::anchor) }
        VoltVehicle.tripMemories.target = { TripTarget(car.id, "destination") }
        VoltVehicle.use(hub, car)
        VoltVehicle.useEnergyModel(EnergyParamsCatalog.forProfile(car), LearnedConsumption())
        VoltVehicle.routeLengthKm = { lengthKm }
        VoltVehicle.routeDrivenKm = { atKm }
        type(percent)
        follow(*segments)
        VoltVehicle.setNavigating(true, now)
    }

    private fun type(percent: Double) {
        typed.enter(percent)
        val power = VoltVehicle.estimator.segmentKwh(RouteSegment(90.0, 90.0))
        typed.setDriving(ManualVehicleDataProvider.drivingBudgetMs(car.usableCapacityKwh, power))
    }

    private fun follow(vararg segments: RouteSegment) {
        beforeKm += atKm
        atKm = 0.0
        route = segments.toList()
        lengthKm = route.sumOf { it.lengthKm }
        VoltVehicle.routeAhead = RouteAheadSource { left -> ChargeReplanner.remaining(route, lengthKm - left) }
        VoltVehicle.routeChanged()
    }

    /** The arrivals of [km] at [kmh], whatever the route expects; [obd]: the level is read, else followed. */
    private fun drive(km: Double, kmh: Double, obd: Boolean = false): List<Double> {
        val end = atKm + km
        val seen = ArrayList<Double>()
        var s = 0
        while (atKm < end) {
            now += 1000
            atKm += kmh / 3600
            estimate.onFix(kmh / 3.6, now)
            if (obd) {
                val used = VoltVehicle.followedKwh(RouteSegment(kmh / 3600, kmh), nowMs = now)
                level -= used / car.usableCapacityKwh * 100
                if (s % 5 == 0) adapter.read(Math.round(level * 100) / 100.0)
            }
            if (s++ % 5 == 0) seen += arrival()
        }
        return seen
    }

    private fun arrival(): Double {
        val shown = Math.round(lengthKm - atKm).toDouble()
        val percent = 100 * (beforeKm + atKm) / (beforeKm + lengthKm)
        val left = VoltVehicle.remainingKm(shown, percent)
        val seconds = ChargeReplanner.remaining(route, atKm).sumOf { it.lengthKm / it.speedKmh } * 3600
        return VoltVehicle.arrivalRange(left, seconds, now)!!.centralSocPercent
    }

    /** Seen on the emulator: 11 % announced, 34 % after 5 km, and the alert taken back. */
    @Test
    fun aTownAddedOnTheWayDoesNotMakeTheArrivalClimb() {
        start(100.0, RouteSegment(6.0, 43.0), RouteSegment(172.0, 70.0))
        drive(5.0, 43.0)
        type(86.0)
        follow(RouteSegment(6.0, 43.0), RouteSegment(203.0, 70.0))
        val first = arrival()
        drive(6.0, 43.0).forEach { assertEquals(first, it, 1.0) }
    }

    @Test
    fun aJamAtTheStartSaysNothingOfTheMotorway() {
        for (obd in listOf(false, true)) {
            level = 90.0
            start(90.0, RouteSegment(200.0, 110.0))
            if (obd) adapter.read(level)
            val first = arrival()
            val seen = drive(5.0, 20.0, obd)
            assertTrue("$first then ${seen.max()}", seen.max() < first + 2.0)
            over()
        }
    }

    @Test
    fun aFrugalTownSaysNothingOfTheMotorwayAfterIt() {
        for (obd in listOf(false, true)) {
            level = 90.0
            start(90.0, RouteSegment(10.0, 50.0), RouteSegment(190.0, 110.0))
            if (obd) adapter.read(level)
            val first = arrival()
            val seen = drive(10.0, 35.0, obd) + drive(5.0, 110.0, obd)
            assertTrue("$first then ${seen.max()}", seen.max() < first + 2.5)
            over()
        }
    }

    /** Held long enough, 110 where the route counts 130 is told: no jam, and the arrival follows it. */
    @Test
    fun aSlowerPaceOnTheMotorwayLiftsTheArrivalLittleByLittle() {
        start(100.0, RouteSegment(180.0, 130.0))
        val first = arrival()
        val truth =
            100 - VoltVehicle.estimator.routeKwh(listOf(RouteSegment(180.0, 110.0))) / car.usableCapacityKwh * 100
        val early = drive(5.0, 110.0).last()
        val half = drive(40.0, 110.0).last()
        val later = drive(45.0, 110.0).last()
        assertTrue("$first then $early", early < first + 2.0)
        assertTrue("$first then $half, really $truth", half > (first + truth) / 2)
        assertTrue("$first then $later, really $truth", later > truth - 2.0 && later < truth + 1)
    }
}

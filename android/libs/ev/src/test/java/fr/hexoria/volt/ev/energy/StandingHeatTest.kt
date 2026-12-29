package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.PriorityVehicleDataProvider
import fr.hexoria.volt.ev.RouteAheadSource
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.SocEstimator
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeReplanner
import fr.hexoria.volt.ev.range.LearnedConsumption
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The heating goes on at the lights and in a queue, and the level followed without an adapter counts it. */
class StandingHeatTest {
    private var now = 1_700_000_000_000L
    private val kona = VehicleProfile.HYUNDAI_KONA_SX2_48
    private val typed = ManualVehicleDataProvider { now }
    private val estimate = SocEstimator(
        { VoltVehicle.followedKwh(it, nowMs = now) },
        { kona.usableCapacityKwh },
        { now },
        standingKwh = { ms, at, raw -> VoltVehicle.standingKwh(ms, at, raw, now) },
    )

    @Before
    fun setUp() {
        VoltVehicle.use(PriorityVehicleDataProvider(listOf(typed, estimate)) { now }, kona)
        VoltVehicle.useEnergyModel(EnergyParamsCatalog.forProfile(kona), LearnedConsumption())
        weather(0.0)
        typed.enter(60.0)
        estimate.anchor(typed.lastBattery!!)
        estimate.onFix(0.0, now)
        VoltVehicle.setNavigating(true, now)
    }

    @After
    fun tearDown() {
        VoltVehicle.charging = null
        VoltVehicle.routeAhead = null
        VoltVehicle.setWeather(null)
        VoltVehicle.setNavigating(false, now)
        VoltVehicle.useLegacyEnergyModel()
        VoltVehicle.use(null, VehicleProfile.GENERIC_EV)
    }

    private fun weather(tempC: Double) = VoltVehicle.setWeather(
        WeatherField(
            (0..5).map {
                WeatherPoint(49.0, 2.0, now + it * 3_600_000L, tempC, 0.0, 0.0, 0.0, now)
            },
            now,
        ),
    )

    private fun go(seconds: Int, kmh: Double) = repeat(seconds) {
        now += 1000
        estimate.onFix(kmh / 3.6, now, SocEstimator.Position(49.0, 2.0))
    }

    /** kWh gone from the level in [seconds] at [kmh]. */
    private fun used(seconds: Int, kmh: Double): Double {
        val before = estimate.lastBattery!!.socPercent
        go(seconds, kmh)
        return (before - estimate.lastBattery!!.socPercent) / 100 * kona.usableCapacityKwh
    }

    @Test
    fun fourMinutesStoppedInTheColdCostTheirHeating() {
        val model = PhysicsEnergyModel(EnergyParamsCatalog.forProfile(kona))
        val expected = (model.params.baseAuxKw + model.hvacKw(0.0)) * 4 / 60
        assertTrue("$expected", expected > 0.1)
        assertEquals(expected, used(240, 0.0), 0.05)
        weather(20.0)
        go(60, 50.0)
        // The level moves by steps of 0.1 point.
        assertTrue(used(240, 0.0) < expected / 2)
    }

    @Test
    fun aLongStopAChargeOrNoGuidanceCostNothingMore() {
        used(300, 0.0)
        assertEquals(0.0, used(1200, 0.0), 0.06)
        go(60, 50.0)
        val level = BatteryState(60.0, now, DataOrigin.ESTIMATED)
        VoltVehicle.charging = { VoltVehicle.Charging(level, null) }
        assertEquals(0.0, used(240, 0.0), 0.06)
        VoltVehicle.charging = null
        VoltVehicle.setNavigating(false, now)
        go(60, 50.0)
        assertEquals(0.0, used(240, 0.0), 0.06)
    }

    /** The stops cost their heating once: the arrival does not take them for the way the car is driven. */
    @Test
    fun aQueueDoesNotSpoilTheRestOfTheTrip() {
        val route = listOf(RouteSegment(100.0, 100.0))
        fun arrival(km: Double) = VoltVehicle.arrivalRange(100 - km, (100 - km) * 36, now)!!.centralSocPercent
        VoltVehicle.routeAhead = RouteAheadSource { left -> ChargeReplanner.remaining(route, 100 - left) }
        for (km in 1..30) {
            go(36, 100.0)
            arrival(km.toDouble())
        }
        val before = arrival(30.0)
        val level = estimate.lastBattery!!.socPercent
        repeat(5) {
            go(120, 0.0)
            go(9, 20.0)
        }
        val lost = level - estimate.lastBattery!!.socPercent
        assertTrue("$lost", lost > 0.5)
        assertEquals(before - lost, arrival(30.25), 0.3)
    }

    /** A long meal in the cold: the cabin is warmed again when leaving, in the arrival and in the level followed. */
    @Test
    fun theCabinIsWarmedAgainAfterALongPause() {
        val route = listOf(RouteSegment(200.0, 100.0, lat = 49.0, lon = 2.0))
        VoltVehicle.routeAhead = RouteAheadSource { left -> ChargeReplanner.remaining(route, 200 - left) }
        var toGo = 200.0
        fun left() = VoltVehicle.arrivalRange(toGo, toGo * 36, now)!!.centralSocPercent
        fun tenKm(): Double {
            val before = estimate.lastBattery!!.socPercent
            repeat(10) {
                go(36, 100.0)
                toGo -= 1
                left()
            }
            return before - estimate.lastBattery!!.socPercent
        }
        repeat(3) { tenKm() }
        val warm = tenKm()
        go(15 * 60, 0.0)
        assertEquals("still warm", 0.0, tenKm() - warm, 0.2)
        go(29 * 60, 0.0)
        val before = left()
        go(60 * 60, 0.0)
        val heat = tenKm() - warm
        assertTrue("the level on the way: $heat", heat in 0.3..1.0)
        assertTrue("and the arrival, all of it, once: $before then ${left()}", before - left() in heat..1.5)
    }
}

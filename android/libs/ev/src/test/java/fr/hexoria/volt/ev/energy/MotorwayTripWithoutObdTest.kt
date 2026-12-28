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
import fr.hexoria.volt.ev.charge.ArrivalNow
import fr.hexoria.volt.ev.charge.ChargeReplanner
import fr.hexoria.volt.ev.charge.ChargeWatch
import fr.hexoria.volt.ev.range.LearnedConsumption
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A long motorway trip of a small battery with nothing but typed levels: guidance, a charge, the level corrected on
 * leaving, guidance again. SYNTHETIC route.
 */
class MotorwayTripWithoutObdTest {
    private var now = 1_700_000_000_000L
    private val kona = VehicleProfile.HYUNDAI_KONA_SX2_48
    private val typed = ManualVehicleDataProvider { now }
    private val estimate = SocEstimator(
        { km, kmh -> VoltVehicle.estimator.segmentKwh(RouteSegment(km, kmh)) },
        { kona.usableCapacityKwh },
        { now },
    )
    private val hub = PriorityVehicleDataProvider(listOf(typed, estimate)) { now }

    @After
    fun tearDown() {
        VoltVehicle.routeAhead = null
        VoltVehicle.setNavigating(false, now)
        VoltVehicle.useLegacyEnergyModel()
        VoltVehicle.use(null, VehicleProfile.GENERIC_EV)
    }

    private fun type(percent: Double) {
        typed.enter(percent)
        val hourKwh = VoltVehicle.estimator.segmentKwh(RouteSegment(90.0, 90.0))
        typed.setDriving(ManualVehicleDataProvider.drivingBudgetMs(kona.usableCapacityKwh, hourKwh))
        estimate.anchor(typed.lastBattery!!)
        estimate.onFix(0.0, now)
    }

    /** Drives [km] at [kmh] on a route of the same length; every 10 s the guidance reads the level and the arrival. */
    private fun drive(km: Double, kmh: Double): List<Pair<BatteryState, ArrivalNow>> {
        val route = listOf(RouteSegment(km, kmh))
        VoltVehicle.routeAhead = RouteAheadSource { left -> ChargeReplanner.remaining(route, km - left) }
        VoltVehicle.setNavigating(true, now)
        val seen = ArrayList<Pair<BatteryState, ArrivalNow>>()
        val steps = (km / kmh * 360).toInt()
        for (i in 1..steps) {
            repeat(10) {
                now += 1000
                estimate.onFix(kmh / 3.6, now)
            }
            val left = km - i * kmh / 360
            if (left < 1) break
            val level = VoltVehicle.freshBattery(now)
            assertNotNull("no level any more $left km before the end", level)
            val range = VoltVehicle.arrivalRange(left, left / kmh * 3600, now)!!
            seen += level!! to ArrivalNow(now, left, range.centralSocPercent, range.prudentSocPercent)
        }
        return seen
    }

    private fun check(seen: List<Pair<BatteryState, ArrivalNow>>) {
        // The arrival announced holds, and its prudent figure never swings into an alarm by itself.
        val first = seen.first().second
        seen.forEach { (level, arrival) ->
            assertTrue(
                "$level",
                level.uncertaintyPoints == null || level.uncertaintyPoints!! >= SocEstimator.TYPED_POINTS,
            )
            assertEquals(first.percent, arrival.percent, 2.0)
            assertEquals(first.prudentPercent, arrival.prudentPercent, 6.0)
            assertTrue("$arrival", arrival.prudentPercent > first.prudentPercent - 1)
            assertTrue(arrival.prudentPercent < arrival.percent)
        }
        // The typed level gives way to the estimate within minutes, without the sudden drop of « 90 % » to « 76 % ».
        val typedFor = seen.count { it.first.origin == DataOrigin.MANUAL } * 10
        assertTrue("$typedFor s", typedFor < 4 * 60)
        seen.zipWithNext { a, b -> assertTrue("$a then $b", a.first.socPercent - b.first.socPercent < 2.5) }
        seen.drop(typedFor / 10).zipWithNext { a, b -> assertTrue(b.first.socPercent <= a.first.socPercent) }
        val errors = seen.mapNotNull { it.first.uncertaintyPoints }
        errors.zipWithNext { a, b -> assertTrue("$a then $b", b >= a) }
        assertTrue("${errors.first()} then ${errors.last()}", errors.last() > errors.first() + 3)
    }

    /** Seen on the emulator: 18 % announced on leaving the charger, then 34 % on the panel for the same road. */
    @Test
    fun aChargeBelowTheLevelOfTheStartIsNotEnergySaved() {
        VoltVehicle.use(hub, kona)
        VoltVehicle.useEnergyModel(EnergyParamsCatalog.forProfile(kona), LearnedConsumption())
        val route = listOf(RouteSegment(60.0, 90.0), RouteSegment(110.0, 110.0))
        val rest = 110.0
        val onlyModel = 90 - VoltVehicle.estimator.routeKwh(route.drop(1)) / kona.usableCapacityKwh * 100
        type(100.0)
        VoltVehicle.routeAhead = RouteAheadSource { left -> ChargeReplanner.remaining(route, 170 - left) }
        VoltVehicle.setNavigating(true, now)
        for (s in 1..2400) {
            now += 1000
            estimate.onFix(25.0, now)
            if (s % 5 == 0) VoltVehicle.arrivalRange(170 - s * 0.025, 5400.0, now)
        }
        now += 25 * 60_000L
        type(90.0)
        val leaving = VoltVehicle.arrivalRange(rest, 3600.0, now)!!
        assertEquals(onlyModel, leaving.centralSocPercent, 2.0)
        assertTrue("$leaving", leaving.prudentSocPercent < onlyModel - 2)
        // And it stays so on the way.
        for (s in 1..1200) {
            now += 1000
            estimate.onFix(110 / 3.6, now)
            val left = rest - s * 110 / 3600.0
            val seen = VoltVehicle.arrivalRange(left, left / 110 * 3600, now)!!
            assertEquals("$left km", onlyModel, seen.centralSocPercent, 2.5)
        }
    }

    /** The shortage after such a charge is told in the first kilometres, not once the battery is nearly empty. */
    @Test
    fun aShortageAfterAChargeIsToldAtOnce() {
        VoltVehicle.use(hub, kona)
        VoltVehicle.useEnergyModel(EnergyParamsCatalog.forProfile(kona), LearnedConsumption())
        val route = listOf(RouteSegment(60.0, 90.0), RouteSegment(110.0, 110.0))
        val need = VoltVehicle.estimator.routeKwh(route.drop(1)) / kona.usableCapacityKwh * 100
        type(need + 8)
        VoltVehicle.routeAhead = RouteAheadSource { left -> ChargeReplanner.remaining(route, 170 - left) }
        VoltVehicle.setNavigating(true, now)
        for (s in 1..2400) {
            now += 1000
            estimate.onFix(25.0, now)
            if (s % 5 == 0) VoltVehicle.arrivalRange(170 - s * 0.025, 5400.0, now)
        }
        now += 10 * 60_000L
        assertTrue("charged", VoltVehicle.freshBattery(now)!!.socPercent < need - 5)
        // Left with 4 points more than the road takes, still under the level of the start.
        type(need + 4)
        val watch = ChargeWatch(10.0, 10.0)
        val told = (1..1800).firstOrNull { s ->
            now += 1000
            estimate.onFix(110 / 3.6, now)
            val left = 110 - s * 110 / 3600.0
            val range = VoltVehicle.arrivalRange(left, left / 110 * 3600, now)!!
            val arrival = ArrivalNow(now, left, range.centralSocPercent, range.prudentSocPercent)
            watch.update(arrival, null) == ChargeWatch.Verdict.PROPOSE
        }
        assertTrue("told after $told s", told != null && told < 10 * 60)
    }

    @Test
    fun theLevelAndItsWarningsLastFromTheStartToTheArrival() {
        VoltVehicle.use(hub, kona)
        VoltVehicle.useEnergyModel(EnergyParamsCatalog.forProfile(kona), LearnedConsumption())
        type(100.0)
        val out = drive(85.0, 125.0)
        check(out)
        val used = 100 - out.last().first.socPercent
        assertTrue("$used points: the estimate used to be dropped after 24", used > 28)

        // 25 minutes at the charger, then the level read on the dashboard.
        now += 25 * 60_000L
        type(88.0)
        assertEquals(88.0, VoltVehicle.freshBattery(now)!!.socPercent, 0.0)
        val back = drive(110.0, 125.0)
        check(back)
        assertTrue("${back.last()}", 88 - back.last().first.socPercent > 35)

        // The shortage is still seen at the end of such a stretch, on the prudent figure.
        val watch = ChargeWatch(10.0, 10.0)
        type(back.last().first.socPercent)
        val short = drive(150.0, 125.0)
        val verdicts = short.map { (_, arrival) -> watch.update(arrival, null) }
        assertTrue("$verdicts", ChargeWatch.Verdict.PROPOSE in verdicts)
    }

    /**
     * Emulator: left at 100 %, the level was dropped at 17 %, 14 km before the charger, and the guidance went back to
     * the figures of the plan, higher than its own. It must last, and warn, down to an empty battery.
     */
    @Test
    fun aFullBatteryIsFollowedDownToTheEnd() {
        VoltVehicle.use(hub, kona)
        VoltVehicle.useEnergyModel(EnergyParamsCatalog.forProfile(kona), LearnedConsumption())
        type(100.0)
        // Else the length depends on the hour of the test: the nights are colder than the days.
        VoltVehicle.setNavigating(true, now)
        val points = VoltVehicle.estimator.segmentKwh(RouteSegment(1.0, 125.0)) / kona.usableCapacityKwh * 100
        val seen = drive(97 / points, 125.0)
        seen.zipWithNext { a, b -> assertTrue("$a then $b", b.first.socPercent < a.first.socPercent + 0.1) }
        seen.forEach { assertEquals(seen.first().second.percent, it.second.percent, 2.0) }
        val level = seen.last().first
        assertTrue("$level", level.socPercent < 6)
        val watch = ChargeWatch(10.0, 10.0)
        assertTrue(ChargeWatch.Verdict.PROPOSE in seen.map { watch.update(it.second, null) })
    }
}

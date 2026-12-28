package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.BaseVehicleDataProvider
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.RouteAheadSource
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.energy.EnergyFixtures.E208
import fr.hexoria.volt.ev.range.LearnedConsumption
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Emulator, 28/12: 10 % on arrival, then 16 % once other stops were accepted. The change leaves the guidance for a
 * moment, and what the trip had shown was forgotten.
 *
 * The truth here is [TRUE_KWH_PER_KM], a figure of this test and not of the engine. SYNTHETIC trip.
 */
class TripMemoryTest {
    private class Battery : BaseVehicleDataProvider() {
        override fun start() = Unit

        override fun stop() = Unit

        fun read(soc: Double, atMs: Long) = publish(
            ConnectionState.CONNECTED,
            BatteryState(
                soc,
                atMs,
                DataOrigin.MEASURED,
                source = TelemetrySource.OBD2,
                trust = DataTrust.VALIDATED_ON_VEHICLE,
            ),
        )

        fun type(soc: Double, atMs: Long) = publish(
            ConnectionState.CONNECTED,
            BatteryState(soc, atMs, DataOrigin.MANUAL, source = TelemetrySource.MANUAL),
        )
    }

    private val battery = Battery()
    private var target: TripTarget? = HOME
    private var soc = 0.0
    private var leftKm = 0.0
    private var now = 0L
    private val truth get() = soc - leftKm * TRUE_KWH_PER_KM / VoltVehicle.capacity(now).kwhPerPoint

    @Before
    fun setUp() {
        VoltVehicle.use(battery, E208)
        VoltVehicle.useEnergyModel(EnergyParamsCatalog.forProfile(E208), LearnedConsumption())
        VoltVehicle.routeAhead = RouteAheadSource { listOf(RouteSegment(it, KMH)) }
        VoltVehicle.tripMemories.target = { target }
        now = 0L
    }

    @After
    fun tearDown() {
        VoltVehicle.tripMemories.target = null
        VoltVehicle.tripMemories.last = null
        VoltVehicle.setNavigating(false, now)
        VoltVehicle.useLegacyEnergyModel()
        VoltVehicle.use(null, VehicleProfile.GENERIC_EV)
    }

    private fun arrival(): Double {
        battery.read(soc, now)
        return VoltVehicle.arrivalSocPercent(leftKm, leftKm / KMH * 3600, now)!!
    }

    private fun drive(km: Double): Double {
        var shown = 0.0
        repeat(km.toInt()) {
            leftKm -= 1
            now += (3_600_000 / KMH).toLong()
            soc -= TRUE_KWH_PER_KM / VoltVehicle.capacity(now).kwhPerPoint
            shown = arrival()
        }
        return shown
    }

    /** 100 km driven by a car that uses more than the model says; the arrival it shows is then close to the truth. */
    private fun hungryTrip(): Double {
        soc = 95.0
        leftKm = 180.0
        VoltVehicle.setNavigating(true, now)
        val first = arrival()
        assertTrue("the model alone hopes for more: $first, truth $truth", first > truth + 5)
        val shown = drive(100.0)
        assertEquals(truth, shown, 2.0)
        return shown
    }

    /** The rest of the trip as the preparation and the check after a charge count it. */
    private fun prepared() = soc - VoltVehicle.planningEstimator(now).segmentKwh(RouteSegment(leftKm, KMH)) /
        VoltVehicle.capacity(now).kwhPerPoint

    /** A stop added, removed or replaced: back to the preparation, another route, then the guidance again. */
    private fun changeStops(detourKm: Double) {
        VoltVehicle.setNavigating(false, now)
        leftKm += detourKm
        now += 5_000
        VoltVehicle.routeChanged(now)
        assertEquals("in the preparation, $detourKm km more", truth, prepared(), 2.0)
        VoltVehicle.setNavigating(true, now)
    }

    @Test
    fun changingTheStopsNeverMakesTheArrivalBetter() {
        for (detourKm in listOf(0.0, 6.0, -4.0)) {
            setUp()
            hungryTrip()
            changeStops(detourKm)
            assertEquals("guidance, $detourKm km more", truth, arrival(), 2.0)
            assertEquals("then", truth, drive(20.0), 2.0)
            VoltVehicle.setNavigating(false, now)
            VoltVehicle.tripMemories.last = null
        }
    }

    @Test
    fun severalChangesInARowNeitherForgetNorCountTwice() {
        hungryTrip()
        repeat(5) {
            changeStops(1.0)
            assertEquals("change $it", truth, arrival(), 2.0)
        }
        assertEquals(truth, drive(30.0), 2.0)
    }

    @Test
    fun aRerouteInGuidanceKeepsIt() {
        hungryTrip()
        leftKm += 8
        VoltVehicle.routeChanged(now)
        assertEquals(truth, arrival(), 2.0)
        assertEquals(truth, drive(20.0), 2.0)
    }

    /** Emulator, 28/12: 42 % on the charging screen, 47 % in the guidance that went on, 42 % once started again. */
    @Test
    fun aChargeInGuidanceKeepsIt() {
        for (points in listOf(1.0, 60.0)) {
            setUp()
            hungryTrip()
            // Read on the car, the level climbs step by step.
            repeat(30) {
                now += 60_000
                soc += points / 2
                if (soc <= 95) arrival()
            }
            soc = 90.0
            assertEquals("leaving, steps of ${points / 2}", truth, arrival(), 2.0)
            assertEquals("the preparation says the same", truth, prepared(), 2.0)
            assertEquals("then", truth, drive(20.0), 2.0)
            VoltVehicle.setNavigating(false, now)
            VoltVehicle.tripMemories.last = null
        }
    }

    @Test
    fun aChargeInGuidanceKeepsItWithoutObd2() {
        soc = 95.0
        leftKm = 180.0
        VoltVehicle.setNavigating(true, now)
        typed(soc)
        repeat(100) {
            leftKm -= 1
            now += (3_600_000 / KMH).toLong()
        }
        soc -= 100 * TRUE_KWH_PER_KM / VoltVehicle.capacity(now).kwhPerPoint
        typed(soc)
        val ratio = VoltVehicle.inTripRatio(now)
        assertTrue("$ratio", ratio > 1.05)
        VoltVehicle.tripEnergy.afterCharge()
        soc += 10
        typed(soc)
        assertEquals("a short charge", ratio, VoltVehicle.inTripRatio(now), 0.02)
        soc = 85.0
        typed(soc)
        assertEquals("a long one nobody told of", ratio, VoltVehicle.inTripRatio(now), 0.02)
    }

    /**
     * Emulator: a frugal start, a new route, then 18 % read at the charger where more was expected. The charge dropped
     * the last stretch alone, and the frugal one before the new route made the arrival better still: 68 % for 47 %.
     */
    @Test
    fun aFrugalStartDoesNotComeBackAfterACharge() {
        soc = 95.0
        leftKm = 250.0
        VoltVehicle.setNavigating(true, now)
        typed(95.0)
        leftKm -= 60
        now += 2_000_000
        typed(82.0)
        VoltVehicle.routeChanged(now)
        typed(82.0)
        assertTrue("${VoltVehicle.inTripRatio(now)}", VoltVehicle.inTripRatio(now) < 0.95)
        leftKm -= 70
        now += 3_000_000
        typed(18.0)
        val ratio = VoltVehicle.inTripRatio(now)
        assertTrue("$ratio", ratio > 1.05)
        VoltVehicle.tripEnergy.afterCharge()
        now += 1_800_000
        typed(95.0)
        assertEquals("leaving", ratio, VoltVehicle.inTripRatio(now), 0.02)
        VoltVehicle.setNavigating(false, now)
        VoltVehicle.setNavigating(true, now)
        typed(95.0)
        assertEquals("started again", ratio, VoltVehicle.inTripRatio(now), 0.02)
    }

    /** Typed 13 points too low, then put right: the mistake is not taken for a hungry car. */
    @Test
    fun aTypedLevelPutRightLeavesNothingBehind() {
        soc = 80.0
        leftKm = 150.0
        VoltVehicle.setNavigating(true, now)
        typed(80.0)
        leftKm -= 5
        now += 180_000
        typed(65.0)
        assertTrue("${VoltVehicle.inTripRatio(now)}", VoltVehicle.inTripRatio(now) > 1.05)
        typed(78.0)
        assertEquals(1.0, VoltVehicle.inTripRatio(now), 0.01)
    }

    private fun typed(level: Double): Double {
        battery.type(level, now)
        return VoltVehicle.arrivalSocPercent(leftKm, leftKm / KMH * 3600, now)!!
    }

    @Test
    fun aChargeWithTheGuidanceStoppedKeepsIt() {
        hungryTrip()
        VoltVehicle.setNavigating(false, now)
        now += 45 * 60_000L
        soc = 80.0
        VoltVehicle.routeChanged(now)
        assertEquals(truth, prepared(), 2.0)
        VoltVehicle.setNavigating(true, now)
        assertEquals(truth, arrival(), 2.0)
    }

    @Test
    fun voltNavClosedOnTheWayKeepsIt() {
        var saved: String? = null
        VoltVehicle.tripMemories.onChange = { saved = it.encode() }
        hungryTrip()
        VoltVehicle.tripMemories.onChange = null
        // Another process: nothing in memory but what was written.
        VoltVehicle.tripMemories.last = null
        VoltVehicle.setNavigating(false, now)
        VoltVehicle.tripMemories.last = TripMemory.decode(saved)
        now += 60_000
        VoltVehicle.routeChanged(now)
        VoltVehicle.setNavigating(true, now)
        assertEquals(truth, arrival(), 2.0)
    }

    @Test
    fun anotherTripOrAnotherCarStartsFromTheModel() {
        hungryTrip()
        VoltVehicle.setNavigating(false, now)
        assertTrue("${VoltVehicle.inTripRatio(now)}", VoltVehicle.inTripRatio(now) > 1.05)
        target = HOME.copy(vehicle = "other")
        VoltVehicle.routeChanged(now)
        assertEquals("another car", 1.0, VoltVehicle.inTripRatio(now), 0.0)
        target = HOME.copy(destination = "elsewhere")
        VoltVehicle.routeChanged(now)
        assertTrue("another destination, chosen on the way", VoltVehicle.inTripRatio(now) > 1.05)
        val later = now + TripMemory.SAME_DRIVE_MS + 1
        assertEquals("another trip", 1.0, VoltVehicle.inTripRatio(later), 0.0)
        target = HOME
        VoltVehicle.routeChanged(now)
        assertTrue("the same trip after a meal", VoltVehicle.inTripRatio(later) > 1.05)
        assertEquals("tomorrow", 1.0, VoltVehicle.inTripRatio(now + 12 * 3_600_000L), 0.0)
    }

    @Test
    fun aFrugalDriveCountsForItsOwnTripOnly() {
        val frugal = TripMemory(HOME, 0L, 0.85, 8.5, 10.0, true, listOf(10.0))
        assertTrue(frugal.countsFor(HOME, 60_000L))
        assertTrue(!frugal.countsFor(HOME.copy(destination = "elsewhere"), 60_000L))
        assertTrue("no destination known", !frugal.countsFor(HOME.copy(destination = null), 60_000L))
    }

    @Test
    fun whatIsWrittenIsReadAgain() {
        val memory = TripMemory(HOME, 123L, 1.2, 12.0, 10.0, true, listOf(1.5, 0.0, 8.5))
        assertEquals(memory, TripMemory.decode(memory.encode()))
        assertNull(TripMemory.decode(null))
        assertNull(TripMemory.decode("a;b"))
        assertNull(TripMemory.decode("car;place;x;1.2;12;10;true;1"))
    }

    private companion object {
        const val KMH = 110.0

        /** Of the battery, above what the model says at this speed. */
        const val TRUE_KWH_PER_KM = 0.25
        val HOME = TripTarget("car", "49.0000,2.0000")
    }
}

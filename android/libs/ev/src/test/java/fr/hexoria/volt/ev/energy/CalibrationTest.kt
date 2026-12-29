package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.GarageFile
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.range.CalibrationSample
import fr.hexoria.volt.ev.range.EnergyCalibration
import fr.hexoria.volt.ev.range.LearnedConsumption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** SYNTHETIC learning windows. */
class CalibrationTest {
    private fun s(ratio: Double, km: Double = 30.0, speed: Double = 80.0, temp: Double? = 5.0, wet: Boolean = false) =
        CalibrationSample(ratio, km, speed, temp, wet, measured = true)

    @Test
    fun oneTripNeverOverfits() {
        // 30 km at +30 %: the factor moves by 30 / 130 of the gap only.
        assertEquals(1 + 0.3 * 30 / 130, EnergyCalibration.globalFactor(listOf(s(1.3))), 1e-9)
    }

    @Test
    fun manyTripsConvergeTowardsTheirMedian() {
        val samples = List(20) { s(if (it % 2 == 0) 1.10 else 1.14) }
        val factor = EnergyCalibration.globalFactor(samples)
        assertTrue("$factor", factor in 1.08..1.14)
    }

    @Test
    fun anOutlierIsLeftOutOnceThereIsEnoughHistory() {
        val samples = List(6) { s(1.05) } + s(1.55)
        val kept = EnergyCalibration.inliers(samples)
        assertEquals(6, kept.size)
        // The median does not follow the odd trip either way.
        assertEquals(EnergyCalibration.globalFactor(List(6) { s(1.05) }), EnergyCalibration.globalFactor(kept), 1e-9)
    }

    @Test
    fun bandsAdjustOnlyWithEnoughDrivingInThem() {
        val motorway = List(6) { s(1.25, km = 40.0, speed = 120.0) }
        val town = List(6) { s(1.0, km = 40.0, speed = 30.0) }
        val all = motorway + town
        val global = EnergyCalibration.globalFactor(all)
        val fast = EnergyCalibration.factor(all, global, 125.0, 5.0, false)
        val slow = EnergyCalibration.factor(all, global, 30.0, 5.0, false)
        assertTrue("$fast $slow", fast > global && slow < fast && slow <= global)
        // 20 km in town alone is below the band minimum: the town band says nothing then.
        val fewTown = motorway + s(0.9, km = 20.0, speed = 30.0)
        val g = EnergyCalibration.globalFactor(fewTown)
        assertEquals(g * temperatureOnly(fewTown, g), EnergyCalibration.factor(fewTown, g, 30.0, 5.0, false), 1e-9)
    }

    /** The factor of [samples] for a speed outside every band with data (60 km/h: no window there). */
    private fun temperatureOnly(samples: List<CalibrationSample>, global: Double) =
        EnergyCalibration.factor(samples, global, 60.0, 5.0, false) / global

    @Test
    fun aFactorOfTheOldModelIsKeptButNotApplied() {
        val old = LearnedConsumption(factor = 1.35, trips = 4, km = 160.0, measured = true)
        val migrated = old.forEngine(EnergyEngine.VERSION)
        assertEquals(EnergyEngine.VERSION, migrated.engineVersion)
        assertEquals(1.35, migrated.legacyFactor!!, 0.0)
        assertEquals(1.0, migrated.effectiveFactor, 0.0)
        assertEquals(0, migrated.trips)
        assertEquals(migrated, migrated.forEngine(EnergyEngine.VERSION))
        assertNull(LearnedConsumption().forEngine(EnergyEngine.VERSION).legacyFactor)
    }

    private fun learnedBefore(vararg samples: CalibrationSample) = LearnedConsumption(
        factor = 1.1,
        trips = samples.size,
        km = samples.sumOf { it.km },
        measured = true,
        engineVersion = EnergyEngine.PREVIOUS_VERSION,
        samples = samples.toList(),
    ).forEngine(EnergyEngine.VERSION)

    /** Compared with a flat calm road, a thrifty past may have been the wind behind: only a hungry one is believed. */
    @Test
    fun whatThePreviousEngineLearnedStartsTheLearningOnTheCautiousSideOnly() {
        val hungry = learnedBefore(s(1.3, km = 150.0), s(1.3, km = 150.0))
        assertEquals(1.225, hungry.startingFrom(1.0).factorFor(100.0, 15.0, false), 1e-9)
        assertEquals(1.4, hungry.startingFrom(1.4).factorFor(100.0, 15.0, false), 1e-9)
        val thrifty = learnedBefore(s(0.8, km = 150.0), s(0.8, km = 150.0))
        assertEquals(1.0, thrifty.startingFrom(1.0).factorFor(100.0, 15.0, false), 1e-9)
        assertEquals(0.95, thrifty.startingFrom(0.95).factorFor(100.0, 15.0, false), 1e-9)
        assertEquals(1.0, learnedBefore(s(1.5, km = 25.0)).startingFrom(1.0).factorFor(100.0, 15.0, false), 1e-9)
        assertEquals(1.0, hungry.cleared().startingFrom(1.0).factorFor(100.0, 15.0, false), 1e-9)
    }

    /** The previous engine took the rain for a greedy car: this one counts the rain, and must not count it twice. */
    @Test
    fun aRainyPastIsNotCountedOnTopOfTheRain() {
        val rainy = learnedBefore(s(1.2, km = 150.0, wet = true), s(1.2, km = 150.0, wet = true))
        assertEquals(1.0, rainy.startingFrom(1.0).factorFor(110.0, 15.0, true), 1e-9)
        val both = learnedBefore(s(1.1, km = 50.0), s(1.1, km = 50.0), s(1.5, km = 90.0, wet = true))
        assertEquals(1.05, both.startingFrom(1.0).factorFor(110.0, 15.0, true), 1e-9)
    }

    /** The other way round: a car as the road tests, driven in the rain with this engine, teaches nothing. */
    @Test
    fun aRainyTripLeavesTheConsumptionWhereItIs() {
        val road = RouteSegment(60.0, 110.0)
        val rain = SegmentConditions(15.0, precipitationMmH = PhysicsEnergyModel.HEAVY_RAIN_MM_H)
        val model = PhysicsEnergyModel(EnergyParamsCatalog.forProfile(EnergyFixtures.E208))
        val dryKwh = model.segment(road, SegmentConditions(15.0)).totalWh / 1000
        val usedKwh = dryKwh + 0.040 * road.lengthKm
        val ratio = usedKwh / (model.segment(road, rain).totalWh / 1000)
        assertEquals(1.0, ratio, 0.03)
        assertTrue(usedKwh / dryKwh > 1.15)
        val learned = LearnedConsumption(
            factor = EnergyCalibration.globalFactor(List(3) { s(ratio, km = 60.0, speed = 110.0, wet = true) }),
            trips = 3,
            km = 180.0,
            engineVersion = EnergyEngine.VERSION,
            samples = List(3) { s(ratio, km = 60.0, speed = 110.0, wet = true) },
        )
        assertEquals(1.0, learned.factorFor(110.0, 15.0, true), 0.04)
    }

    /** The meter told the energy from the level: a cold battery stays known, whatever the engine. */
    @Test
    fun howTheLevelFallsWithAColdBatteryIsNotForgotten() {
        val cold = s(1.2, km = 60.0).copy(energyRatio = 1.0, packTempC = 4.0)
        val now = learnedBefore(cold, cold)
        assertEquals(EnergyCalibration.levelFactor(listOf(cold, cold), 4.0), now.levelFactorFor(4.0), 1e-9)
        assertTrue(now.levelFactorFor(4.0) > 1.15)
        // A new window with typed levels: the cold part of it is not learned a second time as consumption.
        assertTrue(now.consumptionOf(listOf(s(1.2).copy(packTempC = 4.0))).single().ratio < 1.05)
    }

    @Test
    fun theEstimatorAppliesTheLearnedBandsOnlyForItsEngine() {
        val learned = LearnedConsumption(
            factor = 1.1,
            trips = 5,
            km = 200.0,
            measured = true,
            engineVersion = EnergyEngine.VERSION,
            samples = List(5) { s(1.1, km = 40.0) },
        )
        val base = EnergyFixtures.at(5.0)
        val calibrated = fr.hexoria.volt.ev.EnergyConsumptionEstimator(
            EnergyFixtures.E208,
            physics = base.physics,
            environment = base.environment,
            learned = learned,
        )
        val segment = RouteSegment(10.0, 80.0)
        val ratio = calibrated.segmentKwh(segment) / base.segmentKwh(segment)
        assertEquals(1.1, ratio, 0.03)
        assertTrue(calibrated.contributions(segment).calibrationWh > 0)
        // Uncertainty narrows with learned km.
        assertTrue(calibrated.planningShare(segment) < base.planningShare(segment))
        val legacy = fr.hexoria.volt.ev.EnergyConsumptionEstimator(
            EnergyFixtures.E208,
            physics = base.physics,
            environment = base.environment,
            learned = learned.copy(engineVersion = EnergyEngine.LEGACY_VERSION),
        )
        assertEquals(base.segmentKwh(segment), legacy.segmentKwh(segment), 1e-12)
    }

    @Test
    fun theGarageFileKeepsTheWindowsAndReadsOldFiles() {
        val learned = LearnedConsumption(
            factor = 1.08,
            trips = 2,
            km = 60.0,
            measured = false,
            engineVersion = EnergyEngine.VERSION,
            samples = listOf(
                s(1.1).copy(energyRatio = 1.02, packTempC = 9.0),
                s(1.05, speed = Double.NaN, temp = null, wet = true),
            ),
            legacyFactor = 1.4,
            earlier = listOf(s(1.2)),
        )
        val vehicle = GarageVehicle.fromProfile(EnergyFixtures.E208).copy(learned = learned)
        val back = GarageFile.parse(GarageFile.toJson(Garage(listOf(vehicle), vehicle.id))).vehicle(vehicle.id)!!
        assertEquals(learned.copy(samples = emptyList()), back.learned.copy(samples = emptyList()))
        assertEquals(2, back.learned.samples.size)
        assertEquals(learned.samples[0], back.learned.samples[0])
        assertNull(back.learned.samples[1].energyRatio)
        assertTrue(back.learned.samples[1].speedKmh.isNaN() && back.learned.samples[1].wet)
        // A file written before energy-2.0: no engine, the factor belongs to the old model.
        val old = GarageFile.toJson(
            Garage(listOf(vehicle.copy(learned = LearnedConsumption(1.3, 3, 90.0, true))), vehicle.id),
        )
            .replace(",\"engine\":\"energy-1\"", "")
        assertEquals(EnergyEngine.LEGACY_VERSION, GarageFile.parse(old).vehicle(vehicle.id)!!.learned.engineVersion)
    }

    /**
     * Cold trips that were also town trips: the extra consumption is one effect seen by two bands. Fitted one after
     * the other, cold town driving is not charged both band adjustments in full.
     */
    @Test
    fun correlatedBandsAreNotCountedTwice() {
        val coldTown = List(8) { s(1.30, km = 40.0, speed = 30.0, temp = 0.0) }
        val mildMotorway = List(8) { s(1.00, km = 40.0, speed = 120.0, temp = 15.0) }
        val all = coldTown + mildMotorway
        val global = EnergyCalibration.globalFactor(all)
        val f = EnergyCalibration.factor(all, global, 30.0, 0.0, false)
        assertTrue("cold town $f", f <= 1.30)
        // A town trip in mild weather keeps the town part: the speed band explained the history first.
        val mildTown = EnergyCalibration.factor(all, global, 30.0, 15.0, false)
        assertTrue("mild town $mildTown vs $global", mildTown > global)
    }
}

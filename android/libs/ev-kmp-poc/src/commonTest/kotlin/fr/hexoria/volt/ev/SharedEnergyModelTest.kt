package fr.hexoria.volt.ev

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Runs the unchanged libs/ev algorithms on every KMP target (JVM here; iOS simulator on a Mac). */
class SharedEnergyModelTest {
    private val e208 = VehicleProfile.PEUGEOT_E208_2020

    @Test
    fun chargingCurveInterpolates() {
        val curve = ChargingCurve(listOf(0.0 to 50.0, 50.0 to 100.0, 100.0 to 0.0))
        assertEquals(75.0, curve.powerKw(25.0), 1e-9)
        assertEquals(100.0, curve.peakKw, 1e-9)
    }

    @Test
    fun flatSegmentAtReferenceSpeedUsesReferenceConsumption() {
        val kwh = EnergyConsumptionEstimator(e208).segmentKwh(RouteSegment(10.0, e208.referenceSpeedKmh))
        assertEquals(e208.referenceConsumptionWhKm * 10.0 / 1000.0, kwh, 1e-9)
    }

    @Test
    fun routeEnergyIsTheSumOfItsSegments() {
        val estimator = EnergyConsumptionEstimator(e208)
        val segments = listOf(RouteSegment(12.0, 50.0), RouteSegment(30.0, 110.0, 120.0))
        assertEquals(segments.sumOf { estimator.segmentKwh(it) }, estimator.routeKwh(segments), 1e-9)
    }

    @Test
    fun learningMovesTheCorrectionTowardsTheMeasure() {
        val estimator = EnergyConsumptionEstimator(e208)
        estimator.learn(predictedKwh = 10.0, measuredKwh = 12.0, distanceKm = 60.0)
        assertTrue(estimator.correctionFactor > 1.0)
    }

    @Test
    fun climbingCostsMoreThanDescendingGivesBack() {
        val estimator = EnergyConsumptionEstimator(e208)
        val up = estimator.segmentKwh(RouteSegment(5.0, 80.0, 200.0))
        val down = estimator.segmentKwh(RouteSegment(5.0, 80.0, -200.0))
        val flat = estimator.segmentKwh(RouteSegment(5.0, 80.0))
        assertTrue(up - flat > flat - down)
    }
}

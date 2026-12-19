package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.energy.EnergyFixtures.E208
import fr.hexoria.volt.ev.energy.EnergyFixtures.E208_KWH_PER_POINT_SOH
import fr.hexoria.volt.ev.energy.EnergyFixtures.boufflersHesdin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Boufflers → Lidl Hesdin, 17/12/2026 evening (docs/volt/ENERGY_MODEL.md §1): e-208 2020, SoH 90.56 % read by OBD2,
 * departure 37 %, VoltNav predicted 34 %, the car arrived at about 30 % (7 points ± 1 of display rounding).
 *
 * The route is SYNTHETIC (see [EnergyFixtures.boufflersHesdin]); the physics parameters are the catalogue ones, with
 * no coefficient for this trip. The expected band is wide on purpose: it tests the order of magnitude, not a fit.
 */
class BoufflersHesdinScenarioTest {
    private val route = boufflersHesdin()

    private fun points(estimator: EnergyConsumptionEstimator) =
        estimator.routeKwh(route.segments) / E208_KWH_PER_POINT_SOH

    @Test
    fun theRouteIsAboutFifteenKilometres() {
        assertEquals(15.5, route.lengthKm, 0.1)
        assertTrue(route.hasAltitudes)
    }

    /**
     * The Alpha 3 model gave 3.7 points on this route (shown 37 → 34 %): no temperature, no heating, flat average
     * speed. It reproduces the prediction seen in the car, which supports the 15 km distance (28 km would have given
     * about 7 points, not 3).
     */
    @Test
    fun theLegacyModelReproducesTheOptimisticPrediction() {
        val legacy = EnergyConsumptionEstimator(E208)
        val avgSpeed = route.lengthKm / (route.segments.sumOf { it.lengthKm / it.speedKmh })
        val legacyPoints = legacy.segmentKwh(RouteSegment(route.lengthKm, avgSpeed)) / (E208.usableCapacityKwh / 100)
        assertEquals(3.7, legacyPoints, 0.3)
        val longPoints = legacy.segmentKwh(RouteSegment(28.0, avgSpeed)) / (E208.usableCapacityKwh / 100)
        assertTrue(longPoints > 6.0)
    }

    /**
     * Physics at 3 °C, cabin cold at departure. Energy-2.0 (Alpha 4 to 4.5.2) gave 6.0 points with a heat pump. Since
     * 4.5.3 the e-208's heater is unknown (sources disagree) and the light-load drivetrain losses are fitted on the
     * WLTP figure (EnergyParamsWltpTest), never on this trip: about 7.0 points, the middle of the 6-8 observed.
     * With a heat pump about 6.6, resistive about 7.5. Reported as is in ENERGY_MODEL.md, not tuned.
     */
    @Test
    fun physicsPredictsAboutSixToSevenPointsWithoutTripCoefficient() {
        val cold = EnergyEnvironment(measuredOutsideC = 3.0, cabinCold = true)
        val unknownHeater = points(EnergyFixtures.physics(env = cold))
        assertEquals(7.0, unknownHeater, 0.4)
        val heatPump = points(
            EnergyFixtures.physics(
                env = cold,
                params = EnergyParamsCatalog.PEUGEOT_E208_2020.copy(heater = HeaterKind.HEAT_PUMP),
            ),
        )
        assertTrue(heatPump in 6.0..unknownHeater)
        val resistive = points(
            EnergyFixtures.physics(
                env = cold,
                params = EnergyParamsCatalog.PEUGEOT_E208_2020.copy(heater = HeaterKind.RESISTIVE),
            ),
        )
        assertTrue(resistive in unknownHeater..8.0)
        // MET Norway forecast for Hesdin at 18 h UTC that evening: 5.8 °C (captured sample).
        val forecast = points(EnergyFixtures.physics(env = EnergyEnvironment(measuredOutsideC = 5.8, cabinCold = true)))
        assertTrue(forecast in 6.0..unknownHeater)
    }

    @Test
    fun theWinterGapIsExplainedByCauseNotByAFactor() {
        val est = EnergyFixtures.physics(env = EnergyEnvironment(measuredOutsideC = 3.0, cabinCold = true))
        val c = route.segments.map { est.contributions(it) }.reduce { a, b -> a + b }
        assertEquals(0.0, c.calibrationWh, 0.0)
        // Heating and warm-up, cold air/tyres/battery: together about a quarter of the energy (0.66 of 2.5 kWh).
        assertTrue("$c", c.auxWh + c.tempWh > c.totalWh / 4)
        assertTrue(c.elevationWh > 0 && c.regenWh < 0 && c.urbanWh > 0)
    }

    @Test
    fun thePrudentPredictionFallsInTheObservedSixToEightPoints() {
        val est = EnergyFixtures.physics(env = EnergyEnvironment(measuredOutsideC = 3.0, cabinCold = true))
        val p = EnergyPrediction.of(est, route.segments, elevationKnown = true)!!
        val prudentPoints = p.prudentKwh / E208_KWH_PER_POINT_SOH
        assertTrue("$prudentPoints", prudentPoints in 6.5..8.0)
        assertEquals(EnergyEngine.VERSION, p.engineVersion)
        assertTrue("not_calibrated" in p.fallbacks)
        // 4.5.3: 7.8 points prudent (observed 7 ± 1). At 37 %, the central arrival is 30 % (observed about 30), the
        // prudent 29 %. Energy-2.0 before 4.5.3: central 31 %, prudent 29-30 %.
        val report = EnergyReport.of(0L, p, 37.0, SocSource.OBD2, E208_KWH_PER_POINT_SOH)
        assertEquals(30.0, report.arrivalCentralSocPercent!!, 0.5)
        assertTrue(report.arrivalPrudentSocPercent!! in 28.5..29.5)
    }
}

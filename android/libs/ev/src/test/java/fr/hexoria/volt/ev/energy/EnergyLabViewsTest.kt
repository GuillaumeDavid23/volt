package fr.hexoria.volt.ev.energy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The energy lab shows the engine's own report: same total, same contributions, sources and fallbacks named. */
class EnergyLabViewsTest {
    @Test
    fun theViewCarriesTheReportFiguresUnchanged() {
        val segments = EnergyFixtures.boufflersHesdin().segments
        val prediction = EnergyPrediction.of(EnergyFixtures.at(3.0, cabinCold = true), segments, false)!!
        val inTrip = InTripEstimate(30.5, 28.0, 1.2, 1.1, 0.9, fromMeter = true, belowReserve = false)
        val report = EnergyReport.of(0L, prediction, 37.0, SocSource.OBD2, 0.419, inTrip)
        val view = EnergyLabViews.of(report)
        assertEquals(EnergyEngine.VERSION, view.engineVersion)
        assertEquals(prediction.centralKwh, view.predictedKwh!!, 1e-12)
        assertEquals(prediction.centralKwh * 1000, view.contributionsWh.values.sum(), 1e-6)
        assertTrue(view.fallbacks.contains("no_elevation"))
        assertTrue(view.fallbacks.contains("not_calibrated"))
        // Derived energy is named as such, never as a car figure.
        assertTrue(view.sources.joinToString(), view.sources.any { it.contains("derived from OBD2") })
        assertTrue(view.calibration!!.contains("not active"))
    }
}

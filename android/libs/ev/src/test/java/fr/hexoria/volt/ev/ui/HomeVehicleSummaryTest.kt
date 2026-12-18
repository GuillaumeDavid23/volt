package fr.hexoria.volt.ev.ui

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.TelemetryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeVehicleSummaryTest {
    private fun battery(soc: Double, origin: DataOrigin) = BatteryState(soc, TYPED_AT, origin)

    @Test
    fun noReadingShowsNoLevelNoRangeAndOffersTheUpdate() {
        val s = HomeVehicleSummary.of(null, TelemetryStatus.NO_SOURCE, null, measured = false)
        assertNull(s.percent)
        assertNull(s.rangeKm)
        assertNull(s.origin)
        assertNull(s.readAtMs)
        assertFalse(s.stale)
        assertTrue(s.offerUpdate)
    }

    @Test
    fun aRangeWithoutAReadingIsNeverShown() {
        assertNull(HomeVehicleSummary.of(null, TelemetryStatus.WAITING, 190.0, measured = false).rangeKm)
    }

    @Test
    fun typedLevelKeepsItsOriginTimeAndRange() {
        val s = HomeVehicleSummary.of(battery(81.6, DataOrigin.MANUAL), TelemetryStatus.MANUAL, 189.6, false)
        assertEquals(82, s.percent)
        assertEquals(190, s.rangeKm)
        assertEquals(DataOrigin.MANUAL, s.origin)
        assertEquals(TYPED_AT, s.readAtMs)
        assertTrue(s.offerUpdate)
    }

    @Test
    fun staleLevelIsMarkedAndHasNoRange() {
        val s = HomeVehicleSummary.of(battery(60.0, DataOrigin.MEASURED), TelemetryStatus.STALE, 150.0, false)
        assertTrue(s.stale)
        assertEquals(60, s.percent)
        assertNull(s.rangeKm)
    }

    @Test
    fun liveMeasureDoesNotOfferTheManualUpdate() {
        val s = HomeVehicleSummary.of(battery(55.0, DataOrigin.MEASURED), TelemetryStatus.LIVE_MEASURED, 120.0, true)
        assertFalse(s.offerUpdate)
        assertEquals(DataOrigin.MEASURED, s.origin)
    }

    @Test
    fun simulatedLevelKeepsItsOrigin() {
        val s = HomeVehicleSummary.of(battery(70.0, DataOrigin.SIMULATED), TelemetryStatus.LIVE_SIMULATED, 160.0, false)
        assertEquals(DataOrigin.SIMULATED, s.origin)
        assertTrue(s.offerUpdate)
    }

    @Test
    fun invalidRangeIsDropped() {
        val b = battery(50.0, DataOrigin.MANUAL)
        assertNull(HomeVehicleSummary.of(b, TelemetryStatus.MANUAL, Double.NaN, false).rangeKm)
        assertNull(HomeVehicleSummary.of(b, TelemetryStatus.MANUAL, -1.0, false).rangeKm)
    }

    @Test
    fun actionsStackFromFontScaleOnePointThreeOrOnNarrowScreens() {
        assertFalse(HomeLayout.stackActions(1.0f, 360))
        assertFalse(HomeLayout.stackActions(1.15f, 411))
        assertTrue(HomeLayout.stackActions(1.3f, 411))
        assertTrue(HomeLayout.stackActions(1.2999999f, 411))
        assertTrue(HomeLayout.stackActions(2.0f, 600))
        assertTrue(HomeLayout.stackActions(1.0f, 320))
    }

    private companion object {
        const val TYPED_AT = 1_766_044_680_000L
    }
}

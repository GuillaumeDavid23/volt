package fr.hexoria.volt.ev.ui

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.TelemetryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LevelStateTest {
    private fun battery(origin: DataOrigin, source: TelemetrySource) = BatteryState(60.0, 0L, origin, source = source)

    @Test
    fun noReadingIsUnknown() {
        assertEquals(LevelState.UNKNOWN, LevelState.of(null, TelemetryStatus.NO_SOURCE))
        assertEquals(LevelState.UNKNOWN, LevelState.of(null, TelemetryStatus.WAITING))
    }

    @Test
    fun eachFreshOriginHasItsOwnState() {
        val obd = battery(DataOrigin.MEASURED, TelemetrySource.OBD2)
        assertEquals(LevelState.MEASURED_OBD2, LevelState.of(obd, TelemetryStatus.LIVE_MEASURED))
        val car = battery(DataOrigin.MEASURED, TelemetrySource.CAR_HOST)
        assertEquals(LevelState.MEASURED_CAR, LevelState.of(car, TelemetryStatus.WAITING))
        val typed = battery(DataOrigin.MANUAL, TelemetrySource.MANUAL)
        assertEquals(LevelState.MANUAL, LevelState.of(typed, TelemetryStatus.MANUAL))
        val estimate = battery(DataOrigin.ESTIMATED, TelemetrySource.ESTIMATE)
        assertEquals(LevelState.ESTIMATED, LevelState.of(estimate, TelemetryStatus.ESTIMATED))
        val sim = battery(DataOrigin.SIMULATED, TelemetrySource.SIMULATOR)
        assertEquals(LevelState.SIMULATED, LevelState.of(sim, TelemetryStatus.LIVE_SIMULATED))
    }

    @Test
    fun anyOldReadingIsToConfirmWhateverItsOrigin() {
        DataOrigin.entries.forEach { origin ->
            val b = battery(origin, TelemetrySource.OBD2)
            assertEquals(origin.name, LevelState.OLD_TO_CONFIRM, LevelState.of(b, TelemetryStatus.STALE))
        }
    }

    @Test
    fun onlyFreshMeasuresAreDrawnWithoutWarning() {
        assertFalse(LevelState.MEASURED_OBD2.warn)
        assertFalse(LevelState.MEASURED_CAR.warn)
        listOf(
            LevelState.MANUAL,
            LevelState.ESTIMATED,
            LevelState.SIMULATED,
            LevelState.OLD_TO_CONFIRM,
            LevelState.UNKNOWN,
        ).forEach { assertTrue(it.name, it.warn) }
    }
}

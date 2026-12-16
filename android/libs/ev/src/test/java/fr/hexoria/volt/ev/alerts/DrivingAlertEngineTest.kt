package fr.hexoria.volt.ev.alerts

import fr.hexoria.volt.ev.ArrivalEstimate
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.notification.EvValueLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DrivingAlertEngineTest {
    private val on = AlertPreferences(enabled = true)
    private val wall = 1_000_000_000L

    private fun battery(soc: Double, origin: DataOrigin = DataOrigin.MEASURED, ageMs: Long = 0) =
        BatteryState(socPercent = soc, timestampMs = wall - ageMs, origin = origin)

    private fun snap(
        elapsedMs: Long,
        battery: BatteryState? = battery(50.0),
        arrival: ArrivalEstimate? = null,
        stopsAhead: Boolean = false,
        next: ChargingStopAhead? = null,
    ) = DrivingSnapshot(elapsedMs, wall, battery, true, arrival, stopsAhead, next, remainingKm = 40.0)

    @Test
    fun disabledByDefault() {
        val engine = DrivingAlertEngine()
        assertNull(engine.update(snap(0, battery(5.0)), AlertPreferences()))
    }

    @Test
    fun lowBatteryAlertsOnceThenRearmsAfterCharging() {
        val engine = DrivingAlertEngine()
        val first = engine.update(snap(0, battery(14.0)), on)
        assertEquals(AlertKind.BATTERY_LOW, first?.kind)
        assertEquals(EvValueLabel.MEASURED, first?.label)
        assertNull("no repeat", engine.update(snap(120_000, battery(13.0)), on))
        assertNull("hysteresis", engine.update(snap(240_000, battery(16.0)), on))
        engine.update(snap(360_000, battery(19.0)), on)
        assertEquals(AlertKind.BATTERY_LOW, engine.update(snap(480_000, battery(14.0)), on)?.kind)
    }

    @Test
    fun criticalBypassesTheGapAndSuppressesLow() {
        val engine = DrivingAlertEngine()
        assertEquals(AlertKind.BATTERY_LOW, engine.update(snap(0, battery(14.0)), on)?.kind)
        assertEquals(AlertKind.BATTERY_CRITICAL, engine.update(snap(1_000, battery(6.0)), on)?.kind)
        assertNull(engine.update(snap(200_000, battery(6.0)), on))
    }

    @Test
    fun simulatedDataNeverAlertsInProduction() {
        val engine = DrivingAlertEngine()
        assertNull(engine.update(snap(0, battery(5.0, DataOrigin.SIMULATED)), on))
        val debug = on.copy(allowSimulated = true)
        assertEquals(EvValueLabel.SIMULATED, engine.update(snap(1, battery(5.0, DataOrigin.SIMULATED)), debug)?.label)
    }

    @Test
    fun staleOrFutureReadingsNeverAlert() {
        val engine = DrivingAlertEngine()
        assertNull(engine.update(snap(0, battery(5.0, ageMs = BatteryState.DEFAULT_MAX_AGE_MS + 1)), on))
        assertNull(engine.update(snap(1, battery(5.0, ageMs = -10 * 60_000L)), on))
    }

    @Test
    fun chargeNeededIsEstimatedAndSilentWhenAStopIsPlanned() {
        val engine = DrivingAlertEngine()
        val short = ArrivalEstimate.Insufficient(-12.0, false)
        val alert = engine.update(snap(0, arrival = short), on)
        assertEquals(AlertKind.CHARGE_NEEDED, alert?.kind)
        assertEquals(EvValueLabel.ESTIMATED, alert?.label)
        assertEquals(-12.0, alert?.socPercent)

        val planned = DrivingAlertEngine()
        assertNull(planned.update(snap(0, arrival = short, stopsAhead = true), on))
    }

    @Test
    fun chargeNeededRearmsOnlyAfterStayingCleared() {
        val engine = DrivingAlertEngine()
        val short = ArrivalEstimate.Insufficient(-5.0, false)
        val ok = ArrivalEstimate.Ok(30.0, false)
        engine.update(snap(0, arrival = short), on)
        engine.update(snap(10_000, arrival = ok), on)
        assertNull("flapping", engine.update(snap(20_000, arrival = short), on))
        engine.update(snap(30_000, arrival = ok), on)
        engine.update(snap(30_000 + DrivingAlertEngine.REARM_MS, arrival = ok), on)
        assertEquals(
            AlertKind.CHARGE_NEEDED,
            engine.update(snap(40_000 + DrivingAlertEngine.REARM_MS, arrival = short), on)?.kind,
        )
    }

    @Test
    fun telemetryLossOnlyMattersWhenTheTripDependsOnIt() {
        val relaxed = DrivingAlertEngine()
        relaxed.update(snap(0, arrival = ArrivalEstimate.Ok(40.0, false)), on)
        assertNull(relaxed.update(snap(70_000, battery(50.0, ageMs = 10 * 60_000L)), on))

        val tight = DrivingAlertEngine()
        tight.update(snap(0, arrival = ArrivalEstimate.Low(4.0, false)), on)
        val lost = tight.update(snap(70_000, battery(50.0, ageMs = 10 * 60_000L)), on)
        assertEquals(AlertKind.TELEMETRY_LOST, lost?.kind)
        assertNull(lost?.label)
        assertNull("once", tight.update(snap(200_000, battery(50.0, ageMs = 10 * 60_000L)), on))
    }

    @Test
    fun chargerAheadOncePerStationAndNotTooSoonAfterAnotherAlert() {
        val engine = DrivingAlertEngine()
        val far = ChargingStopAhead("Ionity Abbeville", 5.0)
        val near = far.copy(distanceKm = 1.5)
        assertNull(engine.update(snap(0, next = far), on))
        assertEquals(AlertKind.CHARGER_AHEAD, engine.update(snap(1_000, next = near), on)?.kind)
        assertNull(engine.update(snap(100_000, next = near.copy(distanceKm = 0.5)), on))

        val busy = DrivingAlertEngine()
        busy.update(snap(0, battery(14.0)), on)
        assertNull("gap", busy.update(snap(10_000, battery(14.0), next = near), on))
        assertEquals(AlertKind.CHARGER_AHEAD, busy.update(snap(61_000, battery(14.0), next = near), on)?.kind)
    }

    @Test
    fun arrivalCarriesTheBatteryOnlyWhenShowable() {
        val engine = DrivingAlertEngine()
        val arrived = engine.update(snap(0, battery(42.0)).copy(remainingKm = 0.01), on)
        assertEquals(AlertKind.ARRIVED, arrived?.kind)
        assertEquals(42.0, arrived?.socPercent)
        assertEquals(EvValueLabel.MEASURED, arrived?.label)

        val sim = DrivingAlertEngine().update(snap(0, battery(42.0, DataOrigin.SIMULATED)).copy(remainingKm = 0.0), on)
        assertEquals(AlertKind.ARRIVED, sim?.kind)
        assertNull(sim?.socPercent)
    }

    @Test
    fun preferencesFilterKinds() {
        val engine = DrivingAlertEngine()
        assertNull(engine.update(snap(0, battery(14.0)), on.copy(battery = false)))
        assertEquals(1, DrivingAlertEngine().apply { update(snap(0, battery(14.0)), on) }.history.size)
    }

    @Test
    fun resetStartsANewTrip() {
        val engine = DrivingAlertEngine()
        engine.update(snap(0, battery(14.0)), on)
        engine.reset()
        assertEquals(AlertKind.BATTERY_LOW, engine.update(snap(1, battery(14.0)), on)?.kind)
    }

    @Test
    fun boardExpiresOldAlerts() {
        val alert = DrivingAlert(AlertKind.TELEMETRY_LOST)
        DrivingAlertBoard.publish(alert, 1_000)
        assertEquals(alert, DrivingAlertBoard.current(30_000))
        assertNull(DrivingAlertBoard.current(1_000 + DrivingAlertBoard.DEFAULT_MAX_AGE_MS + 1))
        DrivingAlertBoard.clear()
        assertNull(DrivingAlertBoard.current(1_000))
    }
}

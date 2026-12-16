package fr.hexoria.volt.ev.alerts

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.notification.EvValueLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrivingAlertEngineTest {
    private val on = AlertPreferences(enabled = true)
    private val wall = 1_000_000_000L

    /** 0.2 point of SoC per km: 100 km use 20 points. */
    private val model = SocModel { km, _ -> km * 0.2 }

    private fun battery(soc: Double, origin: DataOrigin = DataOrigin.MEASURED, ageMs: Long = 0) =
        BatteryState(socPercent = soc, timestampMs = wall - ageMs, origin = origin)

    private fun snap(
        elapsedMs: Long,
        battery: BatteryState? = battery(50.0),
        remainingKm: Double? = 40.0,
        next: ChargingStopAhead? = null,
        usable: Boolean = true,
    ) = DrivingSnapshot(
        elapsedMs,
        TelemetryInput(wall, battery, usable, sourceConfigured = true),
        TripInput(remainingKm, remainingKm?.times(36), next, stopsAhead = next != null),
        model,
    )

    private fun DrivingAlertEngine.alert(s: DrivingSnapshot, prefs: AlertPreferences = on) = update(s, prefs).alert

    @Test
    fun disabledByDefault() {
        val engine = DrivingAlertEngine()
        assertNull(engine.alert(snap(0, battery(5.0), remainingKm = 400.0), AlertPreferences()))
    }

    @Test
    fun lowBatteryAlertsOnceThenRearmsAfterCharging() {
        val engine = DrivingAlertEngine()
        val first = engine.alert(snap(0, battery(14.0), remainingKm = null))
        assertEquals(AlertKind.BATTERY_LOW, first?.kind)
        assertEquals(EvValueLabel.MEASURED, first?.label)
        assertNull("no repeat", engine.alert(snap(120_000, battery(13.0), remainingKm = null)))
        assertNull("hysteresis", engine.alert(snap(240_000, battery(16.0), remainingKm = null)))
        engine.alert(snap(360_000, battery(19.0), remainingKm = null))
        assertEquals(AlertKind.BATTERY_LOW, engine.alert(snap(480_000, battery(14.0), remainingKm = null))?.kind)
    }

    @Test
    fun criticalBypassesTheGapAndSuppressesLow() {
        val engine = DrivingAlertEngine()
        assertEquals(AlertKind.BATTERY_LOW, engine.alert(snap(0, battery(14.0), remainingKm = null))?.kind)
        assertEquals(AlertKind.BATTERY_CRITICAL, engine.alert(snap(1_000, battery(6.0), remainingKm = null))?.kind)
        assertNull(engine.alert(snap(200_000, battery(6.0), remainingKm = null)))
    }

    @Test
    fun simulatedDataNeverAlertsInProduction() {
        val engine = DrivingAlertEngine()
        assertNull(engine.alert(snap(0, battery(5.0, DataOrigin.SIMULATED), remainingKm = 400.0)))
        val debug = on.copy(allowSimulated = true)
        val alert = engine.alert(snap(1, battery(5.0, DataOrigin.SIMULATED), remainingKm = 400.0), debug)
        assertEquals(EvValueLabel.SIMULATED, alert?.label)
    }

    @Test
    fun staleFutureOrUnauthorizedReadingsNeverAlert() {
        val engine = DrivingAlertEngine()
        val stale = battery(5.0, ageMs = BatteryState.DEFAULT_MAX_AGE_MS + 1)
        assertNull(engine.alert(snap(0, stale, remainingKm = 400.0)))
        val future = battery(5.0, ageMs = -10 * 60_000L)
        assertNull(engine.alert(snap(1, future, remainingKm = 400.0)))
        assertNull("source not allowed", engine.alert(snap(2, battery(5.0), remainingKm = 400.0, usable = false)))
        assertTrue(engine.history.isEmpty())
    }

    @Test
    fun neverRearmsFromAnUnusableReading() {
        val engine = DrivingAlertEngine()
        assertEquals(AlertKind.BATTERY_LOW, engine.alert(snap(0, battery(14.0), remainingKm = null))?.kind)
        engine.alert(snap(120_000, battery(30.0), remainingKm = null, usable = false))
        engine.alert(snap(130_000, battery(30.0, ageMs = BatteryState.DEFAULT_MAX_AGE_MS + 1), remainingKm = null))
        assertNull("not re-armed", engine.alert(snap(240_000, battery(14.0), remainingKm = null)))
        engine.alert(snap(360_000, battery(19.0), remainingKm = null))
        assertEquals(AlertKind.BATTERY_LOW, engine.alert(snap(480_000, battery(14.0), remainingKm = null))?.kind)
    }

    @Test
    fun chargeOutlookEscalatesFromInformationToUrgency() {
        val engine = DrivingAlertEngine()
        // 150 km use 30 points: 20 % at arrival, margin 4.5 keeps it above the 15 % reserve.
        assertNull(engine.alert(snap(0, battery(50.0), remainingKm = 150.0)))
        // 160 km: 18 % at arrival, but 18 − 4.8 < 15: information.
        val advised = engine.alert(snap(1_000, battery(50.0), remainingKm = 160.0))
        assertEquals(AlertKind.CHARGE_ADVISED, advised?.kind)
        assertEquals(AlertPriority.INFO, advised?.priority)
        assertEquals(EvValueLabel.ESTIMATED, advised?.label)
        assertEquals(18.0, advised?.socPercent!!, 1e-9)
        assertNull("destination leg", advised.stationName)
        // 180 km: 14 % at arrival, below the reserve: recommendation, after the gap.
        assertNull(engine.alert(snap(2_000, battery(50.0), remainingKm = 180.0)))
        assertEquals(AlertKind.CHARGE_RECOMMENDED, engine.alert(snap(70_000, battery(50.0), remainingKm = 180.0))?.kind)
        // 260 km: −2 % at arrival: urgency, without waiting for the gap.
        assertEquals(AlertKind.CHARGE_NEEDED, engine.alert(snap(71_000, battery(50.0), remainingKm = 260.0))?.kind)
        assertNull("once", engine.alert(snap(400_000, battery(50.0), remainingKm = 260.0)))
    }

    @Test
    fun theReserveIsTheDriversChoice() {
        val engine = DrivingAlertEngine()
        // 20 % at arrival: fine with a 15 % reserve, below a 25 % one.
        assertNull(engine.alert(snap(0, battery(50.0), remainingKm = 150.0)))
        val strict = on.copy(reservePercent = 25.0)
        val alert = engine.alert(snap(1_000, battery(50.0), remainingKm = 150.0), strict)
        assertEquals(AlertKind.CHARGE_RECOMMENDED, alert?.kind)
    }

    @Test
    fun aManualReadingWidensTheMargin() {
        // 21 % at arrival: 21 − 4.35 stays above 15 for a measure, not with 5 more points for a typed level.
        assertNull(DrivingAlertEngine().alert(snap(0, battery(50.0), remainingKm = 145.0)))
        val typed = snap(0, battery(50.0), remainingKm = 145.0)
        val manual = DrivingAlertEngine().alert(
            typed.copy(
                telemetry = typed.telemetry.copy(readingMarginPercent = ChargeOutlook.MANUAL_READING_MARGIN_PERCENT),
            ),
        )
        assertEquals(AlertKind.CHARGE_ADVISED, manual?.kind)
        assertEquals(EvValueLabel.ESTIMATED, manual?.label)
    }

    @Test
    fun aPlannedStopNeverHidesThatItIsOutOfReach() {
        val engine = DrivingAlertEngine()
        val stop = ChargingStopAhead("2:50.1000,2.3000", "Aire de Ressons", kmAlongRoute = 260.0)
        val alert = engine.alert(snap(0, battery(50.0), remainingKm = 400.0, next = stop))
        assertEquals(AlertKind.CHARGE_NEEDED, alert?.kind)
        assertEquals("Aire de Ressons", alert?.stationName)
        assertEquals("2:50.1000,2.3000", alert?.stopId)
        assertEquals(-2.0, alert?.socPercent!!, 1e-9)
    }

    @Test
    fun aReachableStopUsesTheStationReserveNotTheDestinationOne() {
        // 100 km to the stop: 30 % there, fine; the 400 km to the destination are the stop's business.
        val stop = ChargingStopAhead("1:a", "Station", kmAlongRoute = 100.0)
        assertNull(DrivingAlertEngine().alert(snap(0, battery(50.0), remainingKm = 400.0, next = stop)))
    }

    @Test
    fun aStopThatCannotBePlacedGivesNoEstimate() {
        val s = snap(0, battery(50.0), remainingKm = 400.0)
        val unknown = s.copy(trip = s.trip.copy(stopsAhead = true))
        assertNull(DrivingAlertEngine().alert(unknown))
    }

    @Test
    fun outlookRearmsOnlyAfterTheImprovementHolds() {
        val engine = DrivingAlertEngine()
        assertEquals(AlertKind.CHARGE_RECOMMENDED, engine.alert(snap(0, battery(50.0), remainingKm = 180.0))?.kind)
        val better = engine.update(snap(100_000, battery(50.0), remainingKm = 100.0), on)
        assertTrue(AlertKind.CHARGE_RECOMMENDED in better.resolved)
        assertNull("too soon to re-arm", engine.alert(snap(200_000, battery(50.0), remainingKm = 180.0)))
        engine.alert(snap(300_000, battery(50.0), remainingKm = 100.0))
        engine.alert(snap(300_000 + DrivingAlertEngine.REARM_MS, battery(50.0), remainingKm = 100.0))
        val again = engine.alert(snap(301_000 + DrivingAlertEngine.REARM_MS, battery(50.0), remainingKm = 180.0))
        assertEquals(AlertKind.CHARGE_RECOMMENDED, again?.kind)
    }

    @Test
    fun missingDataNeverWithdrawsAnAlert() {
        val engine = DrivingAlertEngine()
        engine.alert(snap(0, battery(6.0), remainingKm = null))
        val unknown = engine.update(snap(10_000, null, remainingKm = null), on)
        assertFalse(AlertKind.BATTERY_CRITICAL in unknown.resolved)
        assertFalse(AlertKind.CHARGE_NEEDED in unknown.resolved)
        val charged = engine.update(snap(20_000, battery(40.0), remainingKm = null), on)
        assertTrue(AlertKind.BATTERY_CRITICAL in charged.resolved)
    }

    @Test
    fun aSourceChangeRestartsTheEstimates() {
        val engine = DrivingAlertEngine()
        assertEquals(AlertKind.CHARGE_RECOMMENDED, engine.alert(snap(0, battery(50.0), remainingKm = 180.0))?.kind)
        val other = engine.alert(snap(100_000, battery(50.0, DataOrigin.ESTIMATED), remainingKm = 180.0))
        assertEquals(AlertKind.CHARGE_RECOMMENDED, other?.kind)
    }

    @Test
    fun telemetryLossOnlyMattersWhenTheTripDependsOnIt() {
        val relaxed = DrivingAlertEngine()
        relaxed.alert(snap(0, battery(80.0), remainingKm = 40.0))
        assertNull(relaxed.alert(snap(120_000, null)))

        val tight = DrivingAlertEngine()
        tight.alert(snap(0, battery(50.0), remainingKm = 180.0))
        assertEquals(AlertKind.TELEMETRY_LOST, tight.alert(snap(120_000, null, remainingKm = 180.0))?.kind)
        assertNull("once", tight.alert(snap(240_000, null, remainingKm = 180.0)))
        val back = tight.update(snap(360_000, battery(50.0), remainingKm = 180.0), on)
        assertTrue(AlertKind.TELEMETRY_LOST in back.resolved)
    }

    @Test
    fun telemetryLossIsSilentWhenAnotherUsableSourceTakesOver() {
        val engine = DrivingAlertEngine()
        engine.alert(snap(0, battery(50.0), remainingKm = 180.0))
        val alert = engine.alert(snap(120_000, battery(48.0, DataOrigin.ESTIMATED), remainingKm = 180.0))
        assertFalse(alert?.kind == AlertKind.TELEMETRY_LOST)
    }

    @Test
    fun chargerAheadOncePerStopIdEvenWithTheSameName() {
        val engine = DrivingAlertEngine()
        val first = ChargingStopAhead("1:a", "Ionity", kmAlongRoute = 1.5)
        val alert = engine.alert(snap(0, battery(80.0), remainingKm = 30.0, next = first))
        assertEquals(AlertKind.CHARGER_AHEAD, alert?.kind)
        assertEquals(1.5, alert?.distanceKm!!, 1e-9)
        val closer = first.copy(kmAlongRoute = 0.5)
        assertNull(engine.alert(snap(120_000, battery(80.0), remainingKm = 29.0, next = closer)))
        val second = ChargingStopAhead("2:b", "Ionity", kmAlongRoute = 1.0)
        assertEquals(AlertKind.CHARGER_AHEAD, engine.alert(snap(240_000, battery(80.0), next = second))?.kind)
        val far = first.copy(kmAlongRoute = 5.0)
        assertNull("too far", DrivingAlertEngine().alert(snap(0, battery(80.0), next = far)))
    }

    @Test
    fun arrivalComesOnlyFromTheRouterEvent() {
        val engine = DrivingAlertEngine()
        assertNull("no distance guess", engine.alert(snap(0, battery(60.0), remainingKm = null)))
        val arrived = engine.arrived(snap(1_000, battery(60.0), remainingKm = null), on)
        assertEquals(AlertKind.ARRIVED, arrived?.kind)
        assertEquals(EvValueLabel.MEASURED, arrived?.label)
        assertEquals(60.0, arrived?.socPercent!!, 1e-9)
        assertNull("once", engine.arrived(snap(2_000, battery(60.0)), on))
        val noFigure = DrivingAlertEngine().arrived(snap(0, battery(60.0), usable = false), on)
        assertEquals(AlertKind.ARRIVED, noFigure?.kind)
        assertNull(noFigure?.socPercent)
        assertNull(noFigure?.label)
    }

    @Test
    fun preferencesFilterKinds() {
        val engine = DrivingAlertEngine()
        assertNull(engine.alert(snap(0, battery(14.0), remainingKm = null), on.copy(battery = false)))
        assertNull(engine.alert(snap(1, battery(50.0), remainingKm = 400.0), on.copy(charge = false)))
    }

    @Test
    fun resetStartsANewTrip() {
        val engine = DrivingAlertEngine()
        engine.alert(snap(0, battery(14.0), remainingKm = null))
        engine.reset()
        assertEquals(AlertKind.BATTERY_LOW, engine.alert(snap(1_000, battery(14.0), remainingKm = null))?.kind)
    }

    @Test
    fun boardNeverLetsAnInformationHideACriticalAlert() {
        DrivingAlertBoard.clear()
        DrivingAlertBoard.publish(DrivingAlert(AlertKind.CHARGE_NEEDED), 0)
        DrivingAlertBoard.publish(DrivingAlert(AlertKind.CHARGER_AHEAD, stopId = "1"), 1_000)
        assertEquals(AlertKind.CHARGE_NEEDED, DrivingAlertBoard.current(2_000)?.kind)
        DrivingAlertBoard.resolve(setOf(AlertKind.CHARGE_NEEDED))
        assertEquals(AlertKind.CHARGER_AHEAD, DrivingAlertBoard.current(2_000)?.kind)
        assertNull("expired", DrivingAlertBoard.current(1_000 + DrivingAlertBoard.DEFAULT_MAX_AGE_MS + 1))
        DrivingAlertBoard.clear()
    }
}

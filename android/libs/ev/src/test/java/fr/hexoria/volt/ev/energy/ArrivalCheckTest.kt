package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.TelemetrySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Departure forecast against the level found at the destination: what counts as measured, and the summary. */
class ArrivalCheckTest {
    private val t0 = 1_700_000_000_000L
    private val arrivedAt = t0 + 3_600_000L

    private fun obd(pct: Double, at: Long) = LevelReading(pct, DataOrigin.MEASURED, TelemetrySource.OBD2, at)

    private fun forecast(
        id: String = "a",
        central: Double = 40.0,
        prudent: Double? = 36.0,
        stops: Int = 0,
        departure: LevelReading = obd(80.0, t0),
    ) = DepartureForecast(
        tripId = id,
        startedAtMs = t0,
        capturedAtMs = t0 + 10_000,
        destination = "Hesdin",
        distanceKm = 52.0,
        departure = departure,
        centralPercent = central,
        prudentPercent = prudent,
        plannedStops = stops,
        basis = if (stops > 0) PredictionBasis.CHARGE_PLAN else PredictionBasis.DIRECT,
        engineVersion = "energy-2.0",
        vehicleId = "peugeot-e208-2020",
        outsideTempC = 6.0,
        outsideSource = "FORECAST",
    )

    @Test
    fun freshObdArrivalGivesAMeasuredError() {
        val c = ArrivalCheck(forecast(), arrivedAt, obd(37.0, arrivedAt - 30_000))
        assertEquals(ArrivalMeasure.OBD_MEASURED, c.measure)
        assertEquals(-3.0, c.errorPoints!!, 1e-9)
        assertEquals(true, c.withinBand)
        assertTrue(c.counted)
    }

    @Test
    fun outsideTheBandAndBandAssumedSymmetric() {
        val f = forecast()
        assertEquals(36.0..44.0, f.band)
        assertEquals(false, ArrivalCheck(f, arrivedAt, obd(30.0, arrivedAt)).withinBand)
        assertEquals(true, ArrivalCheck(f, arrivedAt, obd(44.0, arrivedAt)).withinBand)
        // No spread (legacy engine): an error but no band.
        val noBand = ArrivalCheck(forecast(prudent = 40.0), arrivedAt, obd(30.0, arrivedAt))
        assertNull(noBand.withinBand)
        assertEquals(-10.0, noBand.errorPoints!!, 1e-9)
    }

    @Test
    fun staleEstimatedSimulatedOrUncheckedLevelsNeverGiveAnError() {
        val stale = obd(37.0, arrivedAt - ArrivalChecks.OBD_FRESH_MS - 1)
        val estimated = LevelReading(37.0, DataOrigin.ESTIMATED, TelemetrySource.ESTIMATE, arrivedAt)
        val simulated = LevelReading(37.0, DataOrigin.SIMULATED, TelemetrySource.SIMULATOR, arrivedAt)
        val carHost = LevelReading(37.0, DataOrigin.MEASURED, TelemetrySource.CAR_HOST, arrivedAt)
        val expected = listOf(
            stale to ArrivalMeasure.STALE,
            estimated to ArrivalMeasure.ESTIMATED,
            simulated to ArrivalMeasure.SIMULATED,
            carHost to ArrivalMeasure.UNVERIFIED,
            null to ArrivalMeasure.NONE,
        )
        for ((reading, measure) in expected) {
            val c = ArrivalCheck(forecast(), arrivedAt, reading)
            assertEquals(measure, c.measure)
            assertNull(c.errorPoints)
            assertNull(c.withinBand)
            assertFalse(c.counted)
        }
    }

    @Test
    fun obdReadingAtTheFreshnessLimitStillCounts() {
        val c = ArrivalCheck(forecast(), arrivedAt, obd(37.0, arrivedAt - ArrivalChecks.OBD_FRESH_MS))
        assertEquals(ArrivalMeasure.OBD_MEASURED, c.measure)
    }

    @Test
    fun typedLevelCountsOnlyWhenTypedAtTheDestination() {
        val atArrival = LevelReading(38.0, DataOrigin.MANUAL, TelemetrySource.MANUAL, arrivedAt - 60_000)
        assertEquals(ArrivalMeasure.MANUAL_AT_ARRIVAL, ArrivalCheck(forecast(), arrivedAt, atArrival).measure)
        val early = atArrival.copy(readAtMs = arrivedAt - ArrivalChecks.MANUAL_BEFORE_MS - 1)
        val c = ArrivalCheck(forecast(), arrivedAt, early)
        assertEquals(ArrivalMeasure.MANUAL_EARLIER, c.measure)
        assertNull(c.errorPoints)
    }

    @Test
    fun manualArrivalLevelMayBeTypedAfterwardsWithinTheWindow() {
        val c =
            ArrivalCheck(
                forecast(),
                arrivedAt,
                LevelReading(37.0, DataOrigin.ESTIMATED, TelemetrySource.ESTIMATE, arrivedAt),
            )
        val typed = c.withManualArrival(39.0, arrivedAt + 5 * 60_000)!!
        assertEquals(ArrivalMeasure.MANUAL_AT_ARRIVAL, typed.measure)
        assertEquals(-1.0, typed.errorPoints!!, 1e-9)
        assertNull(c.withManualArrival(39.0, arrivedAt + ArrivalChecks.MANUAL_AFTER_MS + 1))
        assertNull(c.withManualArrival(39.0, arrivedAt - 1))
        assertNull(c.withManualArrival(120.0, arrivedAt + 1))
        // A measured arrival is never overwritten by a typed one.
        assertNull(ArrivalCheck(forecast(), arrivedAt, obd(37.0, arrivedAt)).withManualArrival(39.0, arrivedAt + 1))
    }

    @Test
    fun tripsWithChargesOrAChangedPlanAreShownButNotCounted() {
        val withStops = ArrivalCheck(forecast(stops = 2), arrivedAt, obd(25.0, arrivedAt))
        assertEquals(listOf(ArrivalCaveat.CHARGE_STOPS_UNVERIFIED), withStops.caveats)
        assertNotNull(withStops.errorPoints)
        assertFalse(withStops.counted)
        val changed = ArrivalCheck(forecast(), arrivedAt, obd(25.0, arrivedAt), planChanged = true)
        assertEquals(listOf(ArrivalCaveat.PLAN_CHANGED), changed.caveats)
        assertFalse(changed.counted)
        val simStart = forecast(departure = LevelReading(80.0, DataOrigin.SIMULATED, TelemetrySource.SIMULATOR, t0))
        assertFalse(ArrivalCheck(simStart, arrivedAt, obd(37.0, arrivedAt)).counted)
    }

    @Test
    fun summaryUsesOnlyCountedComparisons() {
        val checks = listOf(
            ArrivalCheck(forecast("1"), arrivedAt, obd(37.0, arrivedAt)), // -3, in band
            ArrivalCheck(forecast("2"), arrivedAt, obd(43.0, arrivedAt)), // +3, in band
            ArrivalCheck(forecast("3"), arrivedAt, obd(30.0, arrivedAt)), // -10, out
            ArrivalCheck(
                forecast("4"),
                arrivedAt,
                LevelReading(39.0, DataOrigin.MANUAL, TelemetrySource.MANUAL, arrivedAt),
            ), // -1 typed
            ArrivalCheck(
                forecast("5"),
                arrivedAt,
                LevelReading(10.0, DataOrigin.ESTIMATED, TelemetrySource.ESTIMATE, arrivedAt),
            ),
            ArrivalCheck(forecast("6", stops = 1), arrivedAt, obd(0.0, arrivedAt)),
        )
        val s = ArrivalSummary.of(checks)
        assertEquals(6, s.trips)
        assertEquals(4, s.counted)
        assertEquals(3, s.obd)
        assertEquals(1, s.typed)
        assertEquals(-11.0 / 4, s.meanErrorPoints!!, 1e-9)
        assertEquals(17.0 / 4, s.meanAbsErrorPoints!!, 1e-9)
        assertEquals(4, s.withBand)
        assertEquals(0.75, s.withinBandShare!!, 1e-9)
    }

    @Test
    fun emptySummaryHasNoFigures() {
        val s = ArrivalSummary.of(emptyList())
        assertEquals(0, s.counted)
        assertNull(s.meanErrorPoints)
        assertNull(s.meanAbsErrorPoints)
        assertNull(s.withinBandShare)
    }

    @Test
    fun trackerMatchesTheForecastWithTheArrivalOfTheSameGuidance() {
        val tracker = ArrivalTracker()
        assertNull(tracker.arrived(arrivedAt, obd(37.0, arrivedAt))) // arrival without a start
        tracker.started("a", t0)
        assertTrue(tracker.wantsForecast(t0 + 1))
        assertFalse(tracker.forecast(forecast(id = "other")))
        assertTrue(tracker.forecast(forecast(id = "a")))
        assertFalse(tracker.forecast(forecast(id = "a", central = 10.0))) // first one kept
        assertFalse(tracker.wantsForecast(t0 + 2))
        val c = tracker.arrived(arrivedAt, obd(37.0, arrivedAt))!!
        assertEquals(40.0, c.forecast.centralPercent, 1e-9)
        assertNull(tracker.pendingTripId)
        assertNull(tracker.arrived(arrivedAt + 1, obd(37.0, arrivedAt))) // only once
    }

    @Test
    fun abandonedOrReplacedGuidanceGivesNoComparison() {
        val tracker = ArrivalTracker()
        tracker.started("a", t0)
        tracker.forecast(forecast(id = "a"))
        tracker.stopped()
        assertNull(tracker.arrived(arrivedAt, obd(37.0, arrivedAt)))

        tracker.started("a", t0)
        tracker.forecast(forecast(id = "a"))
        tracker.started("b", t0 + 5)
        assertNull(tracker.arrived(arrivedAt, obd(37.0, arrivedAt)))
    }

    @Test
    fun forecastIsTakenOnlyInTheFirstMinutes() {
        val tracker = ArrivalTracker()
        tracker.started("a", t0)
        val late = forecast(id = "a").copy(capturedAtMs = t0 + ArrivalChecks.CAPTURE_WINDOW_MS + 1)
        assertFalse(tracker.wantsForecast(late.capturedAtMs))
        assertFalse(tracker.forecast(late))
    }

    @Test
    fun planChangeDuringTheGuidanceIsKept() {
        val tracker = ArrivalTracker()
        tracker.started("a", t0)
        tracker.forecast(forecast(id = "a"))
        tracker.planChanged()
        assertTrue(tracker.arrived(arrivedAt, obd(37.0, arrivedAt))!!.planChanged)
    }

    @Test
    fun journalRoundTripsCapsAndExportsWithoutTheDestination() {
        val one = ArrivalCheck(forecast("x"), arrivedAt, obd(37.0, arrivedAt - 1000), planChanged = true)
        val none = ArrivalCheck(forecast("y", prudent = null), arrivedAt, null)
        val text = ArrivalJournal.format(listOf(one, none))
        assertEquals(listOf(one, none), ArrivalJournal.parse(text + "garbage\n{\"v\":1}\n"))

        var list = emptyList<ArrivalCheck>()
        repeat(ArrivalJournal.MAX_TRIPS + 5) {
            list = ArrivalJournal.append(list, one.copy(forecast = forecast("t$it")))
        }
        assertEquals(ArrivalJournal.MAX_TRIPS, list.size)
        assertEquals("t5", list.first().forecast.tripId)
        // Same trip recorded twice keeps one entry, the latest.
        assertEquals(1, ArrivalJournal.append(listOf(one), one.copy(planChanged = false)).size)

        val csv = ArrivalJournal.csv(listOf(one))
        assertFalse(csv.contains("Hesdin"))
        assertTrue(csv.contains("OBD_MEASURED"))
        assertTrue(csv.contains("PLAN_CHANGED"))
        val row = csv.lines().first { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("started") }
        assertEquals(0L, row.substringBefore(',').toLong() % 3_600_000L)
    }

    @Test
    fun manualLevelReplacesTheTripInPlace() {
        val c = ArrivalCheck(forecast("x"), arrivedAt, null)
        val typed = c.withManualArrival(39.0, arrivedAt + 60_000)!!
        val list = ArrivalJournal.replace(listOf(c, ArrivalCheck(forecast("y"), arrivedAt, null)), typed)
        assertEquals(ArrivalMeasure.MANUAL_AT_ARRIVAL, list[0].measure)
        assertEquals("y", list[1].forecast.tripId)
    }

    @Test
    fun anotherDestinationEndsTheComparison() {
        val tracker = ArrivalTracker()
        tracker.started("a", t0, 50.37, 2.03)
        tracker.forecast(forecast(id = "a"))
        tracker.routeBuilt(50.371, 2.031) // reroute, same destination
        assertEquals("a", tracker.pendingTripId)
        tracker.routeBuilt(50.0, 2.5)
        assertNull(tracker.arrived(arrivedAt, obd(37.0, arrivedAt)))
    }
}

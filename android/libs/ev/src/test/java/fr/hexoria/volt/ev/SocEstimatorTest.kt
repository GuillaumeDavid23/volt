package fr.hexoria.volt.ev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SocEstimatorTest {
    private var now = 70_000_000L

    /** 0.15 kWh/km at any speed, 46 kWh usable: 1 km = 0.326 SoC points. */
    private fun estimator() = SocEstimator({ km, _ -> 0.15 * km }, { 46.0 }, { now })

    private fun obd(soc: Double) = BatteryState(
        soc,
        now,
        DataOrigin.MEASURED,
        source = TelemetrySource.OBD2,
        trust = DataTrust.APPROVED_BY_DRIVER,
    )

    /** Drives [km] at 25 m/s (90 km/h) with a fix every second. */
    private fun SocEstimator.drive(km: Double) {
        val seconds = (km * 1000 / 25).toInt()
        repeat(seconds) {
            now += 1000
            onFix(25.0, now)
        }
    }

    @Test
    fun carriesTheLevelForwardWithDistanceAndIsNeverAMeasure() {
        val e = estimator()
        assertNull(e.lastBattery)
        e.anchor(obd(60.0))
        e.onFix(0.0, now)
        e.drive(10.0)
        val b = e.lastBattery!!
        assertEquals(60.0 - 1.5 / 46 * 100, b.socPercent, 0.1)
        assertEquals(DataOrigin.ESTIMATED, b.origin)
        assertEquals(DataTrust.ESTIMATED, b.trust)
        assertEquals(TelemetrySource.ESTIMATE, b.source)
        assertTrue(b.usableAt(now))
        assertTrue(b.uncertaintyPoints!! > SocEstimator.APPROVED_POINTS)
    }

    @Test
    fun aSimulatedLevelNeverComesBackAsAnEstimate() {
        val e = estimator()
        e.anchor(obd(25.0))
        val simulated = BatteryState(
            64.0,
            now,
            DataOrigin.SIMULATED,
            source = TelemetrySource.SIMULATOR,
            trust = DataTrust.SIMULATED,
        )
        e.anchor(simulated)
        e.onFix(0.0, now)
        e.drive(1.0)
        assertEquals(25.0 - 0.15 / 46 * 100, e.lastBattery!!.socPercent, 0.1)
        assertEquals(DataOrigin.ESTIMATED, e.lastBattery!!.origin)
        val fresh = estimator()
        fresh.anchor(simulated)
        assertNull(fresh.lastBattery)
    }

    @Test
    fun aNewMeasureRecalibratesAtOnce() {
        val e = estimator()
        e.anchor(obd(60.0))
        e.onFix(0.0, now)
        e.drive(20.0)
        e.anchor(obd(52.0))
        assertEquals(52.0, e.lastBattery!!.socPercent, 0.01)
        assertEquals(SocEstimator.APPROVED_POINTS, e.lastBattery!!.uncertaintyPoints!!, 0.01)
        // Its own output, stale or untrusted readings never re-anchor it.
        e.anchor(e.lastBattery!!)
        e.anchor(BatteryState(90.0, now, DataOrigin.MEASURED))
        e.anchor(BatteryState(90.0, now - 3_600_000, DataOrigin.MEASURED, source = TelemetrySource.OBD2))
        assertEquals(52.0, e.lastBattery!!.socPercent, 0.01)
    }

    @Test
    fun confidenceFallsWithoutGpsUntilTheEstimateIsStale() {
        val e = estimator()
        e.anchor(obd(60.0))
        e.onFix(0.0, now)
        now += 5 * 60_000L // 5 min without a fix: the car may have moved unseen
        e.refresh()
        val mid = e.lastBattery!!
        assertTrue(mid.uncertaintyPoints!! > 3.0)
        assertTrue(mid.usableAt(now))
        now += 15 * 60_000L
        e.refresh()
        val late = e.lastBattery!!
        assertTrue(late.uncertaintyPoints!! > SocEstimator.MAX_UNCERTAINTY_POINTS)
        assertFalse(late.usableAt(now))
        assertEquals(60.0, late.socPercent, 0.01)
    }

    @Test
    fun parkedWithGpsDriftsSlowly() {
        val e = estimator()
        e.anchor(obd(60.0))
        repeat(120) {
            now += 20_000 // 40 min parked, GPS on, speed 0
            e.onFix(0.0, now)
        }
        val b = e.lastBattery!!
        assertEquals(60.0, b.socPercent, 0.01)
        assertTrue(b.usableAt(now))
        assertTrue(b.uncertaintyPoints!! < 2.0)
    }

    @Test
    fun hubFallsBackToTheEstimateThenBackToTheMeasure() {
        val obdSource = object : BaseVehicleDataProvider() {
            override fun start() = Unit

            override fun stop() = Unit

            fun emit(b: BatteryState?) = publish(ConnectionState.CONNECTED, b)
        }
        val manual = ManualVehicleDataProvider { now }
        val e = estimator()
        val hub = PriorityVehicleDataProvider(listOf(obdSource, manual, e)) { now }
        hub.addListener { _, b -> b?.let(e::anchor) }
        VoltVehicle.use(hub)
        try {
            hub.start()
            obdSource.emit(obd(70.0))
            assertSame(obdSource, hub.activeSource)
            e.onFix(0.0, now)
            e.drive(9.0) // ~6 min: the OBD2 value is now older than 2 min
            hub.refresh()
            assertSame(e, hub.activeSource)
            val t = VoltVehicle.snapshot(nowMs = now)
            assertEquals(TelemetryStatus.ESTIMATED, t.status)
            assertFalse(t.measured)
            assertEquals(VehicleTelemetry.Confidence.MEDIUM, t.confidence)
            assertTrue(VoltVehicle.shortLabel(nowMs = now)!!.startsWith("≈ "))
            // Fresh measure: back to it, and the estimate restarts from it.
            obdSource.emit(obd(66.0))
            assertSame(obdSource, hub.activeSource)
            assertEquals(66.0, e.lastBattery!!.socPercent, 0.01)
            // Vehicle changed: everything forgotten.
            e.clear()
            assertNull(e.lastBattery)
        } finally {
            VoltVehicle.use(null)
        }
    }

    @Test
    fun monotonicFixTimesNeverMeetTheWallClock() {
        // Fixes carry the time since boot (here 3 h), readings the wall clock: an interrupted trip showed
        // « ±14979497 points » when the two were compared.
        val e = estimator()
        e.anchor(
            BatteryState(
                96.0,
                now,
                DataOrigin.MANUAL,
                source = TelemetrySource.MANUAL,
                trust = DataTrust.TYPED_BY_DRIVER,
            ),
        )
        var boot = 3 * 3_600_000L
        repeat(600) {
            now += 1000
            boot += 1000
            e.onFix(25.0, boot)
        }
        // Navigation stops, one minute without fixes.
        now += 60_000
        e.refresh()
        val b = e.lastBattery!!
        assertEquals(96.0 - 15 * 0.15 / 46 * 100, b.socPercent, 0.1)
        assertTrue("${b.uncertaintyPoints}", b.uncertaintyPoints!! < SocEstimator.MAX_UNCERTAINTY_POINTS)
        // Hours later it is stale, its uncertainty never beyond the whole battery.
        now += 100L * 365 * 24 * 3_600_000
        e.refresh()
        assertEquals(SocEstimator.MAX_REPORTED_POINTS, e.lastBattery!!.uncertaintyPoints!!, 0.0)
        assertFalse(e.lastBattery!!.usableAt(now))
    }

    @Test
    fun anEstimateComesBackAsAnEstimate() {
        val e = estimator()
        val before = BatteryState(
            88.0,
            now - 60_000,
            DataOrigin.ESTIMATED,
            source = TelemetrySource.ESTIMATE,
            trust = DataTrust.ESTIMATED,
            uncertaintyPoints = 3.0,
        )
        e.resume(before)
        val b = e.lastBattery!!
        assertEquals(88.0, b.socPercent, 0.0)
        assertEquals(DataOrigin.ESTIMATED, b.origin)
        // One minute unseen since: half a point more.
        assertEquals(3.5, b.uncertaintyPoints!!, 0.02)
        assertTrue(b.usableAt(now))
        // A typed level is not an estimate: refused.
        val other = estimator()
        other.resume(before.copy(origin = DataOrigin.MANUAL))
        assertNull(other.lastBattery)
    }

    /**
     * S26 capture of 20/12: « 48 % · Ancien, à confirmer · à l’instant ». A stale estimate is recomputed on every
     * read with the time of the computation; the driver must see the time of the reading it came from.
     */
    @Test
    fun anEstimateKeepsTheTimeOfItsSourceReading() {
        val e = estimator()
        val readAt = now
        e.anchor(obd(48.0))
        now += 40 * 60_000L // parked 40 min without GPS: too uncertain
        e.refresh()
        val late = e.lastBattery!!
        assertFalse(late.usableAt(now))
        assertEquals(now, late.timestampMs)
        assertEquals(readAt, late.sourceTimeMs)
        // Carried through a restart or a vehicle switch, saved and read back.
        val saved = fr.hexoria.volt.ev.garage.ManualLevels.EMPTY.leave("e208", late.copy(validUntilMs = null))
        val back = fr.hexoria.volt.ev.garage.ManualLevels.decode(saved.encode(now)).levelOf("e208", now)!!
        assertEquals(readAt, back.asEstimate().sourceTimeMs)
        val again = estimator()
        now += 60_000L
        again.resume(back.asEstimate())
        assertEquals(readAt, again.lastBattery!!.sourceTimeMs)
    }

    /** The engine takes over: the level stays at its floor and is still known after a long motorway trip. */
    @Test
    fun aPlugInHybridStopsAtItsFloor() {
        val plugIn = VehicleProfile.GENERIC_EV.copy(usableCapacityKwh = 10.0, plugInHybrid = true)
        val e = SocEstimator({ km, _ -> 0.2 * km }, { 10.0 }, { now }, limits = { SocEstimator.Limits.of(plugIn) })
        e.anchor(obd(90.0))
        fun drive(minutes: Int) = repeat(minutes * 60) {
            now += 1000
            e.onFix(100 / 3.6, now)
        }
        drive(10)
        assertEquals(90.0 - 0.2 * 100 / 6 / 10 * 100, e.lastBattery!!.socPercent, 1.0)
        drive(60)
        assertEquals(15.0, e.lastBattery!!.socPercent, 1e-9)
        assertFalse(e.lastBattery!!.isStale(now))
    }
}

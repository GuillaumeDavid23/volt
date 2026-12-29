package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.garage.ManualLevels
import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.ResumeLevel
import fr.hexoria.volt.ev.trip.ResumeLevelHold
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SocEstimatorTest {
    private var now = 70_000_000L

    /** 0.15 kWh/km at any speed, 46 kWh usable: 1 km = 0.326 SoC points. */
    private fun estimator() = SocEstimator({ 0.15 * it.lengthKm }, { 46.0 }, { now })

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

    /** Without OBD2, a level typed on leaving must last until the charge: it was dropped after 24 points. */
    @Test
    fun aLevelFollowedByGpsLastsTheWholeTrip() {
        val e = estimator()
        e.anchor(
            BatteryState(
                100.0,
                now,
                DataOrigin.MANUAL,
                source = TelemetrySource.MANUAL,
                trust = DataTrust.TYPED_BY_DRIVER,
            ),
        )
        e.onFix(0.0, now)
        e.drive(110.0) // 36 points
        val stop = e.lastBattery!!
        assertTrue(stop.usableAt(now))
        val driven = (100 - stop.socPercent) * SocEstimator.MODEL_ERROR
        val hours = 110.0 / 90 * SocEstimator.PARKED_POINTS_PER_HOUR
        assertEquals(SocEstimator.TYPED_POINTS + driven + hours, stop.uncertaintyPoints!!, 0.1)
        e.drive(120.0)
        assertTrue(e.lastBattery!!.usableAt(now))
        // It was dropped at 17 %, when it matters most.
        e.drive(60.0)
        assertTrue("${e.lastBattery}", e.lastBattery!!.socPercent < 10)
        assertTrue(e.lastBattery!!.usableAt(now))
    }

    /** Followed for a while, then unseen: the time without GPS alone still stops it as before. */
    @Test
    fun aFollowedLevelIsStillDroppedOnceUnseen() {
        val e = estimator()
        e.anchor(obd(90.0))
        e.onFix(0.0, now)
        e.drive(60.0)
        assertTrue(e.lastBattery!!.usableAt(now))
        now += 15 * 60_000L
        e.refresh()
        assertFalse(e.lastBattery!!.usableAt(now))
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
            assertTrue(VoltVehicle.shortLabel(nowMs = now)!!.startsWith("✎ "))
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
        val saved = ManualLevels.EMPTY.leave("e208", late.copy(validUntilMs = null))
        val back = ManualLevels.decode(saved.encode(now)).levelOf("e208", now)!!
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
        val e = SocEstimator({ 0.2 * it.lengthKm }, { 10.0 }, { now }, limits = { SocEstimator.Limits.of(plugIn) })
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

    /**
     * Emulator run of 25/12: level typed, guidance, process killed 18 min later, « Reprendre », « Démarrer ». The typed
     * level expired a minute after, and nothing took over: no battery in the guidance.
     */
    @Test
    fun theBatteryStaysInTheGuidanceOfAResumedTrip() {
        val typedAt = now
        val typed = ManualVehicleDataProvider { now }.apply { enter(50.0) }
        val e = estimator()
        e.anchor(typed.lastBattery!!)
        e.onFix(0.0, now)
        repeat(9 * 60) {
            // still, at home
            now += 1000
            e.onFix(0.0, now)
        }
        typed.setDriving(10 * 60_000L)
        e.drive(12.0) // 8 min
        val levels = ManualLevels.EMPTY.leave("kona", e.lastBattery)
        val until = typed.lastBattery!!.validUntilMs
        now += 15_000L // killed, then opened again

        val back = ManualVehicleDataProvider { now }.apply { restore(50.0, typedAt, until) }
        val again = estimator()
        ManualLevels.decode(levels.encode(now)).estimateAfterRestart("kona", back.lastBattery, now)?.let(again::resume)
        val hub = PriorityVehicleDataProvider(listOf(back, again)) { now }
        hub.addListener { _, b -> b?.let(again::anchor) }
        hub.start()
        assertEquals(DataOrigin.MANUAL, hub.lastBattery!!.origin)
        repeat(3 * 60) {
            now += 1000
            again.onFix(0.0, now)
        }
        hub.refresh()
        val shown = hub.lastBattery!!
        assertTrue(shown.usableAt(now))
        // An estimate, with the way driven before the process was killed, never the typed 50 % again.
        assertEquals(DataOrigin.ESTIMATED, shown.origin)
        assertEquals(50.0 - 12 * 0.15 / 46 * 100, shown.socPercent, 0.2)
        assertEquals(typedAt, shown.sourceTimeMs)
    }

    /** Typed, then VoltNav closed: the typed level is still valid, but nothing can follow it once it expires. */
    @Test
    fun aLevelAboutToLeaveTheGuidanceDoesNotCarryOn() {
        fun reopenedAfter(minutes: Int): Pair<ManualVehicleDataProvider, SocEstimator> {
            val typed = ManualVehicleDataProvider { now }.apply { enter(50.0) }
            now += minutes * 60_000L
            return typed to estimator().apply { anchor(typed.lastBattery!!) }
        }
        val (recent, follows) = reopenedAfter(5)
        assertTrue(follows.carriesOn(recent.lastBattery!!))
        recent.setDriving(10 * 60_000L)
        follows.drive(25.0)
        assertTrue(follows.lastBattery!!.usableAt(now))

        val (old, lost) = reopenedAfter(25)
        assertTrue(old.lastBattery!!.usableAt(now))
        assertFalse(lost.carriesOn(old.lastBattery!!))
        old.setDriving(10 * 60_000L)
        lost.drive(25.0)
        assertFalse(old.lastBattery!!.usableAt(now))
        assertFalse(lost.lastBattery!!.usableAt(now))
        // A reading of the car does not depend on the estimate.
        assertTrue(lost.carriesOn(old.lastBattery!!.copy(origin = DataOrigin.MEASURED)))
    }

    /** The time before the first fix is unseen once, and stays so when the position comes back. */
    @Test
    fun theTimeBeforeTheFirstFixIsCountedOnce() {
        val typed = BatteryState(50.0, now, DataOrigin.MANUAL, source = TelemetrySource.MANUAL)
        val estimate = typed.copy(
            origin = DataOrigin.ESTIMATED,
            source = TelemetrySource.ESTIMATE,
            uncertaintyPoints = SocEstimator.TYPED_POINTS,
        )
        now += 6 * 60_000L
        val expected = SocEstimator.TYPED_POINTS + 6 * SocEstimator.UNKNOWN_POINTS_PER_MIN + 0.05
        listOf<(SocEstimator) -> Unit>({ it.anchor(typed) }, { it.resume(estimate) }).forEach { from ->
            val e = estimator()
            from(e)
            assertEquals(expected, e.lastBattery!!.uncertaintyPoints!!, 0.01)
            e.onFix(0.0, now)
            e.refresh()
            assertEquals(expected, e.lastBattery!!.uncertaintyPoints!!, 0.01)
        }
    }

    /** Campaign of 28/12: opened again after 130 km, the level was « unknown » with half the battery left. */
    @Test
    fun aLongDriveGoesOnAfterARestart() {
        val e = estimator()
        e.anchor(obd(90.0))
        e.onFix(0.0, now)
        e.drive(150.0)
        val before = e.lastBattery!!
        assertTrue("$before", before.uncertaintyPoints!! > SocEstimator.MAX_UNCERTAINTY_POINTS)
        val saved = ManualLevels.EMPTY.leave("e208", before).encode(now)
        now += 2 * 60_000L
        val again = estimator()
        again.resume(ManualLevels.decode(saved).levelOf("e208", now)!!.asEstimate())
        val back = again.lastBattery!!
        assertTrue("$back", back.usableAt(now))
        assertEquals("two minutes unseen", before.uncertaintyPoints!! + 1, back.uncertaintyPoints!!, 0.2)
        // Unseen for long, it is lost as before.
        now += 20 * 60_000L
        again.refresh()
        assertFalse(again.lastBattery!!.usableAt(now))
    }

    /** Campaign of 28/12: out of a tunnel, the car had more battery than one that had driven above it. */
    @Test
    fun theWayThroughATunnelIsCounted() {
        val e = estimator()
        e.anchor(obd(60.0))
        val north = 1.0 / 111.195
        e.onFix(25.0, now, SocEstimator.Position(45.0, 5.0))
        now += 3 * 60_000L
        e.onFix(25.0, now, SocEstimator.Position(45.0 + 4.5 * north, 5.0))
        val out = e.lastBattery!!
        assertEquals(60 - 4.5 * 0.15 / 46 * 100, out.socPercent, 0.05)
        assertTrue("the time unseen still counts", out.uncertaintyPoints!! > SocEstimator.APPROVED_POINTS + 1.4)
        // Parked in a basement: the position comes back a few metres off.
        now += 5 * 60_000L
        e.onFix(0.0, now, SocEstimator.Position(45.0 + 4.6 * north, 5.0))
        assertEquals(out.socPercent, e.lastBattery!!.socPercent, 0.0)
        // Not a car: a train, a plane, or a wrong position.
        now += 60_000L
        e.onFix(0.0, now, SocEstimator.Position(46.0, 5.0))
        assertEquals(out.socPercent, e.lastBattery!!.socPercent, 0.0)
    }

    private val home = SocEstimator.Position(48.0, 2.0)

    /** Typed, [parkedMin] parked with VoltNav closed, opened again, then a motorway trip that starts [atKm] away. */
    private fun typedThenOpenedAgain(parkedMin: Int, atKm: Double = 0.0, seenParked: Boolean = true): BatteryState {
        val typed = ManualVehicleDataProvider { now }.apply { enter(50.0) }
        val stood = SocEstimator.Stood(home, now)
        now += parkedMin * 60_000L
        val e = estimator().apply { anchor(typed.lastBattery!!) }
        val here = SocEstimator.Position(home.lat + atKm / 111.195, home.lon)
        e.onFix(0.0, now, here, stood.takeIf { seenParked })
        typed.setDriving(2 * 60_000L)
        e.drive(60.0)
        assertFalse(typed.lastBattery!!.usableAt(now))
        return e.lastBattery!!
    }

    /** Typed 20 min before leaving, VoltNav opened again: there was no battery left after 2 min of driving. */
    @Test
    fun aLevelTypedBeforeLeavingOutlivesARestart() {
        val used = 60 * 0.15 / 46 * 100
        val kept = typedThenOpenedAgain(20)
        assertTrue("$kept", kept.usableAt(now))
        assertEquals("the way driven is counted", 50.0 - used, kept.socPercent, 0.1)
        assertEquals("the doubt of a typed level", 2.2 + used * 0.15, kept.uncertaintyPoints!!, 0.4)
        // Opened again when already leaving: the first metres are counted too.
        assertEquals(50.0 - used - 0.9 * 1.3 * 0.15 / 46 * 100, typedThenOpenedAgain(20, atKm = 0.9).socPercent, 0.1)
        val moved = typedThenOpenedAgain(20, atKm = 5.0)
        assertFalse("found elsewhere: it drove", moved.usableAt(now))
        assertEquals("and used that much", 50.0 - used - 5 * 1.3 * 0.15 / 46 * 100, moved.socPercent, 0.1)
        assertFalse("never seen parked", typedThenOpenedAgain(20, seenParked = false).usableAt(now))
    }

    /** The same, when what was kept on disk is the estimate, already unsure of the time without GPS. */
    @Test
    fun anEstimateKeptWhileParkedOutlivesARestart() {
        val e = estimator()
        e.anchor(ManualVehicleDataProvider { now }.apply { enter(50.0) }.lastBattery!!)
        val stood = SocEstimator.Stood(home, now)
        now += 15 * 60_000L
        e.refresh()
        assertFalse(e.lastBattery!!.usableAt(now))
        val saved = ManualLevels.EMPTY.leave("kona", e.lastBattery).encode(now)
        now += 5 * 60_000L
        val again = estimator()
        again.resume(ManualLevels.decode(saved).estimateAfterRestart("kona", null, now)!!)
        assertFalse("not found yet", again.lastBattery!!.usableAt(now))
        again.onFix(0.0, now, home, stood)
        assertTrue("${again.lastBattery}", again.lastBattery!!.usableAt(now))
        assertEquals(50.0, again.lastBattery!!.socPercent, 0.0)
    }

    /** A break with the phone asleep: no position for 20 min, then found at the same place. */
    @Test
    fun aBreakWithoutPositionsKeepsTheLevel() {
        val e = estimator()
        e.anchor(obd(60.0))
        e.onFix(0.0, now, home)
        val stood = SocEstimator.Stood(home, now)
        now += 20 * 60_000L
        e.refresh()
        assertFalse(e.lastBattery!!.usableAt(now))
        e.onFix(0.0, now, home, stood)
        assertTrue("${e.lastBattery}", e.lastBattery!!.usableAt(now))
        assertEquals(60.0, e.lastBattery!!.socPercent, 0.0)
        assertFalse(e.lastBattery!!.toConfirm)
        now += 60 * 60_000L
        e.onFix(0.0, now, home, stood)
        assertTrue("${e.lastBattery}", e.lastBattery!!.usableAt(now))
        assertTrue("long enough to go and come back", e.lastBattery!!.toConfirm)
        now += 7 * 3_600_000L
        e.onFix(0.0, now, home, stood)
        assertFalse("the night", e.lastBattery!!.usableAt(now))
    }

    /** Typed at home, gone an hour later: to be confirmed, whether VoltNav was closed meanwhile or not. */
    @Test
    fun aLevelTypedAnHourBeforeLeavingIsToConfirm() {
        fun leave(closed: Boolean): BatteryState {
            var e = estimator()
            e.anchor(ManualVehicleDataProvider { now }.apply { enter(50.0) }.lastBattery!!)
            val stood = SocEstimator.Stood(home, now)
            val saved = ManualLevels.EMPTY.leave("kona", e.lastBattery).encode(now)
            now += 60 * 60_000L
            if (closed) {
                e = estimator()
                e.resume(ManualLevels.decode(saved).estimateAfterRestart("kona", null, now)!!)
                assertFalse(e.lastBattery!!.usableAt(now))
            }
            e.onFix(0.0, now, home, stood)
            return e.lastBattery!!
        }
        listOf(true, false).map(::leave).forEach {
            assertTrue("$it", it.toConfirm)
            assertEquals(50.0, it.socPercent, 0.0)
            assertNull("not lost", it.validUntilMs)
        }
    }

    /** Killed on the road and opened again further on: the way driven meanwhile is not a gift. */
    @Test
    fun theWayDrivenWithTheAppClosedIsCounted() {
        listOf(5.0 to 5, 20.0 to 15, 60.0 to 35).forEach { (km, minutes) ->
            val e = estimator()
            e.anchor(obd(80.0))
            e.onFix(25.0, now, home)
            val saved = ManualLevels.EMPTY.leave("kona", e.lastBattery, e.lastSeen).encode(now)
            now += minutes * 60_000L
            val levels = ManualLevels.decode(saved)
            val again = estimator()
            // Opened, closed again before any position, then opened for good.
            again.resume(levels.estimateAfterRestart("kona", null, now)!!, levels.seenAt("kona"))
            val twice = ManualLevels.decode(
                ManualLevels.EMPTY.leave("kona", again.lastBattery, again.lastSeen).encode(now),
            )
            val last = estimator()
            last.resume(twice.estimateAfterRestart("kona", null, now)!!, twice.seenAt("kona"))
            last.onFix(25.0, now, SocEstimator.Position(home.lat + km / 111.195, home.lon))
            val level = last.lastBattery!!
            val road = km * 1.2 * 0.15 / 46 * 100
            assertTrue("$km km: $level", level.socPercent in 80 - road * 1.15..80 - road)
            val doubt = SocEstimator.APPROVED_POINTS + minutes * SocEstimator.UNKNOWN_POINTS_PER_MIN
            assertTrue("$km km: the doubt stays", level.uncertaintyPoints!! >= doubt)
            assertEquals("$km km", doubt < SocEstimator.MAX_UNCERTAINTY_POINTS, level.usableAt(now))
        }
    }

    /** Closed while driving, 15 km further: the route left tells the way, the straight line only guesses it. */
    @Test
    fun theRouteTellsTheWayDrivenWhileClosed() {
        fun reopened(): SocEstimator {
            val level = BatteryState(
                80.0,
                now,
                DataOrigin.ESTIMATED,
                source = TelemetrySource.ESTIMATE,
                uncertaintyPoints = 2.0,
            )
            val seen = SocEstimator.Seen(home, now)
            now += 10 * 60_000L
            return estimator().apply {
                resume(level, seen)
                onFix(25.0, now, SocEstimator.Position(home.lat + 15 / 111.195, home.lon))
            }
        }
        fun after(km: Double) = 80 - km * 0.15 / 46 * 100
        val guessed = reopened()
        assertTrue(guessed.lastBattery!!.toConfirm)
        assertEquals(after(15 * 1.3), guessed.lastBattery!!.socPercent, 0.1)
        for (km in listOf(15.5, 17.0, 26.0)) {
            val told = reopened().apply { wayDriven(km) }
            assertFalse("$km", told.lastBattery!!.toConfirm)
            assertEquals("$km", after(km), told.lastBattery!!.socPercent, 0.1)
            told.wayDriven(20.0)
            assertEquals("told once", after(km), told.lastBattery!!.socPercent, 0.1)
        }
        // Shorter than the straight line, or far longer: another route, it says nothing of this drive.
        for (km in listOf(-5.0, 9.0, 45.0)) {
            val other = reopened().apply { wayDriven(km) }
            assertTrue("$km", other.lastBattery!!.toConfirm)
            assertEquals("$km", after(15 * 1.3), other.lastBattery!!.socPercent, 0.1)
        }
    }

    /** Emulator, 29/12: killed on the road, opened again 15 km further, « Reprendre » had no level to go on with. */
    @Test
    fun aTripTakenUpFurtherOnKeepsItsLevel() {
        // 60 km driven first: what following them left unsure is not a doubt on the time closed.
        val e = estimator().apply {
            anchor(ManualVehicleDataProvider { now }.apply { enter(90.0) }.lastBattery!!)
            onFix(0.0, now, home)
            drive(60.0)
        }
        val before = e.lastBattery!!
        for ((km, minutes) in listOf(5 to 3, 5 to 8, 15 to 9, 20 to 12, 20 to 15)) {
            val seen = SocEstimator.Seen(home, now)
            val saved = before.copy(timestampMs = now)
            now += minutes * 60_000L
            val again = estimator().apply {
                resume(saved, seen)
                onFix(25.0, now, SocEstimator.Position(home.lat + km / 111.195, home.lon))
            }
            fun level() = again.lastBattery!!
            val hold = ResumeLevelHold.decide(level(), level().usableAt(now) && again.carriesOn(level()), now)
            assertTrue("$km km: ${hold.level}", hold.level is ResumeLevel.Used)
            assertTrue("$km km: nothing to ask yet", again.awaitsWay)
            fun used() = (hold.input(level(), true, now) as BatteryInput.Use).socPercent
            val real = before.socPercent - km * 1.1 * 0.15 / 46 * 100
            // The route does not tell: the trip still goes on, never on a better level, and it is said.
            again.wayDriven(km * 0.5)
            assertTrue("$km km: ${used()} for $real", level().toConfirm && used() in real - 2..real)
            again.wayDriven(km * 1.1)
            assertFalse(level().toConfirm)
            assertFalse(again.awaitsWay)
            // Slowly enough for a stop, that time stays unseen.
            val moving = km * 60.0 / minutes > 50
            assertTrue("$km km: and for the rest of the trip", !moving || again.carriesOn(level()))
            assertTrue("$km km: ${used()} for $real", used() in real - 2..real + 0.1)
        }
    }

    /** Closed twice in a row on the road, the trip taken up in between. */
    @Test
    fun aTripTakenUpTwiceKeepsItsLevel() {
        var level = BatteryState(80.0, now, DataOrigin.ESTIMATED, uncertaintyPoints = 2.0, unseenPoints = 2.0)
        var at = home
        for (km in listOf(5, 15, 20, 15)) {
            val seen = SocEstimator.Seen(at, now)
            val saved = ManualLevels.EMPTY.leave("kona", level.copy(timestampMs = now), seen).encode(now)
            now += km * 36_000L // 100 km/h
            at = SocEstimator.Position(at.lat + km / 111.195 / 1.1, at.lon)
            val levels = ManualLevels.decode(saved)
            val e = estimator().apply {
                resume(levels.estimateAfterRestart("kona", null, now)!!, levels.seenAt("kona"))
                onFix(25.0, now, at)
            }
            assertTrue("$km km: ${e.lastBattery}", e.lastBattery!!.usableAt(now) && e.carriesOn(e.lastBattery!!))
            e.wayDriven(km.toDouble())
            assertFalse(e.lastBattery!!.toConfirm)
            val expected = level.socPercent - km * 0.15 / 46 * 100
            level = e.lastBattery!!
            assertEquals("$km km", expected, level.socPercent, 0.15)
        }
    }

    /** Little way for the time closed: there may have been a charge, that time stays unseen. */
    @Test
    fun aStopWhileClosedIsNotForgotten() {
        val level = BatteryState(80.0, now, DataOrigin.ESTIMATED, uncertaintyPoints = 2.0)
        val seen = SocEstimator.Seen(home, now)
        now += 11 * 60_000L
        val e = estimator().apply {
            resume(level, seen)
            onFix(25.0, now, SocEstimator.Position(home.lat + 5 / 111.195, home.lon))
            wayDriven(6.0)
        }
        assertFalse(e.carriesOn(e.lastBattery!!))
        assertTrue(e.lastBattery!!.uncertaintyPoints!! > 7)
        // Nobody took the trip up: after a while the driver is asked.
        val alone = estimator().apply {
            resume(level.copy(timestampMs = now), SocEstimator.Seen(home, now))
            now += 5 * 60_000L
            onFix(25.0, now, SocEstimator.Position(home.lat + 5 / 111.195, home.lon))
        }
        assertTrue(alone.awaitsWay)
        now += 4 * 60_000L
        assertFalse(alone.awaitsWay)
        assertTrue(alone.lastBattery!!.toConfirm)
    }

    /** « Avez-vous rechargé ? » left without an answer took the battery away until the destination. */
    @Test
    fun aChargeNobodyConfirmedLeavesTheLevelToConfirm() {
        val e = estimator()
        e.anchor(obd(40.0))
        e.onFix(0.0, now, home)
        e.doubt()
        e.drive(60.0)
        val level = e.lastBattery!!
        assertTrue("$level", level.usableAt(now) && level.toConfirm)
        assertEquals("as if it had not charged", 40.0 - 60 * 0.15 / 46 * 100, level.socPercent, 0.1)
        assertFalse("asked again before another trip", e.carriesOn(level))

        val saved = ManualLevels.EMPTY.leave("kona", level).encode(now)
        val again = estimator()
        again.resume(ManualLevels.decode(saved).estimateAfterRestart("kona", null, now)!!)
        assertTrue("still said after a restart", again.lastBattery!!.toConfirm)

        again.notCharged()
        assertFalse(again.lastBattery!!.toConfirm)
        assertEquals(level.socPercent, again.lastBattery!!.socPercent, 0.1)
        now += 1000
        e.anchor(obd(80.0))
        assertFalse("told by the car or the driver", e.lastBattery!!.toConfirm)
    }
}

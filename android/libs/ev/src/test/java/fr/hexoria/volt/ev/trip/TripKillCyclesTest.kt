package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.charge.ChargeStrategy
import fr.hexoria.volt.ev.garage.BatterySpec
import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.GarageFile
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.ManualLevels
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Sourced
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guillaume's request (campaign 4): « Garantir la reprise après plusieurs interruptions successives, y compris pendant
 * une recharge. Tester cinq cycles consécutifs de destruction du processus et de reprise, avec conservation des
 * étapes, bornes remplacées, préférences et niveaux de batterie. »
 *
 * Everything that survives a process death is in [Disk], as bytes (JSON or text); a [Process] holds only memory and
 * is thrown away at each kill. Organic Maps' route points follow its real rules ([FakeOrganicMaps]): loading them
 * consumes the file, and its save on pause deletes it in planning before the route is built. Each scenario goes
 * through [CYCLES] consecutive deaths and checks, every time, the stops, the replaced and excluded chargers, the
 * vehicle and its charging choices, the battery level and its age, and that the guidance never starts by itself.
 */
class TripKillCyclesTest {
    private val t0 = 1_800_000_000_000L
    private val minute = 60_000L

    /** One route point: [chargeId] for VoltNav's charging stops (VoltAutoStops in the app). */
    private data class Mark(val lat: Double, val lon: Double, val title: String, val type: Type, val passed: Boolean) {
        enum class Type { START, STOP, FINISH }
    }

    /** What is on disk: survives every kill, as bytes. */
    private class Disk {
        var snapshot: String? = null
        var omPoints: List<Mark>? = null
        var garage: String = ""
        var manualLevels: String = ""

        /** Typed level « soc;time;validUntil », as VoltSetup keeps it. */
        var typed: String? = null

        /** The open charging session's trip (null value: outside a trip), absent when no session is open. */
        var session: OpenSession? = null

        /** VoltDriverChoices' line: the driver's chargers for the destination, written at each change. */
        var choices: String? = null

        /**
         * MwmActivity's saved instance state holds the plan screen (RoutingPlanFragment): Android gives it back when
         * the app is relaunched from the recent apps after a process death (campaign 5, N1).
         */
        var planScreen = false
    }

    /** Organic Maps' route marks and saved points, with its rules. Marks and routing state are memory. */
    private class FakeOrganicMaps(private val disk: Disk) : SavedRoutePoints {
        var marks: List<Mark> = emptyList()
        var navigating = false
        var planning = false
        var built = false

        val state get() = RouteState(navigating, planning, built)

        override fun hasSaved() = disk.omPoints != null

        // RoutingManager::SaveRoutePoints: passed points left out, nothing to save deletes the file.
        override fun saveNow() {
            val left = marks.filterNot { it.passed }
            disk.omPoints = left.takeIf { it.size >= 2 && it.last().type == Mark.Type.FINISH }
        }

        // RoutingController.saveRoute.
        override fun saveAsOrganicMaps() {
            if (navigating || (planning && built)) {
                saveNow()
            } else if (planning) {
                disk.omPoints = null
            }
        }

        // RoutingManager::LoadRoutePoints reads AND deletes the file, then the route is built in planning.
        override fun restore(): RestoredRoute? {
            val saved = disk.omPoints ?: return null
            if (marks.isNotEmpty()) return null
            disk.omPoints = null
            // RoutingManager::LoadRoutePoints refuses an empty or unreadable file.
            if (saved.isEmpty()) return null
            marks = saved
            planning = true
            built = false
            val stops = marks.filter { it.type == Mark.Type.STOP }.map { it.lat to it.lon }
            return RestoredRoute(marks.last().let { it.lat to it.lon }, stops)
        }

        override fun delete() {
            disk.omPoints = null
        }
    }

    /** One run of the app: memory only. Mirrors VoltTripResume, VoltTripPrep's choices, VoltAutoStops, VoltSetup. */
    private inner class Process(val disk: Disk, var now: Long) {
        val om = FakeOrganicMaps(disk)
        val keeper = TripKeeper(
            object : SnapshotStore {
                override fun read() = disk.snapshot

                override fun write(json: String) {
                    disk.snapshot = json
                }

                override fun clear() {
                    disk.snapshot = null
                }
            },
            om,
        )
        val autoStops = mutableMapOf<Pair<Double, Double>, String>()
        var pinned = listOf<String>()
        var excluded = listOf<String>()
        var chargingScreen = false
        var card: StartupAction.Offer? = null
        var cardLevel: ResumeLevel? = null
        var cardHold: ResumeLevelHold? = null
        val driverChoices = DriverChoices()

        fun garage(): Garage = GarageFile.parse(disk.garage)

        /** VoltSetup at start: the typed level, else the estimate kept for the active vehicle. */
        fun battery(): BatteryState? {
            val typed = disk.typed?.split(';')?.let { (soc, time, until) ->
                BatteryState(
                    soc.toDouble(),
                    time.toLong(),
                    DataOrigin.MANUAL,
                    source = TelemetrySource.MANUAL,
                    trust = DataTrust.TYPED_BY_DRIVER,
                    validUntilMs = until.toLongOrNull(),
                )
            }
            if (typed?.usableAt(now) == true) return typed
            val id = garage().selectedId ?: return typed
            val estimate = ManualLevels.decode(disk.manualLevels).estimateAfterRestart(id, typed, now)
            return estimate ?: typed
        }

        /**
         * MwmActivity at start. Relaunched from the recent apps, onResumeFragments finds the plan screen Android gave
         * back while nothing is planned and closes it (onPlanningCancelled, VoltTripResume.onPlanningClosed) before
         * processStartupIntent calls VoltTripResume.onStartup.
         */
        fun startup(fromRecents: Boolean = true): StartupAction {
            val nothingPlanned = !om.planning && !om.navigating
            if (fromRecents && disk.planScreen && nothingPlanned) planningClosed()
            val action = keeper.startup(now, navigationRunning = false, here = 48.01 to 0.21) { rebuildFrom(it) }
            when (action) {
                is StartupAction.Offer -> {
                    card = action
                    val b = battery()
                    cardHold = ResumeLevelHold.decide(b, b?.usableAt(now) == true, now)
                    cardLevel = cardHold!!.level
                }

                is StartupAction.RestorePlanning -> action.kept?.let {
                    restoreAutoStops(it)
                    keepChoices(it)
                }

                else -> Unit
            }
            return action
        }

        private fun restoreAutoStops(s: TripSnapshot) {
            ResumePlan.of(s, emptyList(), null).chargeStops.forEach { (lat, lon, id) -> autoStops[lat to lon] = id }
        }

        /** « Reprendre », as VoltTripResume.resume. */
        fun tapResume(): ResumePlan {
            val s = card!!.snapshot
            val g = garage()
            val plan = ResumePlan.of(s, g.vehicles.map { it.id }, g.selectedId)
            plan.selectVehicleId?.let { disk.garage = GarageFile.toJson(g.select(it)) }
            restoreAutoStops(s)
            keepChoices(s)
            val resumed = keeper.resume(s, now) { rebuildFrom(it) }
            chargingScreen = resumed.charging && ChargeSessions.belongsTo(disk.session, resumed)
            return plan
        }

        private fun rebuildFrom(s: TripSnapshot) {
            om.marks = listOf(Mark(48.01, 0.21, "Me", Mark.Type.START, false)) +
                s.stopsLeft.map { Mark(it.lat, it.lon, it.title, Mark.Type.STOP, false) } +
                Mark(s.destination.lat, s.destination.lon, s.destination.title, Mark.Type.FINISH, false)
            om.planning = true
            om.built = false
        }

        /** VoltTripPrep.keepChoices: the snapshot's chargers for its destination, written at once. */
        fun keepChoices(s: TripSnapshot) {
            driverChoices.restore(TripKey.place(s.destination.lat, s.destination.lon), s.pinnedIds, s.excludedIds)
            choicesChanged()
            pinned = s.pinnedIds
            excluded = s.excludedIds
        }

        fun choicesChanged() {
            disk.choices = driverChoices.encode(now)
        }

        /** VoltTripPrep.start: the choices of the route's destination, from disk after a death. */
        fun prepare() {
            val finish = om.marks.last()
            driverChoices.forDestination(TripKey.place(finish.lat, finish.lon), disk.choices, now)
            pinned = driverChoices.pinned.toList()
            excluded = driverChoices.excluded.toList()
        }

        /** « Remplacer » in the planning. */
        fun replace(oldId: String, newId: String) {
            driverChoices.replaced(oldId, newId)
            choicesChanged()
            pinned = driverChoices.pinned.toList()
            excluded = driverChoices.excluded.toList()
        }

        /** VoltTripResume.onPlanningClosed. */
        fun planningClosed() {
            if (!keeper.planningClosed()) return
            driverChoices.clear()
            disk.choices = null
        }

        /** The kind of route built, as the engine says it: null while there is none. */
        var pick: RoutePick? = null

        /** The router answers. */
        fun routeBuilt() {
            om.built = true
            keeper.routeBuilt(om.state, om.marks.last().let { it.lat to it.lon }, stops(), pick)
        }

        fun startGuidance() {
            om.navigating = true
            om.planning = false
            val trip = keeper.guidanceStarted(current(TripSnapshot.Status.DRIVING), now)
            if (ChargeSessions.closeAtGuidanceStart(disk.session, trip.tripId!!)) endSession()
        }

        /** Periodic save while guiding, or a save after a change. */
        fun save() {
            val last = keeper.snapshot()!!
            keeper.record(current(last.status).copy(charging = last.charging, guiding = om.navigating), now)
        }

        private fun stops() = om.marks.filter { it.type == Mark.Type.STOP }.map {
            SavedStop(it.lat, it.lon, it.title, autoStops[it.lat to it.lon], it.passed)
        }

        fun current(status: TripSnapshot.Status): TripSnapshot {
            val finish = om.marks.last()
            val g = garage()
            val b = battery()
            return TripSnapshot(
                status = status,
                destination = SavedStop(finish.lat, finish.lon, finish.title),
                stops = stops(),
                vehicleId = g.selectedId,
                routing = "car",
                lastLat = 48.0,
                lastLon = 0.2,
                socPercent = b?.socPercent,
                socOrigin = b?.origin,
                socTimeMs = b?.timestampMs,
                remainingKm = 380.0,
                remainingS = 14_000.0,
                lastActivityMs = now,
                charging = status == TripSnapshot.Status.CHARGING,
                pinnedIds = pinned,
                excludedIds = excluded,
                guiding = status == TripSnapshot.Status.DRIVING && om.navigating,
                routePick = pick,
            )
        }

        fun stopGuidance(keep: Boolean = false, nearCharger: Boolean = false) {
            if (keep) keeper.keepRoute(stops())
            om.navigating = false
            if (keep) {
                om.planning = true
                om.built = false
            } else {
                om.marks = emptyList()
                om.delete() // RoutingController.cancel deletes the saved points.
            }
            keeper.guidanceStopped(disk.session, nearCharger, arrivedByDistance = false, nowMs = now)
        }

        fun startSession() {
            val trip = keeper.liveTripId()
            disk.session = OpenSession(trip)
            keeper.charging(true, OpenSession(trip), now)
            chargingScreen = true
        }

        fun endSession() {
            val s = disk.session ?: return
            disk.session = null
            keeper.charging(false, s, now)
        }

        /** Home, another app in front: MwmActivity.onSaveInstanceState (with the plan screen when planning). */
        fun home() {
            disk.planScreen = om.planning
            keeper.saveOnPause(om.state)
        }
    }

    private val e208 = GarageVehicle(
        "e208",
        "e-208",
        Powertrain.ELECTRIC,
        battery = BatterySpec(Sourced.manual(46.0)),
        chargeChoice = ChargeChoicePrefs(
            strategy = ChargeStrategy.ECONOMY,
            avoidedNetworks = setOf("Tesla"),
            subscriptions = mapOf("Izivia" to 0.35),
            maxDetourMin = 10.0,
        ),
    )
    private val kona = GarageVehicle("kona", "Kona", Powertrain.ELECTRIC, battery = BatterySpec(Sourced.manual(64.0)))

    private val royanMarks = listOf(
        Mark(49.4, 2.1, "Me", Mark.Type.START, false),
        Mark(49.36, 1.01, "⚡ Lidl", Mark.Type.STOP, true),
        Mark(47.39, 0.68, "Chez Paul", Mark.Type.STOP, false),
        Mark(46.58, 0.34, "⚡ Maze", Mark.Type.STOP, false),
        Mark(45.624, -1.029, "Royan", Mark.Type.FINISH, false),
    )

    /** A Royan trip planned and guided: a passed charger, the driver's stop, a charger chosen with « Remplacer ». */
    private fun guidedTrip(disk: Disk = Disk()): Process {
        disk.garage = GarageFile.toJson(Garage(listOf(e208, kona), "e208"))
        disk.typed = "60;$t0;${t0 + 30 * minute}"
        val p = Process(disk, t0)
        p.om.marks = royanMarks
        p.om.planning = true
        p.autoStops[49.36 to 1.01] = "FRLDL"
        p.autoStops[46.58 to 0.34] = "IZIVIA-MAZE"
        p.pinned = listOf("IZIVIA-MAZE")
        p.excluded = listOf("IONITY-LONGUE")
        p.routeBuilt()
        p.startGuidance()
        return p
    }

    /** Everything the driver chose, checked after each death. */
    private fun assertTripKept(s: TripSnapshot, tripId: String?) {
        assertEquals(tripId, s.tripId)
        assertEquals("Royan", s.destination.title)
        assertEquals(listOf("Chez Paul", "⚡ Maze"), s.stopsLeft.map { it.title })
        assertEquals(listOf(null, "IZIVIA-MAZE"), s.stopsLeft.map { it.chargeId })
        assertEquals(listOf("IZIVIA-MAZE"), s.pinnedIds)
        assertEquals(listOf("IONITY-LONGUE"), s.excludedIds)
        assertEquals("e208", s.vehicleId)
    }

    private fun assertPrefsKept(disk: Disk) {
        val g = GarageFile.parse(disk.garage)
        assertEquals("e208", g.selectedId)
        assertEquals(e208.chargeChoice, g.selected!!.chargeChoice)
    }

    private fun kill(p: Process, after: Long = 3 * minute) = Process(p.disk, p.now + after)

    @Test
    fun fiveDeathsWhileGuidingBringTheTripBackEachTime() {
        var p = guidedTrip()
        val tripId = TripSnapshot.parse(p.disk.snapshot!!)!!.tripId
        assertNotNull(tripId)
        repeat(CYCLES) { cycle ->
            p.save()
            p.home()
            p = kill(p)
            // The driver switched to the Kona meanwhile, the trip's vehicle comes back.
            if (cycle == 2) p.disk.garage = GarageFile.toJson(Garage(listOf(e208, kona), "kona"))
            val action = p.startup()
            assertTrue("cycle $cycle: $action", action is StartupAction.Offer)
            assertTripKept(p.card!!.snapshot, tripId)
            p.tapResume()
            assertFalse(p.om.navigating)
            // A death before the rebuild loses nothing either.
            assertNotNull("cycle $cycle", p.disk.omPoints)
            p.routeBuilt()
            // Only the driver starts it, on the plan shown.
            assertFalse(p.om.navigating)
            p.startGuidance()
            assertPrefsKept(p.disk)
            assertTripKept(TripSnapshot.parse(p.disk.snapshot!!)!!, tripId)
        }
    }

    /** The toll-free route the driver took: saved with the trip, and not lost by a save while it is built again. */
    @Test
    fun theKindOfRouteOutlivesADeath() {
        val p = guidedTrip()
        val second = RoutePick(tollFree = true, secondFrom = 48.5 to 2.25, secondBy = 48.7 to 2.5)
        p.pick = second
        p.save()
        p.pick = null
        p.save()
        val again = kill(p)
        again.startup()
        assertEquals(second, again.card!!.snapshot.routePick)
        again.tapResume()
        again.routeBuilt()
        assertEquals(second, again.keeper.snapshot()!!.routePick)
        // Another route picked in the plan shown: this one from now on.
        again.pick = RoutePick()
        again.routeBuilt()
        assertEquals(RoutePick(), again.keeper.snapshot()!!.routePick)
    }

    @Test
    fun fiveDeathsDuringAChargeNeverLoseTheTripNorStartTheGuidance() {
        // N2: guidance, charging screen, « Start charging », Home, kill; « Reprendre »; Home, kill: trip gone.
        var p = guidedTrip()
        p.stopGuidance(nearCharger = true)
        p.startSession()
        val tripId = TripSnapshot.parse(p.disk.snapshot!!)!!.tripId
        repeat(CYCLES) { cycle ->
            p.home()
            p = kill(p, after = 20 * minute)
            val action = p.startup()
            assertTrue("cycle $cycle: $action", action is StartupAction.Offer)
            val s = p.card!!.snapshot
            assertTrue(s.charging)
            assertTrue(ChargeSessions.belongsTo(p.disk.session, s))
            assertTripKept(s, tripId)
            p.tapResume()
            assertTrue(p.chargingScreen)
            // The worst case of the campaign: Home before the rebuild ends (odd cycles), or after it.
            if (cycle % 2 == 1) p.routeBuilt()
            assertFalse(p.om.navigating)
            assertNotNull("cycle $cycle: Organic Maps' points", p.disk.omPoints)
            assertNotNull(p.disk.session)
            assertPrefsKept(p.disk)
        }
        // The charge ends, the driver starts: same trip, guided.
        p.home()
        p = kill(p)
        p.startup()
        p.tapResume()
        p.endSession()
        p.routeBuilt()
        p.startGuidance()
        assertEquals(tripId, TripSnapshot.parse(p.disk.snapshot!!)!!.tripId)
        assertFalse(TripSnapshot.parse(p.disk.snapshot!!)!!.charging)
    }

    @Test
    fun theRouteComesBackFromTheSnapshotWhenOrganicMapsLostItsPoints() {
        var p = guidedTrip()
        repeat(CYCLES) { cycle ->
            p.home()
            p = kill(p)
            p.disk.omPoints = null // whatever deleted them
            val action = p.startup()
            assertTrue("cycle $cycle: $action", action is StartupAction.Offer)
            p.tapResume()
            assertEquals(listOf("Me", "Chez Paul", "⚡ Maze", "Royan"), p.om.marks.map { it.title })
            assertNotNull(p.disk.omPoints)
            p.routeBuilt()
        }
    }

    @Test
    fun fiveDeathsAfterStopAndKeepAlwaysBringBackThePlanningNeverAChargeResume() {
        // N3: a session opened on an earlier trip and never ended.
        val disk = Disk()
        disk.session = OpenSession("trip-amiens")
        var p = guidedTrip(disk)
        // The guidance start closed it: the car is driving.
        assertNull(p.disk.session)
        // Even if one were still open (opened during this very trip), the kept route wins.
        p.disk.session = OpenSession(TripSnapshot.parse(p.disk.snapshot!!)!!.tripId)
        p.stopGuidance(keep = true)
        val kept = TripSnapshot.parse(p.disk.snapshot!!)!!
        assertEquals(TripSnapshot.Status.CANCELLED, kept.status)
        p.disk.session = null
        repeat(CYCLES) { cycle ->
            // Home right away, before the kept route is rebuilt.
            p.home()
            p = kill(p, after = 10 * minute)
            val action = p.startup()
            assertTrue("cycle $cycle: $action", action is StartupAction.RestorePlanning)
            assertNull(p.card)
            assertTrue(p.om.planning)
            assertFalse(p.om.navigating)
            assertEquals(listOf("Chez Paul", "⚡ Maze", "Royan"), p.om.marks.drop(1).map { it.title })
            assertEquals("IZIVIA-MAZE", p.autoStops[46.58 to 0.34])
            assertNotNull("cycle $cycle", p.disk.omPoints)
            if (cycle == 3) p.routeBuilt()
            assertPrefsKept(p.disk)
        }
        // Closing the planning ends the kept trip.
        p.keeper.planningClosed()
        p.om.delete()
        p = kill(p)
        assertEquals(StartupAction.Nothing, p.startup())
    }

    @Test
    fun aResumedTripWhoseRouteWasNeverFoundIsOfferedAgain() {
        var p = kill(guidedTrip())
        p.startup()
        p.tapResume()
        assertFalse(p.keeper.planningClosed(keep = true))
        assertFalse(p.keeper.tripRoute)
        p.om.delete()
        p = kill(p)
        assertTrue(p.startup() is StartupAction.Offer)
        // Given up on the card.
        p.keeper.end()
        assertEquals(StartupAction.Nothing, kill(p).startup())
    }

    @Test
    fun aStaleSessionNeverTurnsAKeptRouteIntoAChargeResume() {
        val sessionFromAmiens = OpenSession("trip-amiens")
        val royan = TripSnapshot.parse(guidedTrip().disk.snapshot!!)!!
        assertFalse(ChargeSessions.belongsTo(sessionFromAmiens, royan))
        assertEquals(
            TripSnapshot.Status.CANCELLED,
            GuidanceEnd.status(kept = true, chargingThisTrip = true, arrived = false, nearCharger = true),
        )
        // A session saved before trip ids counts only for a trip that was charging.
        assertFalse(ChargeSessions.belongsTo(OpenSession(null), royan))
        assertTrue(ChargeSessions.belongsTo(OpenSession(null), royan.copy(charging = true)))
        assertTrue(ChargeSessions.closeAtGuidanceStart(sessionFromAmiens, royan.tripId!!))
        assertFalse(ChargeSessions.closeAtGuidanceStart(OpenSession(royan.tripId), royan.tripId!!))
    }

    @Test
    fun onlyAnExplicitEndForgetsTheTrip() {
        // A plain stop.
        var p = guidedTrip()
        p.stopGuidance()
        p = kill(p)
        assertEquals(StartupAction.Nothing, p.startup())
        // « Start a new trip » on the card.
        p = kill(guidedTrip())
        assertTrue(p.startup() is StartupAction.Offer)
        p.keeper.end()
        p = kill(p)
        assertEquals(StartupAction.Nothing, p.startup())
        // The planning closed after a resume.
        p = kill(guidedTrip())
        p.startup()
        p.tapResume()
        p.keeper.planningClosed()
        p.om.delete()
        p = kill(p)
        assertEquals(StartupAction.Nothing, p.startup())
        // Arrival.
        p = guidedTrip()
        p.keeper.arrivedNow()
        p.stopGuidance()
        p = kill(p)
        assertEquals(StartupAction.Forget(ResumeDecision.Reason.FINISHED), p.startup())
        assertNull(p.disk.snapshot)
        // A route to another destination.
        p = kill(guidedTrip())
        p.startup()
        p.tapResume()
        p.om.marks = listOf(royanMarks.first(), Mark(50.63, 3.06, "Lille", Mark.Type.FINISH, false))
        p.routeBuilt()
        assertNull(p.disk.snapshot)
        // Expiry.
        p = kill(guidedTrip(), after = ResumePolicy.MAX_AGE_MS + minute)
        assertEquals(StartupAction.Forget(ResumeDecision.Reason.EXPIRED), p.startup())
        assertNull(p.disk.snapshot)
    }

    @Test
    fun aChangeIsSavedAtOnceAndKeptThroughFiveDeaths() {
        var p = guidedTrip()
        // « Remplacer » once more while guiding, then a death right after.
        p.pinned = listOf("IZIVIA-MAZE", "TOTAL-NIORT")
        p.excluded = listOf("IONITY-LONGUE", "IZIVIA-MAZE-2")
        p.save()
        repeat(CYCLES) { cycle ->
            p.home()
            p = kill(p)
            assertTrue("cycle $cycle", p.startup() is StartupAction.Offer)
            val s = p.card!!.snapshot
            assertEquals(listOf("IZIVIA-MAZE", "TOTAL-NIORT"), s.pinnedIds)
            assertEquals(listOf("IONITY-LONGUE", "IZIVIA-MAZE-2"), s.excludedIds)
            p.tapResume()
            assertEquals(s.pinnedIds, p.pinned)
            p.routeBuilt()
            p.save()
        }
    }

    @Test
    fun theCardSaysTheLevelThatWillBeUsedThroughFiveDeaths() {
        val disk = Disk()
        var p = guidedTrip(disk)
        val levels = mutableListOf<ResumeLevel>()
        repeat(CYCLES) { cycle ->
            // The estimate carried from the typed level, kept every 30 s by VoltSetup.
            if (cycle == 2) {
                val estimate = BatteryState(
                    55.0,
                    p.now,
                    DataOrigin.ESTIMATED,
                    source = TelemetrySource.ESTIMATE,
                    trust = DataTrust.ESTIMATED,
                    uncertaintyPoints = 3.0,
                )
                disk.manualLevels = ManualLevels.decode(disk.manualLevels).leave("e208", estimate).encode(p.now)
            }
            p.save()
            p.home()
            p = kill(p, after = 12 * minute)
            assertTrue("cycle $cycle", p.startup() is StartupAction.Offer)
            val shown = p.cardLevel!!
            levels += shown
            // What the preparation then decides, from the same reading.
            val b = p.battery()
            val decided = BatteryInput.choose(b, b?.usableAt(p.now) == true, assumeFull = false)
            when (shown) {
                is ResumeLevel.Used -> assertEquals(shown.socPercent, (decided as BatteryInput.Use).socPercent, 0.0)
                is ResumeLevel.Asked -> assertTrue("cycle $cycle", decided is BatteryInput.Ask)
            }
            // The snapshot's level (« 80 % (48 s) ») is never what the card announces as used.
            p.tapResume()
            p.routeBuilt()
        }
        // 12, 24 min: the typed 60 %, its age never reset by a death.
        assertEquals(ResumeLevel.Used(60.0, DataOrigin.MANUAL, 12 * minute), levels[0])
        assertEquals(ResumeLevel.Used(60.0, DataOrigin.MANUAL, 24 * minute), levels[1])
        // 36 and 48 min: typed too old, the estimate kept at 24 min carries on (an estimate, said so).
        assertEquals(ResumeLevel.Used(55.0, DataOrigin.ESTIMATED, 12 * minute, uncertaintyPoints = 3.0), levels[2])
        assertEquals(ResumeLevel.Used(55.0, DataOrigin.ESTIMATED, 24 * minute, uncertaintyPoints = 3.0), levels[3])
        // 60 min: the estimate kept at 24 min is past its 30 min too: the card says the level will be asked, with the
        // last known one and its true age.
        assertEquals(ResumeLevel.Asked(55.0, 36 * minute, 3.0), levels[4])
    }

    /** Where a death strikes after « Reprendre » or a restore: before the route is built, during it, after it. */
    private enum class Step { AFTER_RESTORE, DURING_BUILD, AFTER_BUILD }

    /** Brings [p] to [step] and kills it there, as the campaign did (Home, then « Stop » in the developer options). */
    private fun killAt(p: Process, step: Step): Process {
        when (step) {
            // Killed in front, before any pause: the plan screen saved at the previous Home comes back.
            Step.AFTER_RESTORE -> Unit

            Step.DURING_BUILD -> p.home()

            Step.AFTER_BUILD -> {
                p.routeBuilt()
                p.home()
            }
        }
        assertNotNull("$step: Organic Maps' points on disk at the death", p.disk.omPoints)
        return kill(p)
    }

    @Test
    fun scenario2ResumeAChargeThenKillFiveTimesAtEveryStepRelaunchedFromRecents() {
        // Campaign 5, N1: card from the launcher, « Reprendre » (charging), Home, kill; relaunched from the recent
        // apps: no card (the plan screen's cleanup had erased the trip), Home during the rebuild, kill: « Where to? ».
        var p = guidedTrip()
        p.stopGuidance(nearCharger = true)
        p.startSession()
        p.home()
        val tripId = TripSnapshot.parse(p.disk.snapshot!!)!!.tripId
        p = kill(p)
        assertTrue(p.startup(fromRecents = false) is StartupAction.Offer)
        p.tapResume()
        p.home()
        repeat(CYCLES) { cycle ->
            for (step in Step.entries) {
                p = killAt(p, step)
                val action = p.startup()
                assertTrue("cycle $cycle, $step: $action", action is StartupAction.Offer)
                assertTripKept(p.card!!.snapshot, tripId)
                assertTrue(p.card!!.snapshot.charging)
                p.tapResume()
                assertFalse(p.om.navigating)
                assertTrue(p.chargingScreen)
                assertEquals(setOf("IZIVIA-MAZE"), p.driverChoices.pinned)
                assertEquals(listOf("Chez Paul", "⚡ Maze", "Royan"), p.om.marks.drop(1).map { it.title })
            }
        }
    }

    @Test
    fun scenario3StopAndKeepWithAnOldSessionKilledFiveTimesAtEveryStep() {
        val disk = Disk()
        disk.session = OpenSession("trip-amiens")
        var p = guidedTrip(disk)
        p.stopGuidance(keep = true)
        p.home()
        repeat(CYCLES) { cycle ->
            for (step in Step.entries) {
                p = killAt(p, step)
                // Once per cycle, whatever deleted Organic Maps' points: the snapshot brings the kept route back.
                if (step == Step.DURING_BUILD && cycle % 2 == 0) p.disk.omPoints = null
                val action = p.startup()
                assertTrue("cycle $cycle, $step: $action", action is StartupAction.RestorePlanning)
                assertNotNull("cycle $cycle, $step", (action as StartupAction.RestorePlanning).kept)
                assertNull(p.card)
                assertFalse(p.om.navigating)
                assertTrue(p.om.planning)
                assertEquals(listOf("Chez Paul", "⚡ Maze", "Royan"), p.om.marks.drop(1).map { it.title })
                assertEquals("IZIVIA-MAZE", p.autoStops[46.58 to 0.34])
                assertEquals(setOf("IZIVIA-MAZE"), p.driverChoices.pinned)
                assertEquals(setOf("IONITY-LONGUE"), p.driverChoices.excluded)
                assertNotNull(p.disk.omPoints)
            }
        }
        // The driver closes the planning: the kept trip and its chargers end.
        p.planningClosed()
        p.om.delete()
        assertNull(p.disk.choices)
        p = kill(p)
        assertEquals(StartupAction.Nothing, p.startup())
    }

    @Test
    fun aReplacementInPlanningSurvivesFiveDeathsBeforeAnyGuidance() {
        // Campaign 5, N3 (08:31): « Remplacer » in planning, kill: the replaced charger came back (memory only).
        val disk = Disk()
        disk.garage = GarageFile.toJson(Garage(listOf(e208), "e208"))
        var p = Process(disk, t0)
        p.om.marks = royanMarks.map { it.copy(passed = false) }
        p.om.planning = true
        p.prepare()
        p.routeBuilt()
        p.replace("FRLDL", "TOTAL-NIORT")
        repeat(CYCLES) { cycle ->
            for (step in Step.entries) {
                p = killAt(p, step)
                val action = p.startup()
                // A bare planning: Organic Maps' points, protected through the rebuild.
                assertEquals("cycle $cycle, $step", StartupAction.RestorePlanning(null), action)
                assertTrue(p.keeper.tripRoute)
                p.prepare()
                assertEquals(listOf("TOTAL-NIORT"), p.pinned)
                assertEquals(listOf("FRLDL"), p.excluded)
            }
        }
    }

    @Test
    fun theHeldLevelIsTheOneThePreparationUses() {
        // Campaign 5, N2: typed 60 % at t0; the card 29 min later says « used », the guidance then shortens the
        // typed level to its drift budget: the preparation still plans with the level the card announced.
        var p = guidedTrip()
        p.home()
        p = kill(p, after = 29 * minute)
        assertTrue(p.startup() is StartupAction.Offer)
        assertEquals(ResumeLevel.Used(60.0, DataOrigin.MANUAL, 29 * minute), p.cardLevel)
        p.tapResume()
        p.now += minute
        val driving = p.battery()!!.let { it.copy(validUntilMs = it.timestampMs + 10 * minute) }
        assertTrue(BatteryInput.choose(driving, driving.usableAt(p.now), false) is BatteryInput.Ask)
        assertEquals(
            BatteryInput.Use(60.0, DataOrigin.MANUAL),
            p.cardHold!!.input(driving, driving.usableAt(p.now), p.now),
        )
    }

    private companion object {
        const val CYCLES = 5
    }
}

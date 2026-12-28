package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Campaign 5 (Alpha 4): N2 the resume card and the preparation decide the level once; N3 a charger chosen with
 * « Remplacer » or taken off survives any replan, a replan from the position and a process death in planning
 * included; N4 a replacement only offers chargers keeping the plan's own margins.
 */
class Campagne5Test {
    private val t0 = 1_800_000_000_000L
    private val minute = 60_000L

    // --- N2: one level decision for the card and the preparation ---

    /** A level typed [ageMin] minutes before the card, holding 30 min parked. */
    private fun typed(ageMin: Long, now: Long, validUntil: Long? = null) = BatteryState(
        62.0,
        now - ageMin * minute,
        DataOrigin.MANUAL,
        source = TelemetrySource.MANUAL,
        trust = DataTrust.TYPED_BY_DRIVER,
        validUntilMs = validUntil ?: (now - ageMin * minute + BatteryState.MANUAL_MAX_AGE_MS),
    )

    @Test
    fun cardAndPreparationAgreeForEveryTypedAge() {
        // The ages of the campaign's card screenshots and around the 30 min of a typed level.
        val usedAt = listOf(1L, 10L, 24L, 29L)
        for (age in listOf(1L, 10L, 24L, 29L, 31L, 45L)) {
            val card = t0
            val b = typed(age, card)
            val hold = ResumeLevelHold.decide(b, b.usableAt(card), card)
            assertEquals("$age min", age in usedAt, hold.level is ResumeLevel.Used)
            // « Reprendre », then the guidance starts: driving shortens the typed level to its drift budget
            // (ManualVehicleDataProvider.setDriving), and the preparation reads it 90 s after the card.
            val prep = card + 90_000L
            val driving = b.copy(validUntilMs = minOf(b.validUntilMs!!, b.timestampMs + 10 * minute))
            val input = hold.input(driving, driving.usableAt(prep), prep)
            when (val level = hold.level) {
                is ResumeLevel.Used -> {
                    assertEquals("$age min", BatteryInput.Use(62.0, DataOrigin.MANUAL), input)
                    assertEquals(age * minute, level.ageMs)
                }

                is ResumeLevel.Asked -> {
                    assertTrue("$age min", input is BatteryInput.Ask)
                    assertEquals(62.0, (input as BatteryInput.Ask).prefill!!, 0.0)
                }
            }
        }
        // What the campaign saw without the hold: the card said « used » at 24 and 29 min, the preparation asked.
        for (age in listOf(24L, 29L)) {
            val b = typed(age, t0)
            val prep = t0 + 90_000L
            val driving = b.copy(validUntilMs = b.timestampMs + 10 * minute)
            assertTrue(BatteryInput.choose(driving, driving.usableAt(prep), false) is BatteryInput.Ask)
        }
    }

    private fun estimate(soc: Double, at: Long, uncertainty: Double, validUntil: Long? = null) = BatteryState(
        soc,
        at,
        DataOrigin.ESTIMATED,
        source = TelemetrySource.ESTIMATE,
        trust = DataTrust.ESTIMATED,
        uncertaintyPoints = uncertainty,
        validUntilMs = validUntil,
    )

    @Test
    fun anEstimateIsToldByItsUncertaintyAndHeldForThePreparation() {
        // The estimate's timestamp is its last update (2 s): never shown as the level's age.
        val card = t0
        val e = estimate(80.0, card - 2_000L, 6.5)
        val hold = ResumeLevelHold.decide(e, e.usableAt(card), card)
        assertEquals(ResumeLevel.Used(80.0, DataOrigin.ESTIMATED, 2_000L, 6.5), hold.level)
        // A minute later, no GPS fix: its uncertainty passed 8 points and the estimator ended it.
        val later = estimate(80.0, card + 50_000L, 8.5, validUntil = card + 50_000L)
        val prep = card + minute
        assertFalse(later.usableAt(prep))
        assertEquals(BatteryInput.Use(80.0, DataOrigin.ESTIMATED), hold.input(later, false, prep))
        // Too uncertain at the card: asked, and the card says why with the uncertainty, not « too old (3 s) ».
        val stale = estimate(80.0, card - 3_000L, 9.0, validUntil = card - 3_000L)
        val asked = ResumeLevelHold.decide(stale, stale.usableAt(card), card)
        assertEquals(ResumeLevel.Asked(80.0, 3_000L, 9.0), asked.level)
        assertTrue(asked.input(stale, false, prep) is BatteryInput.Ask)
    }

    @Test
    fun aNewReadingOrTheEndOfTheHoldEndsTheDecision() {
        val card = t0
        val b = typed(29, card)
        val hold = ResumeLevelHold.decide(b, true, card)
        // The driver types a level after the card: it wins.
        val newer = typed(0, card + 2 * minute)
        assertNull(hold.input(newer, true, card + 2 * minute))
        // A new estimate is no new reading: the decision stays.
        assertEquals(
            BatteryInput.Use(62.0, DataOrigin.MANUAL),
            hold.input(estimate(61.0, card + 2 * minute, 1.0), true, card + 2 * minute),
        )
        // Past the hold, the preparation decides again with its own rule.
        assertNull(hold.input(b, false, card + ResumeLevelHold.HOLD_MS + 1))
        assertNull(hold.input(b, false, card - 1))
    }

    // --- N3: the driver's chargers belong to the destination ---

    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val estimator = EnergyConsumptionEstimator(profile)
    private val prefs = PlannerPreferences()

    private fun station(id: String, km: Double, kw: Double = 150.0) = StationOnRoute(
        ChargingStation(id, id, 0.0, 0.0, kw, setOf(Connector.CCS), network = id.substringBefore('-'), source = "t"),
        km,
        0.5,
    )

    /** Paris – Royan-like: fast chargers every 40 km, a slower one the driver picked with « Remplacer ». */
    private val stations = (1..12).map { station("ionity-$it", it * 40.0) } + station("total-niort", 170.0, kw = 100.0)

    private fun road(km: Int) = (1..km).map { RouteSegment(1.0, 110.0) }

    private fun ids(plan: fr.hexoria.volt.ev.ChargePlan) = plan.stops.map { it.stationOnRoute.station.id }

    @Test
    fun aPinnedChargerIsInEveryPlanWhileAhead() {
        val planner = EVRoutePlanner(profile, estimator)
        val free = planner.plan(road(480), 80.0, stations, prefs)
        assertFalse("not the planner's own pick", "total-niort" in ids(free))
        val pinned = prefs.copy(pinnedStationIds = setOf("total-niort"))
        val plan = planner.plan(road(480), 80.0, stations, pinned)
        assertTrue(plan.feasible)
        assertTrue(ids(plan).toString(), "total-niort" in ids(plan))
        assertFalse(plan.pinnedDropped)
        // A replan from the position (campaign 5, 08:39: setStartPoint, new key, full plan): 60 km driven, the
        // route and the chargers start from the car. The pinned charger stays, at any level.
        for (soc in listOf(30.0, 55.0, 70.0)) {
            val ahead = stations.filter { it.routeKm > 60.0 }.map { it.copy(routeKm = it.routeKm - 60.0) }
            val again = planner.plan(road(420), soc, ahead, pinned)
            assertTrue("$soc %", again.feasible)
            assertTrue("$soc %: ${ids(again)}", "total-niort" in ids(again))
        }
    }

    @Test
    fun aPinnedChargerPassedIsDroppedWithItsReason() {
        val choices = DriverChoices()
        choices.forDestination("45.6240,-1.0290", null, t0)
        choices.replaced("ionity-4", "total-niort")
        // 200 km driven: the chargers ahead no longer include it.
        val ahead = stations.filter { it.routeKm > 200.0 }.map { it.station.id }.toSet()
        assertEquals(listOf("total-niort"), choices.dropPinnedNotAhead(ahead))
        assertTrue(choices.pinned.isEmpty())
        // The replaced one stays excluded.
        assertEquals(setOf("ionity-4"), choices.excluded)
    }

    @Test
    fun theDriversChargersSurviveAProcessDeathInPlanning() {
        // 08:31 in the campaign: « Remplacer » in planning, kill before any guidance: they were only in memory.
        val before = DriverChoices()
        assertTrue(before.forDestination("45.6240,-1.0290", null, t0))
        before.replaced("FRLDL-1", "IZIVIA-MAZE")
        before.exclude("IONITY-LONGUE")
        val disk = before.encode(t0)
        val after = DriverChoices()
        assertTrue(after.forDestination("45.6240,-1.0290", disk, t0 + 5 * minute))
        assertEquals(setOf("IZIVIA-MAZE"), after.pinned)
        assertEquals(setOf("FRLDL-1", "IONITY-LONGUE"), after.excluded)
        // The same destination again keeps them; another one, or too old, starts from nothing.
        assertFalse(after.forDestination("45.6240,-1.0290", null, t0 + 6 * minute))
        assertEquals(setOf("IZIVIA-MAZE"), after.pinned)
        val lille = DriverChoices().apply { forDestination("50.6300,3.0600", disk, t0) }
        assertTrue(lille.pinned.isEmpty() && lille.excluded.isEmpty())
        val old = DriverChoices().apply { forDestination("45.6240,-1.0290", disk, t0 + ResumePolicy.MAX_AGE_MS + 1) }
        assertTrue(old.pinned.isEmpty())
        // A replacement that left no trip is undone: the old charger back, the new one free.
        after.revert("FRLDL-1", "IZIVIA-MAZE")
        assertEquals(setOf("IONITY-LONGUE"), after.excluded)
        assertTrue(after.pinned.isEmpty())
        // Nothing left: nothing written.
        after.clear()
        assertNull(after.encode(t0))
    }

    // --- N4: a replacement keeps the plan's rules ---

    @Test
    fun everyReplacementOfferedKeepsThePlanMarginsFromALowStart() {
        // Amiens 30 %: sparse chargers, a low departure. Whatever is offered passes the check with the margins.
        // Chargers every 5 km near the start (a replacement further on arrives lower), then sparse ones.
        val sparse = (6..20).map { station("a-$it", it * 5.0, kw = if (it % 2 == 0) 150.0 else 50.0) } + listOf(
            station("b-1", 230.0),
            station("b-2", 250.0),
            station("b-3", 270.0, kw = 50.0),
            station("c-1", 400.0),
        )
        val route = road(520)
        for (soc in listOf(30.0, 35.0, 45.0)) {
            val plan = EVRoutePlanner(profile, estimator).plan(route, soc, sparse, prefs)
            if (!plan.feasible) continue
            for (stop in plan.stops) {
                val replaced = stop.stationOnRoute.station.id
                val offered = StopReplacement.choices(route, plan, replaced, sparse, soc, profile, estimator, prefs)
                offered.forEach { c ->
                    val check = PlanCheck.run(
                        route,
                        c.plan.stops.map { it.stationOnRoute.routeKm },
                        c.plan.stops,
                        soc,
                        profile,
                        estimator,
                        prefs,
                    )
                    assertTrue("$soc %, $replaced -> ${c.station.station.id}", check.feasible && check.comfortable)
                }
            }
        }
    }

    /** Taken up a few minutes after a level was typed: what was driven since counts, as an estimate. */
    @Test
    fun aTripTakenUpCountsTheWayDrivenSinceTheLevelWasTyped() {
        val typedAt = 1_000_000L
        val now = typedAt + 6 * 60_000
        val typed = BatteryState(53.0, typedAt, DataOrigin.MANUAL, source = TelemetrySource.MANUAL)
        fun estimate(soc: Double, from: Long, until: Long? = null) = BatteryState(
            soc,
            now,
            DataOrigin.ESTIMATED,
            source = TelemetrySource.ESTIMATE,
            validUntilMs = until,
            uncertaintyPoints = 3.0,
            sourceAtMs = from,
        )
        val driven = estimate(48.0, typedAt)
        assertEquals(driven, ResumeLevel.sinceTyped(typed, driven, now))
        assertEquals("parked", typed, ResumeLevel.sinceTyped(typed, estimate(52.8, typedAt), now))
        assertEquals("from an older level", typed, ResumeLevel.sinceTyped(typed, estimate(40.0, typedAt - 1), now))
        assertEquals("lost", typed, ResumeLevel.sinceTyped(typed, estimate(48.0, typedAt, until = typedAt), now))
        assertEquals(typed, ResumeLevel.sinceTyped(typed, null, now))
        assertEquals(null, ResumeLevel.sinceTyped(null, driven, now))
        val measured = typed.copy(origin = DataOrigin.MEASURED, source = TelemetrySource.OBD2)
        assertEquals(measured, ResumeLevel.sinceTyped(measured, driven, now))
    }
}

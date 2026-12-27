package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.energy.EnergyFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A short last charge (Hesdin, 18/12): the driver chooses between going on directly (arrival under the reserve) and
 * keeping it, with the time and the level of each; a strict reserve always keeps it. Skipped by default: under 5
 * points within 5 km of arriving, under 3 further back. Up to 15 further back it is kept but can be skipped, and the
 * 10 % margin at a charger always holds. SYNTHETIC flat routes, e-208 2020 physics at 2 °C.
 */
class ReserveChoiceTest {
    private val profile = EnergyFixtures.E208
    private val estimator = EnergyFixtures.at(2.0)
    private val planner = EVRoutePlanner(profile, estimator)
    private val route = (1..17).map { RouteSegment(1.0, 70.0) }

    private fun charger(km: Double) = StationOnRoute(
        ChargingStation("action", "Action", 0.0, 0.0, 50.0, setOf(Connector.CCS), source = "t"),
        km,
        0.2,
    )

    private fun plan(start: Double, km: Double, prefs: PlannerPreferences = PlannerPreferences()) =
        planner.plan(route, start, listOf(charger(km)), prefs)

    private fun validate(start: Double, km: Double, prefs: PlannerPreferences) =
        RouteValidation.validate(route, start, profile, estimator, prefs) {
            planner.plan(route, start, listOf(charger(km)), it)
        }

    @Test
    fun bothOutcomesAreGivenWithTheirTimeAndLevel() {
        val direct = plan(START, 15.0)
        val choice = assertNotNull(direct.topUp).let { direct.topUp!! }
        assertFalse(choice.kept)
        assertTrue(direct.stops.isEmpty())
        assertEquals(2.0, choice.kmBeforeArrival, 1e-9)
        assertTrue("extra ${choice.extraS}", choice.extraS > PlannerPreferences().stopOverheadS)
        assertTrue(choice.arrivalWithPercent >= PlannerPreferences().arrivalMinSocPercent)
        assertTrue(choice.arrivalWithoutPercent < PlannerPreferences().arrivalMinSocPercent)
        assertEquals(direct.arrivalSocPercent, choice.arrivalWithoutPercent, 0.0)
    }

    @Test
    fun theDriverCanKeepTheTopUp() {
        val prefs = PlannerPreferences(keepLastTopUp = true)
        val kept = plan(START, 15.0, prefs)
        assertEquals(1, kept.stops.size)
        assertTrue(kept.topUp!!.kept)
        assertNull(kept.relaxedArrivalPercent)
        // The other outcome stays known, so the driver can go back to it.
        assertTrue(kept.topUp!!.arrivalWithoutPercent < kept.topUp!!.arrivalWithPercent)
        val v = validate(START, 15.0, prefs)
        assertEquals(EnergyStatus.WithinReserve, v.status)
        assertEquals(1, v.plan.stops.size)
    }

    @Test
    fun aStrictReserveAlwaysKeepsItWithoutAsking() {
        val strict = PlannerPreferences.of(ChargeChoicePrefs(strictReserve = true))
        val p = plan(START, 15.0, strict)
        assertEquals(1, p.stops.size)
        assertNull(p.topUp)
        assertEquals(EnergyStatus.WithinReserve, validate(START, 15.0, strict).status)
    }

    /** From 3 to 5 points, 5 km is the limit: at 5.0 km the charge is skipped, at 5.1 km it is kept by default. */
    @Test
    fun theFiveKilometreLimit() {
        val at = plan(LOWER, 12.0)
        assertEquals(5.0, at.topUp!!.kmBeforeArrival, 1e-9)
        assertNotNull(at.relaxedArrivalPercent)
        val beyond = plan(LOWER, 11.9)
        assertTrue(beyond.topUp!!.kept)
        assertEquals(1, beyond.stops.size)
        assertNull(beyond.relaxedArrivalPercent)
        val v = validate(LOWER, 11.9, PlannerPreferences())
        assertEquals(EnergyStatus.WithinReserve, v.status)
        assertEquals(1, v.plan.stops.size)
    }

    /** A few points taken long before arriving: explained by the reserve, the driver may go on without them. */
    @Test
    fun anEarlyTopUpCanBeSkipped() {
        val choice = plan(LOWER, 2.0).topUp!!
        assertTrue(choice.kept)
        assertEquals(15.0, choice.kmBeforeArrival, 1e-9)
        val skip = PlannerPreferences(keepLastTopUp = false)
        val v = validate(LOWER, 2.0, skip)
        assertTrue(v.plan.stops.isEmpty())
        assertFalse(v.plan.topUp!!.kept)
        assertEquals(choice.arrivalWithoutPercent, v.plan.arrivalSocPercent, 0.0)
        assertTrue("${v.status}", v.status is EnergyStatus.BelowReserve)
        assertNull(plan(LOWER, 2.0, PlannerPreferences.of(ChargeChoicePrefs(strictReserve = true))).topUp)
    }

    /** Nobody stops for a point or two, wherever the charger is; the driver may still ask for it, or be strict. */
    @Test
    fun aChargeOfAFewPointsIsNeverImposed() {
        val far = (1..60).map { RouteSegment(1.0, 70.0) }
        fun plan(start: Double, prefs: PlannerPreferences) = planner.plan(far, start, listOf(charger(45.0)), prefs)
        val (small, real) = (250..600).map { it / 10.0 }
            .map { it to plan(it, PlannerPreferences(keepLastTopUp = true)) }
            .filter { (_, p) -> p.topUp?.optional == true }
            .partition { (_, p) -> p.stops.single().let { it.departureSocPercent - it.arrivalSocPercent } < 3.0 }
        assertTrue(small.isNotEmpty() && real.isNotEmpty())
        for ((start, _) in small) {
            val usual = plan(start, PlannerPreferences())
            assertTrue("$start", usual.stops.isEmpty() && !usual.topUp!!.kept)
            assertTrue("$start: ${usual.arrivalSocPercent}", usual.arrivalSocPercent >= 10.0)
            assertEquals("$start", 1, plan(start, PlannerPreferences(strictArrivalReserve = true)).stops.size)
        }
        for ((start, _) in real) assertEquals("$start", 1, plan(start, PlannerPreferences()).stops.size)
    }

    /** Below the charger margin the same early stop is explained, never offered, whatever the driver said before. */
    @Test
    fun anEarlyStopThatIsNeededIsExplained() {
        val skip = PlannerPreferences(keepLastTopUp = false)
        var needed = 0
        for (tenth in 140..220) {
            val p = plan(tenth / 10.0, 2.0, skip)
            val choice = p.topUp ?: continue
            assertEquals("$tenth", choice.optional, p.stops.isEmpty())
            assertEquals("$tenth", choice.optional, !choice.kept)
            if (!choice.optional) {
                needed++
                assertTrue("$tenth: ${choice.arrivalWithoutPercent}", choice.arrivalWithoutPercent < 10.0)
            }
        }
        assertTrue(needed > 0)
    }

    /**
     * Over every start level, a skipped top-up always adds under 5 points and leaves at least the charger margin;
     * a larger need (5 points or more, or an arrival under the 10 % margin) keeps the stop, never offered as optional.
     */
    @Test
    fun theFivePointAndTenPercentLimits() {
        val prefs = PlannerPreferences()
        var offered = 0
        var kept = 0
        for (tenth in 100..220) {
            val start = tenth / 10.0
            val p = plan(start, 15.0)
            if (!p.feasible) continue
            val choice = p.topUp
            if (choice != null) {
                offered++
                val s = choice.stop
                assertTrue(
                    "$start: ${s.departureSocPercent - s.arrivalSocPercent}",
                    s.departureSocPercent - s.arrivalSocPercent < 5.0,
                )
                assertTrue(
                    "$start: ${choice.arrivalWithoutPercent}",
                    choice.arrivalWithoutPercent >= prefs.stationMinSocPercent - 1,
                )
            } else if (p.stops.isNotEmpty()) {
                kept++
            }
        }
        assertTrue("some levels offer the choice", offered > 0)
        assertTrue("some levels need the stop", kept > 0)
    }

    /** A driver's own reserve (20 %) is the one the choice and the verdict are about. */
    @Test
    fun aCustomReserveIsTheOneJudged() {
        val prefs = PlannerPreferences.of(ChargeChoicePrefs(arrivalReservePercent = 20.0))
        assertEquals(20.0, prefs.arrivalMinSocPercent, 0.0)
        assertEquals(10.0, prefs.stationMinSocPercent, 0.0)
        assertEquals(
            8.0,
            PlannerPreferences.of(ChargeChoicePrefs(arrivalReservePercent = 8.0)).stationMinSocPercent,
            0.0,
        )
        val start = (200..300).map { it / 10.0 }.first { plan(it, 15.0, prefs).topUp != null }
        val v = validate(start, 15.0, prefs)
        val below = v.status as EnergyStatus.BelowReserve
        assertEquals(20.0, below.reservePercent, 0.0)
        assertTrue(v.plan.topUp!!.arrivalWithPercent >= 20.0)
    }

    private companion object {
        const val START = 20.0

        /** Takes 3 to 5 points to keep the reserve, wherever the charger is. */
        const val LOWER = 18.0
    }
}

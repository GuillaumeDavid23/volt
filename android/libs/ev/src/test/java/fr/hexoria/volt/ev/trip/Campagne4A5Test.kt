package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.routing.TollInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Campaign 4 on b81e5a20, A5 Amiens 30 %: shown route 1 h 05, 61 km, one charge, 16 % on arrival. Second card
 * « Fastest, 1 h 02, 52 km, no charging stop, −3 min · −1 charge »; its own check gives 30 → 13.2 %, under the 15 %
 * reserve. Tapped twice: « No plan from 30.0 % », the 1 h 05 route back, nothing said.
 */
class Campagne4A5Test {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val estimator = EnergyConsumptionEstimator(profile)
    private val planner = EVRoutePlanner(profile, estimator)

    /** Route 1 of the log: the planner drops its last top-up and arrives at 13.2 % (log: socArrival=13.21). */
    private val route1 = (1..55).map { RouteSegment(1.0, 80.0) }

    private val izivia = StationOnRoute(
        ChargingStation("izivia", "Izivia", 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t"),
        32.0,
        0.3,
    )

    private fun validate(stations: List<StationOnRoute>, prefs: PlannerPreferences = PlannerPreferences()) =
        RouteValidation.validate(route1, 30.0, profile, estimator, prefs) {
            planner.plan(route1, 30.0, stations, it)
        }

    @Test
    fun theLogFiguresAreReproduced() {
        // The campaign's planner dropped the last top-up here, far from the destination; since D5 it keeps the charge
        // the destination reserve needs, as the route check below asks.
        val plan = planner.plan(route1, 30.0, listOf(izivia))
        assertTrue(plan.feasible && plan.stops.size == 1)
        val check = PlanCheck.run(route1, emptyList(), emptyList(), 30.0, profile, estimator)
        assertEquals(13.2, check.arrivalSocPercent, 0.3)
        assertTrue(check.feasible)
        assertFalse(check.comfortable)
    }

    /** With a charger on the way, the card shows the plan that keeps the reserve: one charge, never « no stop ». */
    @Test
    fun theCardPlansTheChargeTheReserveNeeds() {
        val v = validate(listOf(izivia))
        assertEquals(EnergyStatus.WithinReserve, v.status)
        assertEquals(1, v.plan.stops.size)
        assertTrue(v.check!!.arrivalSocPercent >= PlannerPreferences().arrivalMinSocPercent)
    }

    /** Without any usable charger, the card says « arrival 13 %, under your 15 % reserve », not « no stop ». */
    @Test
    fun withoutAChargerTheCardSaysItArrivesUnderTheReserve() {
        val v = validate(emptyList())
        val below = v.status as EnergyStatus.BelowReserve
        assertEquals(13.2, below.arrivalPercent, 0.3)
        assertEquals(15.0, below.reservePercent, 1e-9)
        assertFalse(below.atCharger)
        assertTrue(v.plan.stops.isEmpty())
    }

    /** The reserve is the configured one, never a hard-coded 15 %. */
    @Test
    fun theReserveIsTheConfiguredOne() {
        val v = validate(emptyList(), PlannerPreferences(arrivalMinSocPercent = 12.0))
        assertEquals(EnergyStatus.WithinReserve, v.status)
        val strict = validate(emptyList(), PlannerPreferences(arrivalMinSocPercent = 20.0))
        assertEquals(20.0, (strict.status as EnergyStatus.BelowReserve).reservePercent, 1e-9)
    }

    @Test
    fun aRouteUnderTheHardFloorIsUnreachable() {
        val long = (1..90).map { RouteSegment(1.0, 110.0) }
        val v = RouteValidation.validate(long, 30.0, profile, estimator, PlannerPreferences()) {
            planner.plan(long, 30.0, emptyList(), it)
        }
        assertEquals(EnergyStatus.Unreachable, v.status)
    }

    private fun option(variant: Int, driveS: Double, stops: Int, energy: EnergyStatus, checked: Boolean) = TripOption(
        TripOptionId(1, variant),
        active = checked,
        driveS = driveS,
        distanceKm = if (variant == 0) 61.0 else 52.0,
        stops = List(stops) {
            TripStop(fr.hexoria.volt.ev.ChargeStop(izivia, 20.0, 29.0, 9 * 60.0), 1800.0)
        },
        arrivalSocPercent = 16.0,
        feasible = true,
        energyCost = Money.of(2.0, Provenance.ESTIMATED),
        toll = TollInfo.None,
        checked = checked,
        energy = energy,
    )

    /** The log's two cards: the one under the reserve is never « Fastest », compared, nor switched to. */
    @Test
    fun aRouteUnderTheReserveIsNeitherFastestNorASaving() {
        val shown = option(0, 56 * 60.0, 1, EnergyStatus.WithinReserve, checked = true)
        val under = option(1, 62 * 60.0, 0, EnergyStatus.BelowReserve(13.2, 15.0, false), checked = false)
        val options = TripOptions().apply {
            reset(1)
            offer(listOf(shown.copy(checked = false), under))
            settle(shown)
        }
        assertNull(options.preferred())
        assertTrue(options.comparisons().isEmpty())
        val cards = TripSheet.cards(options.active!!, options.all)
        val card = cards.first { it.option.variant == 1 }
        assertNull(card.tag)
        assertNull(card.vsShown)
        // The same route keeping the reserve would have been the faster one: tags read validated routes only.
        val kept = under.copy(energy = EnergyStatus.WithinReserve)
        val tagged = TripSheet.cards(shown, listOf(shown, kept)).first { it.option.variant == 1 }
        assertEquals(TripSheet.Tag.FASTEST, tagged.tag)
    }

    /** The checked shown route carries its verdict too: 16 % against 15 % keeps it. */
    @Test
    fun theShownRouteVerdictReadsItsCheck() {
        val plan = planner.plan(route1, 30.0, listOf(izivia), PlannerPreferences().raisedBy(1.8))
        val check = PlanCheck.run(
            route1,
            plan.stops.map { it.stationOnRoute.routeKm },
            plan.stops,
            30.0,
            profile,
            estimator,
        )
        val o = TripOption.checked(TripOptionId(1, 1), check, 3700.0, 55.0, Money.ZERO, TollInfo.None)
        assertEquals(EnergyStatus.WithinReserve, o.energy)
        val noCharge = PlanCheck.run(route1, emptyList(), emptyList(), 30.0, profile, estimator)
        val tight = TripOption.checked(TripOptionId(1, 1), noCharge, 3700.0, 55.0, Money.ZERO, TollInfo.None)
        assertTrue(tight.energy is EnergyStatus.BelowReserve)
        assertFalse(tight.comparable)
    }

    /** Tapping a card always ends in a told outcome: the route kept, or why not. */
    @Test
    fun aChosenRouteThatCannotBeValidatedIsToldNotKept() {
        val choice = RouteChoice()
        val card = option(1, 62 * 60.0, 1, EnergyStatus.WithinReserve, checked = false)
        choice.chose(card, "amiens", generation = 4)
        // Results of the request on screen when the card was tapped say nothing about the choice.
        assertNull(choice.judge(PrepState.Ready(4, null, null), 59.0, "amiens"))
        assertNull(choice.judge(PrepState.Planning(5, true), 52.0, "amiens"))
        // Log: route 1 planned again, detour too long, check short, then « No plan from 30.0 % ».
        val outcome = choice.judge(PrepState.Unreachable(6, PrepState.Reason.NO_FEASIBLE_PLAN), 52.0, "amiens")
        assertEquals(RouteChoice.Outcome.NotKept(1, 52.0, RouteChoice.Reason.NO_PLAN), outcome)
        // Judged once: the route 0 rebuilt afterwards is not judged again.
        assertNull(choice.judge(PrepState.Ready(7, null, null), 59.0, "amiens"))
    }

    @Test
    fun aChosenRouteReadyIsKeptAndAnotherRouteIsSaid() {
        val choice = RouteChoice()
        val card = option(1, 62 * 60.0, 1, EnergyStatus.WithinReserve, checked = false)
        choice.chose(card, "amiens", 4)
        assertEquals(RouteChoice.Outcome.Kept, choice.judge(PrepState.Ready(5, null, null), 52.2, "amiens"))
        choice.chose(card, "amiens", 5)
        assertEquals(
            RouteChoice.Outcome.NotKept(1, 52.0, RouteChoice.Reason.OTHER_ROUTE),
            choice.judge(PrepState.Ready(6, null, null), 59.0, "amiens"),
        )
        // A missing charger list is not a verdict on the route; another destination forgets the choice.
        choice.chose(card, "amiens", 6)
        assertNull(choice.judge(PrepState.Unreachable(7, PrepState.Reason.STATIONS_ERROR), 52.0, "amiens"))
        assertNull(choice.judge(PrepState.Ready(8, null, null), 52.0, "royan"))
        assertNull(choice.pending)
    }

    /** Its card counts the way to the charger (185 km), its roads do not (181 km): the same route all along. */
    @Test
    fun aRouteTakenAgainWithItsChargingStopIsKept() {
        val choice = RouteChoice()
        val card = option(0, 156 * 60.0, 1, EnergyStatus.WithinReserve, checked = true)
        choice.chose(card, "le-havre", 4, roadsKm = card.distanceKm - 4.6)
        val outcome = choice.judge(PrepState.Ready(5, null, null), card.distanceKm - 4.6, "le-havre")
        assertEquals(RouteChoice.Outcome.Kept, outcome)
    }

    /** A route not kept says so on its card and is never switched to automatically, until it is built fine. */
    @Test
    fun aRouteNotKeptStaysSaidInItsContext() {
        val shown = option(0, 56 * 60.0, 1, EnergyStatus.WithinReserve, checked = true)
        val other = option(1, 50 * 60.0, 0, EnergyStatus.WithinReserve, checked = false)
        val options = TripOptions().apply {
            reset(1, "ctx")
            offer(listOf(shown.copy(checked = false), other))
            settle(shown)
        }
        assertEquals(1, options.preferred()?.variant)
        options.notKept(1)
        assertNull(options.preferred())
        // A later estimate of the same context keeps the verdict.
        options.reset(2, "ctx")
        options.offer(listOf(shown.copy(id = TripOptionId(2, 0), checked = false), other.copy(id = TripOptionId(2, 1))))
        assertEquals(EnergyStatus.NotKept, options.all.first { it.variant == 1 }.energy)
    }

    /** The shared margin raise is the one the shown route used (TripPreparation.retryOrFinish). */
    @Test
    fun theRaiseRuleIsShared() {
        val raised = PlannerPreferences().raisedBy(1.8)
        assertEquals(15.0 + 2.8, raised.arrivalMinSocPercent, 1e-9)
        assertEquals(10.0 + 2.8, raised.stationMinSocPercent, 1e-9)
        assertEquals(2.8, raised.marginRaisePercent, 1e-9)
        val p = TripPreparation()
        val g = p.request(
            TripKey("s", "f", emptyList(), null, 46.3, 30, null, "car", 0, PlannerPreferences(), null),
        )
        p.routeBuilt(g, BatteryInput.Use(30.0, fr.hexoria.volt.ev.DataOrigin.MANUAL), reachesAlone = true)
        p.planned(g, ChargePlan(true, emptyList(), 13.0, 3700.0, 0.0))
        val check = PlanCheck.run(route1, emptyList(), emptyList(), 30.0, profile, estimator)
        assertTrue(p.settledWithoutStops(g, check, sameRoute = true))
        assertEquals(PlannerPreferences().raisedFor(check), p.prefs)
        // D3: a short arrival raises the destination reserve only, never the charger margins.
        assertEquals(PlannerPreferences().stationMinSocPercent, p.prefs.stationMinSocPercent, 1e-9)
        assertTrue(p.prefs.arrivalMinSocPercent > PlannerPreferences().arrivalMinSocPercent)
    }

    @Test
    fun aShortChargerLegRaisesTheChargerMarginOnlyAndNeverPastTheCeiling() {
        val short =
            PlanCheckResult(emptyList(), true, false, 3.0, Shortfalls(stopPercent = 3.0, stopNeedPercent = 12.0))
        val raised = PlannerPreferences().raisedFor(short)
        assertEquals(12.0 + 4.0, raised.stationMinSocPercent, 1e-9)
        assertEquals(15.0, raised.arrivalMinSocPercent, 1e-9)
        assertEquals(0.0, raised.marginRaisePercent, 1e-9)
        val huge =
            PlanCheckResult(
                emptyList(),
                true,
                false,
                40.0,
                Shortfalls(arrivalPercent = 40.0, arrivalNeedPercent = 15.0),
            )
        assertEquals(
            PlannerPreferences.MAX_RAISED_MARGIN_PERCENT,
            PlannerPreferences().raisedFor(huge).arrivalMinSocPercent,
            1e-9,
        )
    }
}

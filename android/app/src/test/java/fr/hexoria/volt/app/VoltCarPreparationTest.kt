package fr.hexoria.volt.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.trip.EnergyStatus
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.RouteWay
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptionId
import fr.hexoria.volt.ev.trip.TripOptions
import fr.hexoria.volt.ev.trip.TripSheet
import fr.hexoria.volt.ev.trip.TripStop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the car says of the preparation: work in progress never looks ready, and a doubt is always told. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr")
class VoltCarPreparationTest {
    private fun state(state: PrepState, canStart: Boolean, full: Boolean = false) =
        VoltCarPreparationSource.state(ApplicationProvider.getApplicationContext(), state, canStart, full)

    private val direct = ChargePlan(true, emptyList(), 40.0, 3600.0, 0.0)

    @Test
    fun workInProgressIsOneAndTheSameStateForTheCar() {
        val states = listOf(
            PrepState.Routing(1),
            PrepState.WaitingForStations(2),
            PrepState.Planning(3, chargingNeeded = true),
            PrepState.Finalizing(4, direct),
        ).map { state(it, canStart = false) }
        assertEquals(1, states.toSet().size)
        assertFalse(states.first().canStart())
        assertEquals("Vérification de l'autonomie et des recharges…", states.first().text())
    }

    @Test
    fun aTripClosedOnThePhoneIsToldToTheCar() {
        val source = VoltCarPreparationSource(ApplicationProvider.getApplicationContext())
        var told = 0
        val listener = Runnable { told++ }
        source.addListener(listener)
        VoltCarPreparationSource.onClosedOnPhone()
        source.removeListener(listener)
        VoltCarPreparationSource.onClosedOnPhone()
        assertEquals(1, told)
    }

    @Test
    fun anUnknownLevelIsAsked() {
        val asked = state(PrepState.NeedsBattery(2, null), canStart = false)
        assertTrue(asked.asksLevel())
        assertFalse(asked.canStart())
    }

    @Test
    fun aReadyTripCarriesItsGeneration() {
        val ready = state(PrepState.Ready(7, direct, null), canStart = true)
        assertEquals(7, ready.generation())
        assertFalse(ready.warning())
        assertEquals("Aucune recharge nécessaire · arrivée ≈ 40 %", ready.text())
        assertEquals(
            "Aucune recharge nécessaire · arrivée ≈ 40 % · ⚠ marges serrées · batterie supposée pleine",
            state(PrepState.Ready(7, direct.copy(lowFirstLeg = true), null), canStart = true, full = true).text(),
        )
    }

    @Test
    fun aRouteEndingBesideTheDestinationIsToldLast() {
        val end = "Arrivée au plus près, à 180 m : rue fermée en ce moment."
        val ready = state(PrepState.Ready(7, direct, null), canStart = true)
        val told = VoltCarPreparationSource.withArrival(ready, end)
        assertEquals("Aucune recharge nécessaire · arrivée ≈ 40 % · $end", told.text())
        assertEquals(7, told.generation())
        assertTrue(told.canStart())
        // Without a battery to follow there is nothing else to say.
        assertEquals(end, VoltCarPreparationSource.withArrival(state(PrepState.Idle, canStart = true), end).text())
        // Work in progress stays one state; and no such end, no change.
        val busy = state(PrepState.Routing(1), canStart = false)
        assertEquals(busy, VoltCarPreparationSource.withArrival(busy, end))
        assertEquals(ready, VoltCarPreparationSource.withArrival(ready, null))
    }

    @Test
    fun chargersUnknownAbroadComeFirst() {
        val unknown = "⚠ Bornes inconnues hors de France (60 km)"
        val ready = state(PrepState.Ready(7, direct, null), canStart = true)
        val told = VoltCarPreparationSource.withUnknown(ready, unknown)
        assertEquals("$unknown · Aucune recharge nécessaire · arrivée ≈ 40 %", told.text())
        assertTrue(told.canStart())
        assertEquals(ready, VoltCarPreparationSource.withUnknown(ready, null))
        val out = state(PrepState.Unreachable(3, PrepState.Reason.entries.first()), canStart = true)
        assertTrue(VoltCarPreparationSource.withUnknown(out, unknown).warning())
    }

    @Test
    fun aTripOutOfRangeOrUncheckedIsAWarning() {
        PrepState.Reason.entries.forEach {
            val state = state(PrepState.Unreachable(3, it), canStart = true)
            assertTrue(state.warning())
            assertTrue(state.text()!!.startsWith("⚠"))
        }
    }

    @Test
    fun aCarWithoutABatteryHasNothingToCheck() {
        val idle = state(PrepState.Idle, canStart = true)
        assertTrue(idle.canStart())
        assertNull(idle.text())
    }

    @Test
    fun aRouteThatCouldNotBeKeptIsToldFirst() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val text = VoltCarPreparationSource
            .state(context, PrepState.Ready(7, direct, null), canStart = true, assumedFull = false, notKept = true)
            .text()!!
        assertTrue(text, text.startsWith("⚠ itinéraire choisi non retenu · "))
    }

    private fun option(variant: Int, minutes: Int, toll: TollInfo, energy: EnergyStatus = EnergyStatus.WithinReserve) =
        TripOption(
            TripOptionId(5, variant),
            active = variant == 0,
            driveS = minutes * 60.0,
            distanceKm = 61.0,
            stops = if (variant == 0) listOf(charge()) else emptyList(),
            arrivalSocPercent = 18.4,
            feasible = true,
            energyCost = Money.of(3.2, Provenance.ESTIMATED),
            toll = toll,
            checked = variant == 0,
            energy = energy,
        )

    private fun charge(): TripStop {
        val station = ChargingStation("a", "Station Alpha", 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t")
        return TripStop(ChargeStop(StationOnRoute(station, 32.0, 0.0), 14.0, 62.0, 1080.0), 0.0)
    }

    @Test
    fun theCarReadsTheRoutesAndChargesOfThePhone() {
        val options = TripOptions().apply {
            reset(5)
            val low = EnergyStatus.BelowReserve(6.0, 10.0, atCharger = false)
            offer(listOf(option(0, 46, TollInfo.Tolled(20.0)), option(1, 80, TollInfo.None, low)))
        }
        val ways = listOf(RouteWay(listOf("A 16"), null), RouteWay(listOf("D 929"), null))
        val sheet = TripSheet.of(options, null, emptyList(), ways)!!
        val trip = VoltCarPreparationSource.trip(ApplicationProvider.getApplicationContext(), sheet)
        val (shown, other) = trip.routes()
        assertEquals(5, shown.generation())
        assertTrue(shown.shown())
        // The charging time is in the duration: 46 min of road and 18 min of charge.
        assertEquals("1 h 04 · 61 km", plain(shown.title()))
        assertEquals("Par A 16 · avec péage · ≈ 3,20 €", plain(shown.road()))
        assertEquals("1 recharge · arrivée ≈ 18 %", plain(shown.energy()!!))
        assertFalse(shown.warning())
        assertTrue(other.warning())
        assertEquals("⚠ arrivée 6 %, sous votre réserve de 10 %", plain(other.energy()!!))
        assertEquals("Station Alpha", trip.stops().single().name())
        assertEquals("32 km · 14 → 62 % · 18 min", plain(trip.stops().single().detail()))
    }

    @Test
    fun aPetrolCarComparesTimeTollAndFuel() {
        val variants = RouteVariant.fromFlat(
            doubleArrayOf(1.0, 61_000.0, 3600.0, 20_000.0, 40_000.0, 0.0, 58_000.0, 4800.0, 0.0, 0.0),
        )
        val context = ApplicationProvider.getApplicationContext<Context>()
        val routes = VoltCarPreparationSource
            .plainRoutes(context, variants) { if (it == 0) Money.of(8.1, Provenance.ESTIMATED) else null }
        assertEquals(listOf("avec péage · ≈ 8,10 €", "sans péage"), routes.map { plain(it.road()) })
        assertEquals(listOf(true, false), routes.map { it.shown() })
        assertTrue(routes.all { it.energy() == null })
        assertTrue(VoltCarPreparationSource.plainRoutes(context, variants.take(1)) { null }.isEmpty())
    }

    private fun plain(text: String) = text.replace('\u00A0', ' ').replace('\u202F', ' ')
}

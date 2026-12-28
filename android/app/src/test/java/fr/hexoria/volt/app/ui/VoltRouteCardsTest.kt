package fr.hexoria.volt.app.ui

import android.app.Application
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.app.maps.VoltNoMap
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.toll.TollEstimate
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Campaign 4, A5 Amiens 30 %: the second card said « Le plus rapide · sans recharge · −3 min · −1 recharge » for a
 * route arriving at 13 % under the 15 % reserve, and a tap on it did nothing visible. The card now carries its
 * energy verdict, and a tap always does something.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "fr-rFR-w412dp-h915dp-xxhdpi")
class VoltRouteCardsTest {
    private val gen = 7
    private val izivia = StationOnRoute(
        ChargingStation("izivia", "IZIVIA FAST McDonald's", 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t"),
        32.0,
        0.3,
    )

    @Suppress("LongParameterList")
    private fun option(variant: Int, driveS: Double, km: Double, stops: Int, energy: EnergyStatus, checked: Boolean) =
        TripOption(
            TripOptionId(gen, variant),
            active = checked,
            driveS = driveS,
            distanceKm = km,
            stops = List(stops) { TripStop(ChargeStop(izivia, 20.0, 29.0, 9 * 60.0), 1800.0) },
            arrivalSocPercent = 16.0,
            feasible = true,
            energyCost = Money.of(2.0, Provenance.ESTIMATED),
            toll = TollInfo.None,
            checked = checked,
            energy = energy,
        )

    private val shown = option(0, 56 * 60.0, 61.0, 1, EnergyStatus.WithinReserve, checked = true)

    private fun input(other: TripOption, state: PrepState = PrepState.Ready(gen, null, null)): VoltTripSheetView.Input {
        val options = TripOptions().apply {
            reset(gen)
            offer(listOf(shown.copy(checked = false), other))
            settle(shown)
        }
        return VoltTripSheetView.Input(
            state = state,
            sheet = TripSheet.of(options, 30.0, emptyList()),
            routerDriveS = 3900,
            routerKm = 61.0,
            destination = "Amiens",
            nowMs = 0,
        )
    }

    private fun panel(input: VoltTripSheetView.Input, actions: VoltTripSheetView.Actions): View {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }
            .setup().get()
        val p = VoltPlanningPanel.inflate(a)
        VoltTripSheetView.bind(p, p, input, actions)
        return p
    }

    private fun View.text(id: Int) = findViewById<TextView>(id).text.toString().replace(Regex("[\u00A0\u202F]"), " ")

    private fun View.card(i: Int) = findViewById<LinearLayout>(R.id.volt_trip_alternatives).getChildAt(i)

    @Test
    fun aPlanWithoutARouteSaysSoAndOffersToTryAgain() {
        val points = VoltNoMap.routePoints
        VoltNoMap.routePoints = { emptyArray() }
        try {
            val p = panel(input(shown), object : VoltTripSheetView.Actions {})
            VoltTripPanel.bindFailed(p)
            assertEquals("Itinéraire introuvable", p.text(R.id.volt_trip_total))
            assertEquals(View.GONE, p.findViewById<View>(R.id.volt_trip_status).visibility)
            val again = p.findViewById<View>(R.id.volt_trip_first_charger)
            assertEquals(View.VISIBLE, again.visibility)
            assertEquals("Réessayer", p.text(R.id.volt_trip_first_charger))
            assertTrue(again.hasOnClickListeners())
        } finally {
            VoltNoMap.routePoints = points
        }
    }

    @Test
    fun aRouteUnderTheReserveSaysSoAndTheTapReachesTheChoice() {
        var chosen: TripOption? = null
        val actions = object : VoltTripSheetView.Actions {
            override fun chooseRoute(option: TripOption) {
                chosen = option
            }
        }
        val under = option(1, 62 * 60.0, 52.0, 0, EnergyStatus.BelowReserve(13.2, 15.0, false), checked = false)
        val p = panel(input(under), actions)
        val card = p.card(1)
        // An estimate says so where its charges are; energy, distance and toll follow on the same line.
        assertEquals(
            "sans recharge (estimation) · environ 2,00 € · 52 km · sans péage",
            card.text(R.id.volt_trip_alt_text),
        )
        assertEquals("arrivée 13 %, sous votre réserve de 15 %", card.text(R.id.volt_prep_alt_verdict))
        // Neither « Le plus rapide » nor a saving against the shown route.
        assertEquals("Autre itinéraire", card.text(R.id.volt_trip_alt_tag))
        assertFalse(card.findViewById<View>(R.id.volt_trip_alt_compare).visibility == View.VISIBLE)
        card.performClick()
        assertEquals(1, chosen?.variant)
        // The panel then explains before anything changes, with the configured reserve.
        val why = VoltTripPanel.choiceWarning(p.context, chosen!!.energy)
        assertNotNull(why)
        assertTrue(
            why!!,
            why.startsWith("Sur cette route, vous arriveriez avec environ 13 %, sous votre réserve de 15 %."),
        )
        assertNull(VoltTripPanel.choiceWarning(p.context, EnergyStatus.WithinReserve))
    }

    /** Three proposals: why each one is there, which way it goes and what it changes, read at a glance. */
    @Test
    fun eachProposalSaysWhyItIsThere() {
        val other = option(1, 61 * 60.0, 63.0, 1, EnergyStatus.WithinReserve, checked = false)
        val toll = option(2, 44 * 60.0, 74.0, 1, EnergyStatus.WithinReserve, checked = false)
            .copy(toll = TollInfo.Tolled(40.0))
        val options = TripOptions().apply {
            reset(gen)
            offer(listOf(shown.copy(checked = false), other, toll))
            settle(shown)
        }
        val ways = listOf(
            RouteWay(listOf("D 1001"), 0.0),
            RouteWay(listOf("N 25", "D 929"), 0.0),
            RouteWay(listOf("A 16"), 60.0),
        )
        val sheet = TripSheet.of(options, 30.0, emptyList(), ways)
        val p = panel(input(shown).copy(sheet = sheet), object : VoltTripSheetView.Actions {})
        val cards = (0..2).map { p.card(it) }
        assertEquals(
            listOf("Le plus rapide sans péage", "Sans péage", "Le plus rapide"),
            cards.map { it.text(R.id.volt_trip_alt_tag) },
        )
        assertEquals(
            listOf(
                "Par D 1001 · sans autoroute",
                "Par N 25 et D 929 · sans autoroute",
                "Par A 16 · surtout par autoroute",
            ),
            cards.map {
                it.findViewById<View>(R.id.volt_trip_alt_way).contentDescription.toString().replace('\u00A0', ' ')
            },
        )
        fun pills(card: View) = card.findViewById<android.view.ViewGroup>(R.id.volt_trip_alt_delta).let { g ->
            (0 until g.childCount).map { (g.getChildAt(it) as TextView).text.toString().replace('\u00A0', ' ') }
        }
        assertEquals(listOf("+5 min"), pills(cards[1]))
        assertEquals(listOf("−12 min", "avec péage", "+13 km"), pills(cards[2]))
    }

    @Test
    fun theTollItsTotalAndWhatItBringsAreSaid() {
        val toll = option(0, 44 * 60.0, 74.0, 0, EnergyStatus.WithinReserve, checked = true)
            .copy(toll = TollInfo.Tolled(40.0), tollPrice = TollEstimate.Priced(9.5, listOf("grille")))
        val free = option(1, 63 * 60.0, 61.0, 0, EnergyStatus.WithinReserve, checked = false)
        fun texts(tolled: TripOption): List<String> {
            val sheet = TripSheet(tolled, TripSheet.cards(tolled, listOf(tolled, free)), emptyList())
            val p = panel(input(shown).copy(sheet = sheet), object : VoltTripSheetView.Actions {})
            return (0..1).map { p.card(it).text(R.id.volt_trip_alt_text) }
        }
        assertEquals(
            listOf(
                "sans recharge · environ 2,00 € · 74 km · péage 9,50 € · total d’environ 11,50 €\n" +
                    "19 min gagnées pour 9,50 € de plus, soit 0,50 € par minute",
                "sans recharge (estimation) · environ 2,00 € · 61 km · sans péage\n" +
                    "9,50 € économisés pour 19 min de plus",
            ),
            texts(toll),
        )
        // Never 0 €: an unknown toll is said, without any total nor trade, and the energy is named.
        assertEquals(
            "sans recharge · environ 2,00 € d'énergie · 74 km · péage, prix inconnu",
            texts(toll.copy(tollPrice = TollEstimate.Unknown("x"))).first(),
        )
    }

    @Test
    fun anotherRouteIsAnEstimateAndANotKeptRouteIsSaid() {
        val estimate = option(1, 50 * 60.0, 52.0, 1, EnergyStatus.WithinReserve, checked = false)
        val ctx = panel(input(estimate), object : VoltTripSheetView.Actions {}).context
        assertEquals("1 recharge (estimation)", VoltRouteCards.cardEnergy(ctx, estimate))
        assertEquals("1 recharge", VoltRouteCards.cardEnergy(ctx, shown))
        val notKept = estimate.copy(energy = EnergyStatus.NotKept)
        assertEquals("non validée une fois calculée", VoltRouteCards.cardEnergy(ctx, notKept))
        assertNotNull(VoltTripPanel.choiceWarning(ctx, EnergyStatus.NotKept))
    }

    /** While the charger list loads, nothing in the sheet looks energy-checked: no arrival, no charges, no cards. */
    @Test
    fun whileTheChargerListLoadsNothingLooksValidated() {
        val p = panel(
            input(option(1, 50 * 60.0, 52.0, 0, EnergyStatus.WithinReserve, false), PrepState.WaitingForStations(gen)),
            object : VoltTripSheetView.Actions {},
        )
        assertFalse(p.findViewById<View>(R.id.volt_prep_first).visibility == View.VISIBLE)
        assertFalse(p.findViewById<View>(R.id.volt_trip_energy).visibility == View.VISIBLE)
        assertFalse(p.findViewById<View>(R.id.volt_trip_details).visibility == View.VISIBLE)
    }
}

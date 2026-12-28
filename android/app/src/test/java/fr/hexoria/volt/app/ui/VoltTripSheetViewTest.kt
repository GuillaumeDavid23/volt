package fr.hexoria.volt.app.ui

import android.app.Application
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.ev.trip.TripOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The preparation sheet shows exactly the figures of the shown TripOption (Alpha 4: one source for every line). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "fr-rFR-w412dp-h915dp-xxhdpi")
class VoltTripSheetViewTest {
    private fun panel(
        input: VoltTripSheetView.Input,
        actions: VoltTripSheetView.Actions = object :
            VoltTripSheetView.Actions {},
    ): View {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }
            .setup().get()
        val p = VoltPlanningPanel.inflate(a)
        VoltTripSheetView.bind(p, p, input, actions)
        return p
    }

    /** Visible text with no-break and narrow spaces as plain spaces (locale data differs between JDKs). */
    private fun View.text(id: Int) = findViewById<TextView>(id).text.toString().replace(Regex("[\u00A0\u202F]"), " ")

    private fun View.pills(): List<String> = findViewById<android.view.ViewGroup>(R.id.volt_trip_alt_delta).let { g ->
        (0 until g.childCount).map { (g.getChildAt(it) as TextView).text.toString().replace('\u00A0', ' ') }
    }

    private fun View.timeline(): List<View> =
        findViewById<LinearLayout>(R.id.volt_trip_timeline).let { l -> (0 until l.childCount).map(l::getChildAt) }

    @Test
    fun royanSummaryReadsTheTripOption() {
        val p = panel(VoltTripSamples.royanInput())
        val o: TripOption = VoltTripSamples.royan
        val ctx = p.context
        // 7 h 25 of driving + 2 h 17 of charging.
        assertEquals("9 h 42  681 km · arr. 02:25", p.text(R.id.volt_trip_total))
        assertEquals("9 h 42", VoltTripSheetView.duration(ctx, o.totalS).replace('\u00A0', ' '))
        assertEquals("environ 38,40 € d'énergie consommée · péage, prix inconnu", p.text(R.id.volt_trip_energy))
        assertTrue(p.text(R.id.volt_trip_prices).startsWith("Énergie consommée : "))
        assertEquals("Vers Royan", p.text(R.id.volt_trip_destination))
        // The folded panel: the charges and their time, then the strip with the level at arrival.
        assertEquals("3 recharges · 2 h 17 de charge", p.text(R.id.volt_trip_arrival))
        assertEquals("15 %\narrivée", p.text(R.id.volt_prep_strip_end))
        assertEquals("Première recharge · 18:53", p.text(R.id.volt_prep_first_when))
        assertEquals(View.GONE, p.findViewById<View>(R.id.volt_prep_direct).visibility)
    }

    /** Guillaume, 27/12: the same things were said twice. */
    @Test
    fun aTripWithOneChargeSaysEachThingOnce() {
        val p = panel(VoltTripSamples.oneChargeInput())
        assertEquals("1 recharge · 21 min de charge", p.text(R.id.volt_trip_arrival))
        assertEquals("41 %\ndépart", p.text(R.id.volt_prep_strip_start))
        assertEquals("16 %\narrivée", p.text(R.id.volt_prep_strip_end))
        assertEquals("Recharge · 17:45", p.text(R.id.volt_prep_first_when))
        assertEquals("16 → 56 %", p.text(R.id.volt_prep_first_range))
        // That there is no other route is in the details, not in the essentials.
        assertEquals(View.GONE, p.findViewById<View>(R.id.volt_trip_compare).visibility)
        assertEquals(View.VISIBLE, p.findViewById<View>(R.id.volt_trip_alone).visibility)
        val searching = VoltTripSamples.oneChargeInput().copy(alone = R.string.volt_drive_routes_searching)
        val q = panel(searching)
        assertEquals(View.VISIBLE, q.findViewById<View>(R.id.volt_trip_compare).visibility)
        assertEquals(View.GONE, q.findViewById<View>(R.id.volt_trip_alone).visibility)
    }

    /** Eating while charging: one stop, one time, and nothing said open that is not known to be. */
    @Test
    fun aMealIsShownAtItsCharge() {
        val ctx = Robolectric.buildActivity(AppCompatActivity::class.java).get()
        val p = panel(VoltTripSamples.mealInput(ctx))
        val lines = p.timeline().map { it.text(R.id.volt_trip_stop_line2) }
        assertTrue(lines[1], lines[1].startsWith("Repas et recharge 1 h 05"))
        assertTrue(lines[1], "Le Relais du Marais, à environ 120 m (horaires inconnus)" in lines[1])
        assertTrue(lines[2], lines[2].startsWith("Recharge 52 min"))
        // Twenty more minutes than the charge alone, once.
        assertEquals("3 recharges · 2 h 37 d’arrêt", p.text(R.id.volt_trip_arrival))
    }

    /** The guidance says « 1,5 km »: the preparation of the same trip must not round it to « 2 km ». */
    @Test
    fun aShortTripIsNotRoundedToWholeKilometres() {
        val p = panel(VoltTripSamples.searchingInput().copy(routerDriveS = 240, routerKm = 1.5))
        assertTrue(p.text(R.id.volt_trip_total), "1,5 km" in p.text(R.id.volt_trip_total))
    }

    @Test
    fun routeCardsShowEachOptionTotalAndItsTradeOff() {
        val p = panel(VoltTripSamples.royanInput(routes = 3))
        val list = p.findViewById<LinearLayout>(R.id.volt_trip_alternatives)
        assertEquals(3, list.childCount)
        val titles = (0 until 3).map { list.getChildAt(it).text(R.id.volt_trip_alt_title) }
        assertEquals(listOf("9 h 42", "10 h 06", "10 h 19"), titles)
        assertTrue(list.getChildAt(0).isSelected)
        assertEquals("Le plus rapide", list.getChildAt(0).text(R.id.volt_trip_alt_tag))
        assertEquals("Sans péage", list.getChildAt(1).text(R.id.volt_trip_alt_tag))
        // B against the shown A: one pill per difference, its own figures below.
        assertEquals("Par rapport à A", list.getChildAt(1).text(R.id.volt_trip_alt_vs))
        assertEquals(
            // 17 km out of 681 and 2 points at the arrival are no reason to choose: its own figures say them below.
            // The toll of A has no price yet: no difference in euros, which would count that toll as free.
            listOf("+24 min", "1 recharge de plus"),
            list.getChildAt(1).pills(),
        )
        assertEquals("arr. 02:49 · 17 % à l'arrivée", list.getChildAt(1).text(R.id.volt_trip_alt_arrival))
        assertFalse(list.getChildAt(0).findViewById<View>(R.id.volt_trip_alt_compare).visibility == View.VISIBLE)
    }

    @Test
    fun oneTimelineWithReadableNamesAndPlannedLevels() {
        val steps = panel(VoltTripSamples.royanInput()).timeline()
        assertEquals(5, steps.size)
        assertEquals("Départ · 62 %", steps[0].text(R.id.volt_trip_stop_name))
        assertEquals("Ionity Aire de Poitiers Sud", steps[1].text(R.id.volt_trip_stop_name))
        assertEquals("180 km · arr. 18:53 · 14 % → 72 %", steps[1].text(R.id.volt_trip_stop_line1))
        assertTrue(steps[1].text(R.id.volt_trip_stop_line2).startsWith("Recharge 45 min"))
        assertEquals("TotalEnergies Saintes", steps[3].text(R.id.volt_trip_stop_name))
        assertEquals("Royan", steps[4].text(R.id.volt_trip_stop_name))
        assertEquals("arr. 02:25 · 15 % à l'arrivée", steps[4].text(R.id.volt_trip_stop_line1))
        // Technical line and actions collapsed until the charge is touched; availability never asserted.
        val actions = steps[1].findViewById<View>(R.id.volt_trip_stop_actions)
        assertEquals(View.GONE, actions.visibility)
        steps[1].performClick()
        assertEquals(View.VISIBLE, actions.visibility)
        assertTrue(steps[1].text(R.id.volt_trip_stop_tech).endsWith("disponibilité inconnue"))
        steps[1].performClick()
    }

    @Test
    fun anUnverifiedAccessShowsOnTheFoldedStop() {
        val input = VoltTripSamples.royanInput().copy(
            accessNote = { step ->
                // Only the stops after Poitiers (180 km).
                "Accès routier à confirmer".takeIf { step.stop.charge.stationOnRoute.routeKm > 200 }
            },
        )
        val steps = panel(input).timeline()
        assertTrue(steps[3].text(R.id.volt_trip_stop_line2).endsWith("Accès routier à confirmer"))
        assertTrue(!steps[1].text(R.id.volt_trip_stop_line2).contains("Accès"))
    }

    @Test
    fun replaceAsksToReplanWithoutThatCharger() {
        var replaced: String? = null
        val p = panel(
            VoltTripSamples.royanInput(),
            object : VoltTripSheetView.Actions {
                override fun replaceCharger(stationId: String) {
                    replaced = stationId
                }
            },
        )
        val step = p.timeline()[2]
        assertEquals("Remplacer", step.text(R.id.volt_trip_stop_remove))
        step.findViewById<View>(R.id.volt_trip_stop_remove).performClick()
        assertEquals("fas", replaced)
    }

    @Test
    fun amiensWithoutChargeHasNoCardsNorCharges() {
        val p = panel(VoltTripSamples.amiensInput())
        assertEquals("58 min  63 km · arr. 17:41", p.text(R.id.volt_trip_total))
        assertEquals("52 % à l'arrivée", p.text(R.id.volt_trip_arrival))
        assertEquals(View.GONE, p.findViewById<View>(R.id.volt_prep_first).visibility)
        assertEquals(View.GONE, p.findViewById<View>(R.id.volt_trip_alternatives).visibility)
        // Direct trip: one line, no timeline.
        assertEquals(View.VISIBLE, p.findViewById<View>(R.id.volt_prep_direct).visibility)
        assertEquals("Départ · 62 %", p.text(R.id.volt_prep_direct_line))
        assertTrue(p.timeline().isEmpty())
    }

    @Test
    fun theKindOfPlaceFollowsAVagueName() {
        val p = panel(VoltTripSamples.amiensInput().copy(destination = "Hôpital", destinationDetail = "Arrêt de bus"))
        assertEquals("Vers Hôpital · Arrêt de bus", p.text(R.id.volt_trip_destination))
    }

    @Test
    fun whilePlanningOnlyTheRouterFiguresShowWithoutChargingClaims() {
        val p = panel(VoltTripSamples.searchingInput())
        assertEquals("7 h 25  681 km", p.text(R.id.volt_trip_total))
        assertEquals(View.GONE, p.findViewById<View>(R.id.volt_trip_arrival).visibility)
        assertEquals(View.GONE, p.findViewById<View>(R.id.volt_prep_first).visibility)
        assertEquals(View.GONE, p.findViewById<View>(R.id.volt_trip_energy).visibility)
        assertEquals(View.GONE, p.findViewById<View>(R.id.volt_trip_details).visibility)
    }

    /** After a restart the level goes on as an estimate: the preparation said it as if it were read (26/12). */
    @Test
    fun anEstimatedDepartureIsSaidAsSuch() {
        val direct = panel(VoltTripSamples.amiensInput().copy(departureOrigin = "estimé"))
        assertTrue(direct.text(R.id.volt_prep_direct_line).endsWith(" · estimé"))
        assertFalse("estimé" in panel(VoltTripSamples.amiensInput()).text(R.id.volt_prep_direct_line))
    }

    /** Emulator, 26/12: the choice was only at the bottom of the details, and a needed stop was not explained. */
    @Test
    fun theOptionalChargeIsSaidOnTheFoldedSheet() {
        val kept = panel(VoltTripSamples.hesdinInput(kept = true))
        assertEquals("Recharge facultative (+7 min) · Choisir", kept.text(R.id.volt_trip_topup))
        val skipped = panel(VoltTripSamples.hesdinInput())
        assertEquals("Sans recharge, arrivée à 14 % · Modifier", skipped.text(R.id.volt_trip_topup))
        val input = VoltTripSamples.hesdinInput(kept = true)
        val needed = panel(input.copy(topUp = input.topUp!!.copy(optional = false, arrivalWithoutPercent = 7.0)))
        assertEquals(View.GONE, needed.findViewById<View>(R.id.volt_trip_topup).visibility)
        assertEquals(View.GONE, needed.findViewById<View>(R.id.volt_prep_topup_direct).visibility)
        assertEquals(
            "Cette recharge est nécessaire : sans elle, vous arriveriez à 7 %.",
            needed.text(R.id.volt_prep_topup_title),
        )
    }
}

package fr.hexoria.volt.app

import android.content.Context
import android.view.ContextThemeWrapper
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.organicmaps.R
import fr.hexoria.volt.app.ui.VoltFuelStopsDialog
import fr.hexoria.volt.app.ui.VoltFuelText
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.fuel.BrandConfidence
import fr.hexoria.volt.ev.fuel.FuelPrices
import fr.hexoria.volt.ev.fuel.FuelPricesInfo
import fr.hexoria.volt.ev.fuel.FuelStation
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.refuel.FuelNeed
import fr.hexoria.volt.ev.refuel.FuelProposal
import fr.hexoria.volt.ev.refuel.FuelStop
import fr.hexoria.volt.ev.refuel.LocalTime
import fr.hexoria.volt.ev.refuel.PumpPrice
import fr.hexoria.volt.ev.refuel.RefuelAdvisor
import fr.hexoria.volt.ev.refuel.RefuelPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** What the driver reads of a fuel stop: the real saving, the age of the price and what is not certain. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr")
class VoltFuelQuestionTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val nowS = System.currentTimeMillis() / 1000

    private fun stop(id: String, km: Double, detourS: Double, eur: Double?, days: Int = 0) = FuelStop(
        id,
        "Station $id",
        km,
        detourS / 100,
        detourS,
        setOf(FuelType.DIESEL),
        eur?.let { mapOf(FuelType.DIESEL to PumpPrice(it, nowS - days * 86_400L)) }.orEmpty(),
    )

    private val request = RefuelAdvisor.Request(FuelType.DIESEL, FuelNeed.COMFORT, 300.0, 40.0, 6.0, 120.0)

    private fun clean(text: String?) = text?.replace('\u00a0', ' ')?.replace('\u202f', ' ')

    private fun question(need: FuelNeed, vararg stops: FuelStop) = DriverQuestion.AddFuel(
        FuelProposal(need, RefuelAdvisor.choose(stops.toList(), request.copy(need = need)), 87.0),
    )

    @Test
    fun theSavingIsNetAndTheDoubtsAreSaid() {
        val q = question(FuelNeed.COMFORT, stop("A", 10.0, 60.0, 1.95), stop("B", 42.0, 240.0, 1.75, days = 3))
        assertFalse(q.critical)
        assertEquals("Plein conseillé · autonomie d’environ 80 km", clean(VoltQuestionText.title(context, q)))
        val lines = clean(VoltQuestionText.detail(context, q))!!.lines()
        assertEquals("Station B dans 42 km", lines[0])
        assertEquals(
            "1,750 €/l (Gazole), prix d’il y a 3 jours · détour 4 min, 2 km · " +
                "environ 8 € d’économie sur 40 l, détour payé",
            lines[1],
        )
        assertEquals("horaires inconnus", lines[2])
    }

    @Test
    fun anExitOfATolledMotorwaySaysItsTollIsNotCounted() {
        val exit = stop("B", 42.0, 240.0, 1.75).copy(tollUnknown = true)
        val q = question(FuelNeed.COMFORT, stop("A", 10.0, 60.0, 1.95), exit)
        val text = clean(VoltQuestionText.detail(context, q))!!
        assertTrue(text.endsWith("horaires inconnus · péage éventuel non compris"))
        assertTrue(
            "the summary too",
            "péage éventuel non compris" in VoltFuelText.advised(context, q.proposal.choice!!),
        )
    }

    @Test
    fun theDeclaredHoursAreWritten() {
        val open = stop("A", 10.0, 60.0, 1.95).copy(open = true, hours = listOf(360 to 720, 840 to 1170))
        val text = clean(VoltQuestionText.detail(context, question(FuelNeed.COMFORT, open)))!!
        assertTrue(text, text.endsWith("\nhoraires annoncés : 06:00-12:00, 14:00-19:30"))
    }

    @Test
    fun theNearestStationsSayTheirHoursAndWhenTheyAreShut() {
        fun station(hours: String?, pump: Boolean = false) = FuelStation(
            "fr:1", 45.0, 0.0, 100, false, pump, emptyMap(), emptyMap(), hours, emptySet(), "00000", "Ville",
        )
        val night = LocalTime(1, 60)
        val day = station("Mo-Su 08:00-20:00")
        assertEquals(listOf("horaires annoncés : 08:00-20:00"), VoltFuelText.hoursAt(context, day, night))
        assertTrue(VoltFuelText.isShut(day, night))
        assertFalse(VoltFuelText.isShut(day, LocalTime(1, 600)))
        assertEquals(listOf("horaires inconnus"), VoltFuelText.hoursAt(context, station(null), night))
        assertFalse("unknown is not closed", VoltFuelText.isShut(station(null), night))
        assertEquals(listOf("automate 24 h/24"), VoltFuelText.hoursAt(context, station(null, true), night))
        assertFalse(VoltFuelText.isShut(station("Mo-Su 08:00-20:00", true), night))
        assertEquals(
            "closed today is not unknown",
            emptyList<String>(),
            VoltFuelText.hoursAt(context, station("Mo off"), night),
        )
        assertTrue(VoltFuelText.isShut(station("Mo off"), night))
    }

    @Test
    fun aCardPumpIsNotAnOpenStationAndADoubtfulBrandIsSaid() {
        val pump = stop(
            "A",
            10.0,
            60.0,
            1.95,
        ).copy(open = true, cardPump24h = true, brand = "A", brandTrust = BrandConfidence.LOW)
        val text = clean(VoltQuestionText.detail(context, question(FuelNeed.COMFORT, pump)))!!
        assertTrue(text.endsWith("automate 24 h/24 · enseigne à confirmer"))
        val medium = question(FuelNeed.COMFORT, pump.copy(brandTrust = BrandConfidence.MEDIUM))
        assertTrue(VoltQuestionText.detail(context, medium)!!.endsWith("enseigne probable"))
    }

    @Test
    fun noPriceIsNeverZeroAndNoStationIsSaid() {
        val unknown = question(FuelNeed.BREAKDOWN, stop("A", 10.0, 60.0, null))
        assertTrue(unknown.critical)
        assertTrue(VoltQuestionText.detail(context, unknown)!!.contains("prix inconnu · détour"))
        val none = question(FuelNeed.BREAKDOWN)
        assertEquals(context.getString(R.string.volt_a6_ask_no_fuel), VoltQuestionText.detail(context, none))
        // Without the price file nothing is known of the route: never said as « no station ».
        val noList = FuelProposal.withoutStations(FuelNeed.BREAKDOWN, 30.0)!!
        val text = VoltQuestionText.detail(context, DriverQuestion.AddFuel(noList))
        assertEquals(context.getString(R.string.volt_fuel_no_list), text)
        assertEquals(
            context.getString(R.string.volt_a6_say_fuel_risk_no_list),
            VoltQuestionText.spoken(context, noList),
        )
    }

    @Test
    fun thePlannedStopsOpenWithTheAgeOfTheFile() {
        val plan = RefuelPlanner.plan(
            listOf(stop("A", 100.0, 60.0, 1.95), stop("B", 180.0, 240.0, 1.70)),
            request,
            600.0,
            RefuelPlanner.Tank(700.0, 50.0),
        )
        val prices =
            FuelPrices(
                FuelPricesInfo("FR", "EUR", "1", nowS - 10 * 86_400L, nowS, "data.economie.gouv.fr"),
                emptyList(),
            )
        assertTrue(VoltFuelText.source(context, prices).startsWith("Fichier des prix ancien"))
        val themed = ContextThemeWrapper(context, R.style.MwmTheme)
        VoltFuelStopsDialog.show(themed, VoltFuelPlan.Shown(plan, prices)) {}
        val title = ShadowDialog.getLatestDialog().findViewById<TextView>(androidx.appcompat.R.id.alertTitle)
        assertEquals("Arrêt carburant", title.text.toString())
    }
}

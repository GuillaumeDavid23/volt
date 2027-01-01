package fr.hexoria.volt.app

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import fr.hexoria.volt.app.search.VoltOnlineSearch
import fr.hexoria.volt.app.ui.VoltStayDialog
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.charge.ChargerFood
import fr.hexoria.volt.ev.charge.FoodPlace
import fr.hexoria.volt.ev.charge.MealKind
import fr.hexoria.volt.ev.refuel.LocalTime
import fr.hexoria.volt.ev.trip.DestinationCharge.Advice
import fr.hexoria.volt.ev.trip.DestinationCharge.Return
import fr.hexoria.volt.ev.trip.DestinationStay
import fr.hexoria.volt.ev.trip.Meal
import fr.hexoria.volt.ev.trip.MealPause
import fr.hexoria.volt.ev.trip.MealStop
import fr.hexoria.volt.ev.trip.TripQuestions.Trip
import java.util.Calendar
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    instrumentedPackages = ["app.organicmaps.sdk"],
    qualifiers = "fr-rFR",
)
class VoltTripQuestionsTest {
    private val controller = mock(RoutingController::class.java)
    private val info = mock(RoutingInfo::class.java)
    private val real = VoltTripQuestions.known
    private val realChargers = VoltTripQuestions.chargers
    private lateinit var routing: MockedStatic<RoutingController>
    private lateinit var framework: MockedStatic<Framework>
    private var trip = Trip(4 * 3600.0)
    private val screen by lazy {
        Robolectric.buildActivity(AppCompatActivity::class.java).also { it.get().setTheme(R.style.MwmTheme) }
    }
    private val anchor by lazy { View(screen.setup().get()).also(screen.get()::setContentView) }

    @Before
    fun setUp() {
        routing = mockStatic(RoutingController::class.java)
        routing.`when`<RoutingController> { RoutingController.get() }.thenReturn(controller)
        `when`(controller.isPlanning).thenReturn(true)
        framework = mockStatic(Framework::class.java)
        goingTo(47.09)
        VoltTripQuestions.known = { _, _ -> trip }
    }

    @After
    fun tearDown() {
        VoltTripQuestions.forget()
        VoltTripQuestions.known = real
        VoltTripQuestions.chargers = realChargers
        framework.close()
        routing.close()
    }

    private fun goingTo(lat: Double, name: String = "", type: String = "") {
        val end = RouteMarkData(name, type, RouteMarkType.Finish, 0, true, false, false, lat, 5.49)
        framework.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }.thenReturn(arrayOf(end))
    }

    private fun prepared() = VoltTripQuestions.onTrip(anchor, info)

    private fun question(): String? = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }
        ?.findViewById<TextView>(R.id.volt_quick_title)?.text?.toString()

    private fun tap(text: String) {
        fun find(v: View): View? = when {
            v is TextView && v.text.toString() == text -> v
            v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
            else -> null
        }
        find(ShadowDialog.getLatestDialog().window!!.decorView)!!.performClick()
    }

    @Test
    fun aLongTripIsAskedOncePerDestination() {
        prepared()
        assertEquals("Quand partez-vous ?", question())
        tap("Maintenant")
        assertNull(question())
        prepared()
        assertNull(question())
        goingTo(45.63)
        prepared()
        assertNotNull(question())
    }

    @Test
    fun aShortTripIsNotAskedAnything() {
        trip = Trip(1800.0, levelMissing = true)
        prepared()
        assertNull(question())
    }

    @Test
    fun aTripTakenUpAgainIsNotAskedAnything() {
        VoltTripQuestions.leaveOut()
        prepared()
        assertNull(question())
        VoltTripQuestions.forget()
        prepared()
        assertNotNull(question())
    }

    @Test
    fun aPassedQuestionLeadsToTheNextOne() {
        trip = trip.copy(arrivalAsked = true)
        prepared()
        tap("Passer")
        assertEquals("Pouvez-vous recharger sur place ?", question())
        assertNull(VoltDestinationCharge.passedFor)
        tap("Passer")
        assertNull(question())
        assertEquals("not asked again on the sheet", VoltTripPrep.finishKey(), VoltDestinationCharge.passedFor)
        VoltTripQuestions.forget()
        assertNull("but on another day", VoltDestinationCharge.passedFor)
    }

    @Test
    fun aTownIsAskedAboutTheWayBackNotAboutACharger() {
        trip = trip.copy(departureKnown = true, arrivalAsked = true)
        goingTo(47.09, "Dole", "Ville")
        prepared()
        assertEquals("Dole : faut-il prévoir le retour ?", question()?.replace('\u00a0', ' '))
        tap("Oui")
        assertNull(question())
        goingTo(45.63, "Rue de la Gare, 12", "Adresse")
        prepared()
        assertEquals("Rue de la Gare, 12 : pouvez-vous recharger sur place ?", question()?.replace('\u00a0', ' '))
    }

    @Test
    fun onlyTownsAndDistrictsAreNoPrecisePlace() {
        fun town(type: String) = goingTo(47.09, "Dole", type).let { VoltDestinationCharge.isTown(anchor.context) }
        listOf("Ville", "Village", "Hameau", "Quartier", "Ville • Mairie").forEach { assertTrue(it, town(it)) }
        listOf("", "Restaurant", "Place", "Bâtiment", "En ligne", "Ferme").forEach { assertFalse(it, town(it)) }
    }

    @Test
    fun aTownFoundOnlineIsATownToo() {
        fun town(lat: Double) = goingTo(lat, "Dole", "").let { VoltDestinationCharge.isTown(anchor.context) }
        val lon = goingTo(47.09, "Dole", "").let { Framework.nativeGetRoutePoints().last().mLon }
        VoltOnlineSearch.forgetTowns(47.09 to lon)
        assertTrue(town(47.09))
        assertFalse("another place", town(47.12))
        VoltOnlineSearch.forgetTowns()
        assertFalse(town(47.09))
    }

    @Test
    fun theLineOfATownSpeaksOfTheWayBackOnly() {
        fun line(stay: DestinationStay, back: Return) = VoltStayDialog.line(
            anchor.context,
            VoltDestinationCharge.Shown("", stay, Advice(15.0, null, back), town = true),
        ).replace('\u00a0', ' ')
        val unsaid = DestinationStay(returnPlanned = true)
        assertEquals("Retour : faut-il le prévoir ? Touchez pour le dire", line(unsaid, Return.TO_CHECK))
        assertEquals("assez d’énergie pour le retour", line(unsaid, Return.COVERED))
        assertEquals("recharge à prévoir au retour", line(unsaid.answered(true), Return.NEEDS_CHARGE))
        assertEquals("pas de retour prévu", line(unsaid.answered(false), Return.NONE))
    }

    @Test
    fun withoutAChargerWhatFollowsIsAsked() {
        trip = trip.copy(departureKnown = true, afterAsked = true)
        prepared()
        assertEquals("Que ferez-vous de la voiture sur place ?", question())
        tap("Rouler sur place, puis rentrer")
        assertNull(question())
    }

    @Test
    fun aChargeMovedByTheAnswersIsSaid() {
        trip = trip.copy(departureKnown = true, afterAsked = true)
        VoltTripQuestions.chargers = { listOf(charger("a", "Borne A")) }
        prepared()
        trip = trip.copy(working = true)
        tap("Rouler sur place, puis rentrer")
        assertEquals("Préparation de votre trajet…", question())
        VoltTripQuestions.chargers = { listOf(charger("b", "Borne B")) }
        trip = trip.copy(working = false)
        prepared()
        assertEquals("La recharge prévue change", question())
        val said = ShadowDialog.getLatestDialog().findViewById<TextView>(R.id.volt_quick_hint).text.toString()
        assertEquals("Avec vos réponses, VoltNav prévoit : Borne B.\nAvant : Borne A.", said)
        tap("Compris")
        assertNull(question())
    }

    /** Many rows of the public file name a charger by its code. */
    @Test
    fun aCodeIsNeverSaidForAName() {
        trip = trip.copy(departureKnown = true, afterAsked = true)
        VoltTripQuestions.chargers = { listOf(charger("a", "LFR3570EVCP04", "Lidl France", "TROARN")) }
        prepared()
        trip = trip.copy(working = true)
        tap("Rouler sur place, puis rentrer")
        VoltTripQuestions.chargers = { listOf(charger("b", "LFR3108EVCP02")) }
        trip = trip.copy(working = false)
        prepared()
        val said = ShadowDialog.getLatestDialog().findViewById<TextView>(R.id.volt_quick_hint).text.toString()
        assertEquals("Avec vos réponses, VoltNav prévoit : Borne de recharge.\nAvant : Lidl — Troarn.", said)
    }

    private fun charger(id: String, name: String, network: String? = null, town: String? = null) =
        ChargingStation(id, name, 47.0, 5.0, 150.0, emptySet(), network = network, town = town, source = "test")

    @Test
    fun theSameChargeIsNotSaidAgain() {
        trip = trip.copy(departureKnown = true, afterAsked = true)
        VoltTripQuestions.chargers = { listOf(charger("a", "Borne A")) }
        prepared()
        tap("La laisser garée, puis rentrer")
        assertNull(question())
    }

    @Test
    fun theMealIsAskedOnceThePlanIsReady() {
        trip = trip.copy(working = true, leaveMinute = 9 * 60)
        prepared()
        tap("Maintenant")
        assertEquals("Préparation de votre trajet…", question())
        trip = trip.copy(working = false, mealAsked = true)
        prepared()
        assertEquals("Une pause repas en route ?", question())
        tap("Passer")
        assertNull(question())
    }

    /** Petrol, seen on the emulator: only « Quand partez-vous ? » came, then nothing. */
    @Test
    fun aPetrolCarIsAskedAboutTheMealOnceItsRouteIsBuiltAgain() {
        val food = VoltMealBreak.food
        VoltMealBreak.food = ChargerFood.parse("".reader().buffered())
        VoltTripQuestions.known = real
        VoltDeparture.tellEngine = {}
        ReflectionHelpers.setField(info, "totalTimeInSeconds", 9_000)
        `when`(controller.isVehicleRouterType).thenReturn(true)
        `when`(controller.cachedRoutingInfo).thenReturn(info)
        `when`(controller.isBuilt).thenReturn(true)
        try {
            VoltDeparture.restore(tomorrowAt(4))
            assertFalse("no electric car", VoltTripPrep.applies())
            assertEquals("a trip in the night", emptyList<Meal>(), VoltMealBreak.asked(anchor.context))
            VoltDeparture.restore(tomorrowAt(11))
            `when`(controller.isBuilt).thenReturn(false)
            `when`(controller.isBuilding).thenReturn(true)
            prepared()
            assertEquals("Préparation de votre trajet…", question())
            `when`(controller.isBuilding).thenReturn(false)
            `when`(controller.isBuilt).thenReturn(true)
            prepared()
            assertEquals("Une pause repas en route ?", question())
            tap("Non merci")
            assertNull(question())
            assertEquals(emptySet<MealKind>(), VoltMealBreak.current(anchor.context))
        } finally {
            VoltDeparture.restore(null)
            VoltDeparture.tellEngine = Framework::nativeSetVoltDeparture
            VoltMealBreak.food = food
        }
    }

    /** Its panel is not the electric one, where the card of the place to eat was hidden. */
    @Test
    fun aPetrolCarSeesThePlaceToEatInItsOwnPanel() {
        val panel = anchor.let { screen.get().layoutInflater.inflate(R.layout.altitude_chart_panel, null) }
        VoltQuestionCard.install(screen.get(), panel)
        val card = panel.findViewById<View>(R.id.volt_nav_question)
        assertFalse(card.isVisible)
        val place = FoodPlace(MealKind.BAKERY, "Chez Paul", 60, 80, null)
        val pause = MealPause(MealStop(Meal.LUNCH, place, true), 1.0, 2.0, 84.6, LocalTime(3, 760), 230.0)
        val question = DriverQuestion.MealStop(pause, false)
        DriverQuestions.board.ask(question) {}
        try {
            assertTrue(card.isVisible)
            val title = card.findViewById<TextView>(R.id.volt_nav_question_title).text
            assertEquals("S’arrêter manger à Chez Paul ?", title.toString().replace('\u00a0', ' '))
        } finally {
            DriverQuestions.board.withdraw(question.id)
        }
        assertFalse(card.isVisible)
    }

    private fun tomorrowAt(hour: Int): Long = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, 20)
    }.timeInMillis

    @Test
    fun closingTheSheetOrThePlanEndsTheQuestions() {
        prepared()
        ShadowDialog.getLatestDialog().cancel()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(VoltTripPrep.finishKey(), VoltDestinationCharge.passedFor)
        prepared()
        assertNull(question())
        goingTo(45.63)
        prepared()
        assertNotNull(question())
        `when`(controller.isPlanning).thenReturn(false)
        prepared()
        assertNull(question())
    }

    @Test
    fun theQuestionComesBackWhenThePhoneIsTurned() {
        prepared()
        screen.recreate()
        assertEquals("Quand partez-vous ?", question())
        tap("Maintenant")
        assertNull(question())
    }
}

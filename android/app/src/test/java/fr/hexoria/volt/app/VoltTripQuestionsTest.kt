package fr.hexoria.volt.app

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import fr.hexoria.volt.ev.trip.TripQuestions.Trip
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    private fun goingTo(lat: Double) {
        val end = RouteMarkData("", "", RouteMarkType.Finish, 0, true, false, false, lat, 5.49)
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
        VoltTripQuestions.chargers = { mapOf("a" to "Borne A") }
        prepared()
        trip = trip.copy(working = true)
        tap("Rouler sur place, puis rentrer")
        assertEquals("Préparation des recharges de votre trajet…", question())
        VoltTripQuestions.chargers = { mapOf("b" to "Borne B") }
        trip = trip.copy(working = false)
        prepared()
        assertEquals("La recharge prévue change", question())
        val said = ShadowDialog.getLatestDialog().findViewById<TextView>(R.id.volt_quick_hint).text.toString()
        assertEquals("Avec vos réponses, VoltNav prévoit : Borne B.\nAvant : Borne A.", said)
        tap("Compris")
        assertNull(question())
    }

    @Test
    fun theSameChargeIsNotSaidAgain() {
        trip = trip.copy(departureKnown = true, afterAsked = true)
        VoltTripQuestions.chargers = { mapOf("a" to "Borne A") }
        prepared()
        tap("La laisser garée, puis rentrer")
        assertNull(question())
    }

    @Test
    fun theMealIsAskedOnceThePlanIsReady() {
        trip = trip.copy(working = true, leaveMinute = 9 * 60)
        prepared()
        tap("Maintenant")
        assertEquals("Préparation des recharges de votre trajet…", question())
        trip = trip.copy(working = false, mealAsked = true)
        prepared()
        assertEquals("Une pause repas en route ?", question())
        tap("Passer")
        assertNull(question())
    }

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

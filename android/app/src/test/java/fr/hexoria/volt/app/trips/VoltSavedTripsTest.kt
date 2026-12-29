package fr.hexoria.volt.app.trips

import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.R
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltAutoStops
import fr.hexoria.volt.app.VoltDeparture
import fr.hexoria.volt.app.VoltDriverChoices
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltTripResume
import fr.hexoria.volt.app.ui.VoltTurnedFormTest
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.trip.SavedTrip
import fr.hexoria.volt.ev.trip.TripSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

/** « Mes trajets »: what is saved from the preparation, and what the preparation gets back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltSavedTripsTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val realPoints = VoltTripResume.routePoints
    private val realPlan = VoltTripResume.plan
    private val realPosition = VoltSavedTrips.position
    private val realAvoided = VoltSavedTrips.avoided
    private val realSetAvoided = VoltSavedTrips.setAvoided
    private val avoided = mutableSetOf("Toll")
    private val realEngine = VoltDeparture.tellEngine
    private var engineDepartureS = 0L
    private var planned: Planned? = null

    private data class Planned(
        val title: String,
        val trip: TripSnapshot,
        val from: Pair<Double, Double>,
        val me: Boolean,
    )

    @Before
    fun engine() {
        VoltDeparture.tellEngine = { engineDepartureS = it }
        clean()
        VoltSavedTrips.position = { HERE }
        VoltSavedTrips.avoided = { avoided.toSet() }
        VoltSavedTrips.setAvoided = { name, on -> if (on) avoided += name else avoided -= name }
        VoltTripResume.plan = { title, trip, from, me -> planned = Planned(title, trip, from, me) }
        VoltGarage.update(app) {
            it.put(GarageEntries.manualElectric("small", "Petite", 40.0, null, null))
                .put(GarageEntries.manualElectric("big", "Grande", 70.0, null, null))
                .select("big")
        }
        route(mark(RouteMarkType.Start, HERE, "Ma position", me = true))
    }

    @After
    fun release() {
        VoltTripResume.routePoints = realPoints
        VoltTripResume.plan = realPlan
        VoltSavedTrips.position = realPosition
        VoltSavedTrips.avoided = realAvoided
        VoltSavedTrips.setAvoided = realSetAvoided
        VoltDeparture.forget()
        VoltDeparture.tellEngine = realEngine
        clean()
    }

    private fun clean() {
        PreferenceManager.getDefaultSharedPreferences(app).edit(commit = true) { clear() }
        VoltGarage.resetForTests()
        VoltAutoStops.clear()
        VoltDriverChoices.clear(app)
    }

    private fun mark(type: RouteMarkType, at: Pair<Double, Double>, title: String, me: Boolean = false) =
        RouteMarkData(title, "", type, 0, true, me, false, at.first, at.second)

    private fun route(start: RouteMarkData) {
        VoltAutoStops.restore(listOf(Triple(CHARGER.first, CHARGER.second, "FR*1")))
        VoltTripResume.routePick = { null }
        VoltTripResume.routePoints = {
            arrayOf(
                start,
                mark(RouteMarkType.Intermediate, FRIEND, "Chez Léa"),
                mark(RouteMarkType.Intermediate, CHARGER, "Aire d'essai"),
                mark(RouteMarkType.Finish, SEA, "La mer"),
            )
        }
    }

    private fun saved(): List<SavedTrip> = VoltSavedTrips.list(app).trips

    private fun activity() = Robolectric.buildActivity(AppCompatActivity::class.java)
        .apply { get().setTheme(R.style.MwmTheme) }.setup().get()

    private fun confirm(name: String? = null) {
        val dialog = ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        name?.let { dialog.findViewByType()!!.text = it }
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper()
    }

    private fun androidx.appcompat.app.AlertDialog.findViewByType(): TextView? {
        val queue = ArrayDeque<android.view.View>(listOf(window!!.decorView))
        while (queue.isNotEmpty()) {
            val view = queue.removeFirst()
            if (view is android.widget.EditText) return view
            (view as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).forEach { queue += g.getChildAt(it) } }
        }
        return null
    }

    @Test
    fun theTripIsSavedAsItWasAsked() {
        VoltDriverChoices.restore(app, "50.1000,1.8300", listOf("FR*1"), listOf("FR*2"))
        val trip = VoltSavedTrips.current(app)!!
        assertEquals("La mer", trip.name)
        assertNull("from wherever the car is", trip.start)
        assertEquals(listOf(null, "FR*1"), trip.stops.map { it.chargeId })
        assertEquals("big", trip.vehicleId)
        assertEquals(listOf("Toll"), trip.avoids)
        assertEquals(listOf("FR*1") to listOf("FR*2"), trip.pinnedIds to trip.excludedIds)

        route(mark(RouteMarkType.Start, FRIEND, "Gare"))
        assertEquals("Gare → La mer", VoltSavedTrips.current(app)!!.name)
    }

    @Test
    fun theSameRouteSavedAgainKeepsItsNameAndStaysOneTrip() {
        var told = 0
        VoltSavedTrips.saveCurrent(activity()) { told++ }
        confirm("Week-end")
        VoltSavedTrips.saveCurrent(activity()) { told++ }
        confirm()
        assertEquals(listOf("Week-end"), saved().map { it.name })
        assertEquals(2, told)
    }

    @Test
    fun theNameTypedComesBackOnAScreenMadeAgain() {
        val screen = Robolectric.buildActivity(VoltTurnedFormTest.Screen::class.java).setup()
        VoltSavedTrips.saveCurrent(screen.get()) {}
        (ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog).findViewByType()!!.text = "Week-end"
        screen.recreate()
        confirm()
        assertEquals(listOf("Week-end"), saved().map { it.name })

        screen.get().supportFragmentManager.beginTransaction()
            .add(android.R.id.content, VoltSavedTripsFragment()).commitNow()
        val list = { screen.get().supportFragmentManager.fragments.single() as VoltSavedTripsFragment }
        list().rename(saved().single()).setText("Vacances")
        screen.recreate()
        confirm()
        assertEquals(listOf("Vacances"), saved().map { it.name })
        assertEquals("Vacances", list().requireView().findViewById<TextView>(R.id.volt_trips_name).text.toString())
    }

    @Test
    fun aTripOpensInPreparationWithItsCarItsStopsAndItsOptions() {
        val trip = VoltSavedTrips.current(app)!!
        VoltSavedTrips.update(app) { it.put(trip) }
        VoltGarage.update(app) { it.select("small") }
        VoltAutoStops.clear()
        avoided.clear()
        avoided += "Ferry"

        VoltSavedTrips.open(activity(), trip)
        val plan = planned!!
        assertEquals(HERE to true, plan.from to plan.me)
        assertEquals(listOf("Chez Léa", "Aire d'essai"), plan.trip.stopsLeft.map { it.title })
        assertEquals("big", VoltGarage.selected(app)?.id)
        assertEquals(setOf("Toll"), avoided)
        assertEquals("FR*1", VoltAutoStops.entry(mark(RouteMarkType.Intermediate, CHARGER, ""))?.stationId)
        assertTrue("shown first", saved().first().usedMs >= trip.usedMs)
    }

    @Test
    fun aChosenDepartureComesBackUntilItWentBy() {
        val at = System.currentTimeMillis() + DAY_MS
        VoltDeparture.restore(at)
        val trip = VoltSavedTrips.current(app)!!
        assertEquals(at, trip.departureMs)

        VoltDeparture.forget()
        VoltSavedTrips.open(activity(), trip)
        assertEquals(at, VoltDeparture.plannedMs)
        assertEquals("the engine closes streets for that time", at / 1000, engineDepartureS)

        VoltSavedTrips.open(activity(), trip.copy(departureMs = System.currentTimeMillis() - 1))
        assertNull("leaves now", VoltDeparture.plannedMs)
        assertEquals("", VoltDeparture.key)
    }

    @Test
    fun withoutAPositionOnlyATripWithItsOwnStartOpens() {
        val trip = VoltSavedTrips.current(app)!!
        VoltSavedTrips.position = { null }
        VoltSavedTrips.open(activity(), trip)
        assertNull(planned)
        VoltSavedTrips.open(activity(), trip.copy(start = trip.destination.copy(title = "Gare")))
        assertEquals("Gare" to false, planned!!.title to planned!!.me)
    }

    @Test
    fun aVehicleTakenOutOfTheGarageDoesNotStopTheTrip() {
        val trip = VoltSavedTrips.current(app)!!.copy(vehicleId = "sold")
        VoltSavedTrips.open(activity(), trip)
        assertEquals("big", VoltGarage.selected(app)?.id)
        assertTrue(planned != null)
    }

    private companion object {
        const val DAY_MS = 86_400_000L
        val HERE = 49.50 to 2.50
        val FRIEND = 49.95 to 2.00
        val CHARGER = 49.90 to 2.10
        val SEA = 50.10 to 1.83
    }
}

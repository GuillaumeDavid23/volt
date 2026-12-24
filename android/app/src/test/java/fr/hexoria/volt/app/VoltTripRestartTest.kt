package fr.hexoria.volt.app

import android.content.DialogInterface
import android.location.Location
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.location.LocationListener
import app.organicmaps.sdk.routing.ResultCodes
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.maps.VoltNoMap
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.trip.ResumeStart
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.TripKey
import fr.hexoria.volt.ev.trip.TripSnapshot
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.MockedStatic
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * The app starts again after a kill during the guidance: the sheet is offered from the saved trip, and « Resume »
 * brings the route back from the car, even when the first position comes long after the route.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr-rFR-w412dp-h915dp-xxhdpi")
class VoltTripRestartTest {
    private val app get() = RuntimeEnvironment.getApplication() as MwmApplication
    private val prefs get() = PreferenceManager.getDefaultSharedPreferences(app)
    private val routing = mock(RoutingController::class.java)
    private lateinit var singleton: MockedStatic<RoutingController>
    private val nativeSave = VoltTripResume.saveRoutePointsNow
    private val nativeStart = VoltTripResume.replaceStart
    private val nativePosition = VoltTripResume.mapHasPosition
    private val nativeBuilding = VoltTripResume.routeBuilding
    private val nativeFinish = VoltTripResume.routeFinish
    private val nativePlan = VoltTripResume.plan
    private val nativePlanKey = VoltResumeStart.planKey
    private var finish: Pair<Double, Double>? = 47.32 to 5.04
    private var stops = listOf<String>()
    private val planned = mutableListOf<Pair<Double, Double>>()
    private var mapHasPosition = true
    private val starts = mutableListOf<Pair<Double, Double>>()

    private val trip = TripSnapshot(
        status = TripSnapshot.Status.DRIVING,
        destination = SavedStop(47.32, 5.04, "Hôpital", detail = "Arrêt de bus"),
        stops = emptyList(),
        vehicleId = null,
        routing = "car",
        lastLat = 47.1,
        lastLon = 5.0,
        socPercent = null,
        socOrigin = null,
        socTimeMs = null,
        remainingKm = 27.0,
        remainingS = 1_740.0,
        lastActivityMs = System.currentTimeMillis() - 60_000,
        tripId = "trip-test",
    )

    @Before
    fun killedWhileGuiding() {
        prefs.edit(commit = true) { clear().putString(KEY, trip.toJson()) }
        VoltChargeStore.forgetCacheForTests()
        VoltTripResume.useContextForTests(app)
        VoltTripResume.saveRoutePointsNow = {}
        VoltTripResume.replaceStart = { _, lat, lon -> starts += lat to lon }
        VoltTripResume.mapHasPosition = { mapHasPosition }
        VoltTripResume.routeBuilding = { false }
        VoltTripResume.routeFinish = { finish }
        VoltTripResume.plan = { _, _, from, _ -> planned += from }
        VoltResumeStart.planKey = {
            finish?.let { ResumeStart.planOf("car", stops, TripKey.place(it.first, it.second)) }
        }
        singleton = mockStatic(RoutingController::class.java)
        singleton.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        `when`(routing.hasSavedRoute()).thenReturn(true)
        `when`(routing.restoreRoute()).thenReturn(true)
        `when`(routing.isVehicleRouterType).thenReturn(true)
        clearInvocations(routing)
    }

    @After
    fun release() {
        ShadowDialog.getLatestDialog()?.dismiss()
        singleton.close()
        VoltTripResume.saveRoutePointsNow = nativeSave
        VoltTripResume.replaceStart = nativeStart
        VoltTripResume.mapHasPosition = nativePosition
        VoltTripResume.routeBuilding = nativeBuilding
        VoltTripResume.routeFinish = nativeFinish
        VoltTripResume.plan = nativePlan
        VoltResumeStart.planKey = nativePlanKey
        `when`(app.locationHelper.savedLocation).thenReturn(null)
        VoltTripResume.useContextForTests(null)
        prefs.edit(commit = true) { clear() }
    }

    private fun screen(): AppCompatActivity = Robolectric.buildActivity(AppCompatActivity::class.java)
        .apply { get().setTheme(R.style.MwmTheme) }.setup().get()

    private fun start(activity: AppCompatActivity) {
        VoltTripResume.onStartup(activity)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun tap(id: Int) = ShadowDialog.getLatestDialog().findViewById<View>(id).performClick()

    private fun saved() = prefs.getString(KEY, null)?.let(TripSnapshot::parse)

    @Test
    fun resumeRestoresTheRouteAndKeepsTheTrip() {
        start(screen())
        verify(routing, never()).restoreRoute()
        tap(R.id.volt_resume_yes)
        verify(routing).restoreRoute()
        assertEquals("trip-test", saved()?.tripId)
        // Killed again while the route is prepared: offered again.
        assertTrue(saved()!!.guiding)
    }

    /** « Resume » is tapped; the route comes back in planning from [start]. */
    private fun resumedFrom(start: MapObject): LocationListener {
        start(screen())
        tap(R.id.volt_resume_yes)
        val listener = ArgumentCaptor.forClass(LocationListener::class.java)
        verify(app.locationHelper, atLeastOnce()).addListener(listener.capture() ?: NO_LISTENER)
        `when`(routing.isPlanning).thenReturn(true)
        `when`(routing.isBuilt).thenReturn(true)
        `when`(routing.startPoint).thenReturn(start)
        return listener.value
    }

    private fun fix(lat: Double, lon: Double, ageMs: Long = 0) = Location("gps").apply {
        latitude = lat
        longitude = lon
        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() - ageMs * 1_000_000
        `when`(app.locationHelper.savedLocation).thenReturn(this)
    }

    private val origin = MapObject.createMapObject(MapObject.POI, "Départ", "", 46.9, 4.8)

    @Test
    fun aLateFirstPositionBecomesTheStart() {
        val listener = resumedFrom(origin)
        assertFalse(VoltTripResume.routeStartsHere())
        listener.onLocationUpdated(fix(47.1, 5.01))
        assertEquals(listOf(47.1 to 5.01), starts)
        verify(routing, times(1)).checkAndBuildRoute()
        `when`(routing.startPoint).thenReturn(MapObject.createMapObject(MapObject.MY_POSITION, "", "", 47.1, 5.01))
        assertTrue(VoltTripResume.routeStartsHere())
    }

    @Test
    fun theRouteWaitsForTheMapToGetThePosition() {
        val listener = resumedFrom(origin)
        mapHasPosition = false
        listener.onLocationUpdated(fix(47.1, 5.01))
        assertTrue(starts.isEmpty())
        mapHasPosition = true
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        assertEquals(listOf(47.1 to 5.01), starts)
    }

    @Test
    fun theLastKnownPlaceNeverStartsTheGuidance() {
        // The phone's last known position, where the trip began: Organic Maps builds the route from it.
        val listener = resumedFrom(MapObject.createMapObject(MapObject.MY_POSITION, "", "", 46.9, 4.8))
        SystemClock.setCurrentTimeMillis(HOUR_MS)
        listener.onLocationUpdated(fix(46.9, 4.8, ageMs = HOUR_MS / 2))
        assertFalse(VoltTripResume.routeStartsHere())
        assertTrue(starts.isEmpty())
        // The first real one, 20 km further.
        listener.onLocationUpdated(fix(47.05, 5.0))
        assertEquals(listOf(47.05 to 5.0), starts)
    }

    @Test
    fun aStartAlreadyAtThePositionIsLeftAlone() {
        val listener = resumedFrom(MapObject.createMapObject(MapObject.MY_POSITION, "", "", 47.1, 5.0))
        listener.onLocationUpdated(fix(47.1, 5.0))
        assertTrue(starts.isEmpty())
        verify(routing, never()).checkAndBuildRoute()
        assertTrue(VoltTripResume.routeStartsHere())
    }

    private val fromCar = MapObject.createMapObject(MapObject.MY_POSITION, "", "", 47.1, 5.0)

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)

    @Test
    fun theResumedGuidanceStartsFromTheCar() {
        val listener = resumedFrom(fromCar)
        listener.onLocationUpdated(fix(47.1, 5.0))
        listener.onLocationUpdated(fix(47.1, 5.0))
        idle()
        verify(routing, times(1)).start()
    }

    @Test
    fun aResumeAskedForOneTripNeverStartsAnother() {
        val listener = resumedFrom(origin)
        // No position yet: the driver closes the trip and prepares another one, then the position comes.
        VoltTripResume.onPlanningClosed()
        finish = 48.85 to 2.35
        `when`(routing.startPoint).thenReturn(fromCar)
        listener.onLocationUpdated(fix(47.1, 5.0))
        VoltResumeStart.tryStart()
        idle()
        verify(routing, never()).start()
    }

    @Test
    fun aDestinationReplacedWithoutClosingNeverStarts() {
        val listener = resumedFrom(fromCar)
        finish = 48.85 to 2.35
        listener.onLocationUpdated(fix(47.1, 5.0))
        idle()
        // Nor when the first destination comes back.
        finish = 47.32 to 5.04
        listener.onLocationUpdated(fix(47.1, 5.0))
        idle()
        verify(routing, never()).start()
    }

    @Test
    fun aTripClosedJustBeforeTheStartRunsNeverStarts() {
        val listener = resumedFrom(fromCar)
        listener.onLocationUpdated(fix(47.1, 5.0)) // decided, not run yet
        VoltTripResume.onPlanningClosed()
        idle()
        verify(routing, never()).start()
    }

    @Test
    fun aChargeStartedMeanwhileKeepsTheGuidanceStopped() {
        val listener = resumedFrom(fromCar)
        VoltTripResume.onCharging(true, "trip-test")
        listener.onLocationUpdated(fix(47.1, 5.0))
        idle()
        verify(routing, never()).start()
    }

    @Test
    fun aTapOnStartWaitsForThePosition() {
        val listener = resumedFrom(MapObject.createMapObject(MapObject.MY_POSITION, "", "", 46.9, 4.8))
        fix(46.9, 4.8, ageMs = 60_000)
        assertTrue(VoltTripResume.waitsForPosition())
        assertFalse(VoltTripResume.mayStart())
        // The position is there, the route is built again from it.
        `when`(routing.startPoint).thenReturn(fromCar)
        listener.onLocationUpdated(fix(47.1, 5.0))
        assertTrue(VoltTripResume.mayStart())
        idle()
        verify(routing, times(1)).start()
    }

    @Test
    fun onFootOnlyATapStartsTheResumedTrip() {
        `when`(routing.isVehicleRouterType).thenReturn(false)
        val listener = resumedFrom(MapObject.createMapObject(MapObject.MY_POSITION, "", "", 46.9, 4.8))
        assertFalse(VoltTripResume.mayStart())
        `when`(routing.startPoint).thenReturn(fromCar)
        listener.onLocationUpdated(fix(47.1, 5.0))
        idle()
        verify(routing, times(1)).start()
    }

    @Test
    fun aPlainTripStartsAsBefore() {
        assertFalse(VoltTripResume.waitsForPosition())
        assertTrue(VoltTripResume.mayStart())
    }

    @Test
    fun aFailedRouteIsNotStartedLaterAndMayBeAskedAgain() {
        val a = screen()
        start(a)
        tap(R.id.volt_resume_yes)
        `when`(routing.isPlanning).thenReturn(true)
        `when`(routing.startPoint).thenReturn(fromCar)
        fix(47.1, 5.0)
        VoltTripResume.onRouteFailed(ResultCodes.ROUTE_NOT_FOUND)
        assertTrue(VoltTripResume.tellsFailure(a))
        idle()
        assertFalse(VoltResumeStart.tryStart())
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(dialog.isShowing)
        assertNotNull(saved())
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        idle()
        verify(routing).checkAndBuildRoute()
        assertTrue(VoltResumeStart.tryStart())
    }

    @Test
    fun theRetrySaysWhichPointHasNoMap() {
        val points = VoltNoMap.routePoints
        val regions = VoltNoMap.regions
        VoltNoMap.routePoints = {
            arrayOf(RouteMarkData("", "", RouteMarkType.Start, 0, true, true, false, 47.0, -5.0))
        }
        VoltNoMap.regions = { _, _ -> arrayOf("") }
        try {
            val a = screen()
            failedOn(a, ResultCodes.INTERNAL_ERROR)
            VoltTripResume.tellsFailure(a)
            idle()
            val text = retryDialog()!!.findViewById<TextView>(android.R.id.message)!!.text.toString()
            assertTrue(text, text.startsWith(app.getString(R.string.volt_no_map_position_text)))
            assertTrue(text, text.endsWith(app.getString(R.string.volt_resume_failed_text)))
        } finally {
            VoltNoMap.routePoints = points
            VoltNoMap.regions = regions
        }
    }

    private fun failedOn(a: AppCompatActivity, code: Int = ResultCodes.ROUTE_NOT_FOUND) {
        start(a)
        tap(R.id.volt_resume_yes)
        `when`(routing.isPlanning).thenReturn(true)
        `when`(routing.startPoint).thenReturn(fromCar)
        fix(47.1, 5.0)
        VoltTripResume.onRouteFailed(code)
    }

    private fun retryDialog() = (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }

    @Test
    fun aFailureIsToldByTheScreenThatReplacesTheOneClosedMeanwhile() {
        val first = Robolectric.buildActivity(AppCompatActivity::class.java)
            .apply { get().setTheme(R.style.MwmTheme) }.setup()
        failedOn(first.get())
        assertTrue(VoltTripResume.tellsFailure(first.get()))
        first.pause().stop().destroy()
        idle()
        assertNull(retryDialog())
        VoltTripResume.onPlanScreen(screen())
        idle()
        assertNotNull(retryDialog())
        // Closed by the driver: not told again.
        retryDialog()!!.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        idle()
        VoltTripResume.onPlanScreen(screen())
        idle()
        assertNull(retryDialog())
    }

    @Test
    fun aDialogClosedByTheRotationComesBack() {
        val first = Robolectric.buildActivity(AppCompatActivity::class.java)
            .apply { get().setTheme(R.style.MwmTheme) }.setup()
        failedOn(first.get())
        VoltTripResume.tellsFailure(first.get())
        idle()
        assertNotNull(retryDialog())
        first.pause().stop().destroy()
        idle()
        assertNull(retryDialog())
        VoltTripResume.onPlanScreen(screen())
        idle()
        assertNotNull(retryDialog())
    }

    @Test
    fun aFailureReceivedWithoutAnyScreenIsToldLater() {
        failedOn(screen())
        // Organic Maps still says « building » until a screen takes the result.
        `when`(routing.isBuilding).thenReturn(true)
        idle()
        `when`(routing.isBuilding).thenReturn(false)
        val next = screen()
        VoltTripResume.onPlanScreen(next)
        assertTrue(VoltTripResume.tellsFailure(next))
        idle()
        assertNotNull(retryDialog())
    }

    @Test
    fun aTripChangedToTheSameDestinationNeverStartsByItself() {
        val listener = resumedFrom(fromCar)
        stops = listOf("47.2000,5.0200")
        listener.onLocationUpdated(fix(47.1, 5.0))
        idle()
        verify(routing, never()).start()
        // The driver starts it.
        assertTrue(VoltTripResume.mayStart())
    }

    @Test
    fun anotherRouteChosenByTheDriverNeverStartsByItself() {
        val listener = resumedFrom(fromCar)
        VoltTripResume.onDriverChange()
        listener.onLocationUpdated(fix(47.1, 5.0))
        idle()
        verify(routing, never()).start()
    }

    @Test
    fun aChangedTripIsNotArmedAgainByARetry() {
        val a = screen()
        failedOn(a)
        VoltTripResume.tellsFailure(a)
        idle()
        stops = listOf("47.2000,5.0200")
        retryDialog()!!.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        assertFalse(VoltResumeStart.tryStart())
    }

    private fun charge() {
        val start = ChargeStart(20.0, 2.0, System.currentTimeMillis())
        VoltChargeStore.start(app, ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 120.0, start, 80.0))
    }

    @Test
    fun aRetryDuringAChargeNeverStartsTheGuidance() {
        val a = screen()
        failedOn(a)
        VoltTripResume.tellsFailure(a)
        idle()
        charge()
        retryDialog()!!.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        `when`(routing.isBuilt).thenReturn(true)
        assertFalse(VoltResumeStart.tryStart())
        idle()
        verify(routing, never()).start()
    }

    @Test
    fun aChargeLeftOpenKeepsTheGuidanceForTheDriver() {
        // Of no trip: the snapshot does not know it.
        prefs.edit(commit = true) { remove(KEY) }
        charge()
        prefs.edit(commit = true) { putString(KEY, trip.toJson()) }
        val listener = resumedFrom(fromCar)
        listener.onLocationUpdated(fix(47.1, 5.0))
        idle()
        verify(routing, never()).start()
        assertTrue(VoltTripResume.mayStart())
    }

    @Test
    fun aKeptRouteWithoutPlaceToStartFromWaitsForThePositionEvenKilledTwice() {
        val kept = trip.copy(status = TripSnapshot.Status.CANCELLED, guiding = false, lastLat = null, lastLon = null)
        prefs.edit(commit = true) { putString(KEY, kept.toJson()) }
        `when`(routing.restoreRoute()).thenReturn(false)
        start(screen())
        // Killed while waiting.
        VoltTripResume.useContextForTests(app)
        clearInvocations(app.locationHelper)
        start(screen())
        val listener = ArgumentCaptor.forClass(LocationListener::class.java)
        verify(app.locationHelper, atLeastOnce()).addListener(listener.capture() ?: NO_LISTENER)
        listener.value.onLocationUpdated(fix(47.1, 5.0))
        assertEquals(listOf(47.1 to 5.0), planned)
        assertEquals("trip-test", saved()?.tripId)
        // Kept, not under way: the driver starts.
        `when`(routing.isPlanning).thenReturn(true)
        `when`(routing.isBuilt).thenReturn(true)
        `when`(routing.startPoint).thenReturn(fromCar)
        listener.value.onLocationUpdated(fix(47.1, 5.0))
        idle()
        verify(routing, never()).start()
    }

    @Test
    fun turningTheScreenWhileWaitingForThePositionAsksNothingAgain() {
        prefs.edit(commit = true) { putString(KEY, trip.copy(lastLat = null, lastLon = null).toJson()) }
        `when`(routing.restoreRoute()).thenReturn(false)
        start(screen())
        tap(R.id.volt_resume_yes)
        val before = ShadowDialog.getLatestDialog()
        start(screen())
        assertSame(before, ShadowDialog.getLatestDialog())
        assertFalse(before.isShowing)
    }

    @Test
    fun aRouteBuiltAgainByThePreparationIsNotAFailure() {
        val a = screen()
        start(a)
        tap(R.id.volt_resume_yes)
        `when`(routing.isPlanning).thenReturn(true)
        VoltTripResume.onRouteFailed(ResultCodes.ROUTE_NOT_FOUND)
        VoltTripResume.tellsFailure(a)
        VoltTripResume.routeBuilding = { true }
        idle()
        assertTrue(VoltResumeStart.tryStart())
    }

    @Test
    fun aTripWithoutAnyPlaceToStartFromWaitsForThePosition() {
        prefs.edit(commit = true) { putString(KEY, trip.copy(lastLat = null, lastLon = null).toJson()) }
        `when`(routing.restoreRoute()).thenReturn(false)
        start(screen())
        tap(R.id.volt_resume_yes)
        assertTrue(planned.isEmpty())
        val listener = ArgumentCaptor.forClass(LocationListener::class.java)
        verify(app.locationHelper, atLeastOnce()).addListener(listener.capture() ?: NO_LISTENER)
        listener.value.onLocationUpdated(fix(47.1, 5.0, ageMs = 60_000))
        assertTrue(planned.isEmpty())
        listener.value.onLocationUpdated(fix(47.1, 5.0))
        assertEquals(listOf(47.1 to 5.0), planned)
        assertEquals("trip-test", saved()?.tripId)
    }

    @Test
    fun anOldPositionNeverErasesTheTrip() {
        SystemClock.setCurrentTimeMillis(HOUR_MS)
        // At the destination, an hour ago.
        fix(47.32, 5.04, ageMs = HOUR_MS / 2)
        start(screen())
        assertEquals(trip, saved())
    }

    @Test
    fun aVaguePositionNeverErasesTheTrip() {
        fix(47.32, 5.04).accuracy = 2_000f
        start(screen())
        assertEquals(trip, saved())
    }

    @Test
    fun aGoodPositionAtTheDestinationEndsTheTrip() {
        fix(47.32, 5.04).accuracy = 10f
        start(screen())
        assertNull(saved())
    }

    @Test
    fun aNewTripForgetsTheOldOneOnlyOnceConfirmed() {
        start(screen())
        tap(R.id.volt_resume_new)
        assertNotNull(saved())
        verify(routing, never()).deleteSavedRoute()
        tap(R.id.volt_resume_abandon)
        assertNull(saved())
        verify(routing).deleteSavedRoute()
        verify(routing, never()).restoreRoute()
    }

    @Test
    fun aScreenRebuiltUnderTheSheetOffersTheTripAgain() {
        start(screen())
        val first = ShadowDialog.getLatestDialog()
        start(screen())
        val second = ShadowDialog.getLatestDialog()
        assertTrue(first !== second && second.isShowing && !first.isShowing)
        assertEquals(trip, saved())
    }

    private companion object {
        const val KEY = "volt_trip_snapshot"
        const val HOUR_MS = 3_600_000L
        val NO_LISTENER = LocationListener { }
    }
}

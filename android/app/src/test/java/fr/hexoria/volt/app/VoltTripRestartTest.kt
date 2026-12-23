package fr.hexoria.volt.app

import android.location.Location
import android.os.Looper
import android.os.SystemClock
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.location.LocationListener
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.TripSnapshot
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.MockedStatic
import org.mockito.Mockito.atLeastOnce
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
        singleton = mockStatic(RoutingController::class.java)
        singleton.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        `when`(routing.hasSavedRoute()).thenReturn(true)
    }

    @After
    fun release() {
        ShadowDialog.getLatestDialog()?.dismiss()
        singleton.close()
        VoltTripResume.saveRoutePointsNow = nativeSave
        VoltTripResume.replaceStart = nativeStart
        VoltTripResume.mapHasPosition = nativePosition
        VoltTripResume.routeBuilding = nativeBuilding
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

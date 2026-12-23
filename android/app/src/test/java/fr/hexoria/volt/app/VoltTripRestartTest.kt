package fr.hexoria.volt.app

import android.location.Location
import android.os.Looper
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
import org.junit.After
import org.junit.Assert.assertEquals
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

    @Test
    fun aLateFirstPositionBecomesTheStart() {
        start(screen())
        tap(R.id.volt_resume_yes)
        val listener = ArgumentCaptor.forClass(LocationListener::class.java)
        verify(app.locationHelper, atLeastOnce()).addListener(listener.capture() ?: NO_LISTENER)
        // Organic Maps restored the trip's origin: no position yet.
        `when`(routing.isPlanning).thenReturn(true)
        `when`(routing.startPoint).thenReturn(MapObject.createMapObject(MapObject.POI, "Départ", "", 46.9, 4.8))
        val fix = Location("gps").apply {
            latitude = 47.1
            longitude = 5.01
        }
        listener.value.onLocationUpdated(fix)
        assertEquals(listOf(47.1 to 5.01), starts)
        verify(routing, times(1)).checkAndBuildRoute()
    }

    @Test
    fun aStartAlreadyAtThePositionIsLeftAlone() {
        start(screen())
        tap(R.id.volt_resume_yes)
        val listener = ArgumentCaptor.forClass(LocationListener::class.java)
        verify(app.locationHelper, atLeastOnce()).addListener(listener.capture() ?: NO_LISTENER)
        `when`(routing.isPlanning).thenReturn(true)
        `when`(routing.startPoint).thenReturn(MapObject.createMapObject(MapObject.MY_POSITION, "", "", 47.1, 5.0))
        listener.value.onLocationUpdated(Location("gps"))
        assertTrue(starts.isEmpty())
        verify(routing, never()).checkAndBuildRoute()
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
        val NO_LISTENER = LocationListener { }
    }
}

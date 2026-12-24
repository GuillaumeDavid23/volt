package fr.hexoria.volt.app.testers

import android.app.Activity
import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.BuildConfig
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.MapsReadiness
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltTripResume
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.TripSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Run on both test builds: testGoogleDebugUnitTest (private APK) and testGooglePlaytestUnitTest (Google Play). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltTesterWelcomeTest.ReadyApplication::class)
class VoltTesterWelcomeTest {
    /** Maps loaded, still without native code: the tester screen opens instead of the splash. */
    class ReadyApplication : VoltAppStartTest.NoCoreApplication() {
        private val ready = mock(MapsReadiness::class.java).also { `when`(it.isReady).thenReturn(true) }

        override fun getMapsReadiness(): MapsReadiness = ready
    }

    private val app: MwmApplication get() = RuntimeEnvironment.getApplication() as MwmApplication
    private val play = BuildConfig.VOLT_TESTERS_ALLOWED && !BuildConfig.VOLT_UPDATES_ALLOWED

    private fun screen(first: Boolean): VoltTesterActivity = Robolectric.buildActivity(
        VoltTesterActivity::class.java,
        Intent(app, VoltTesterActivity::class.java).putExtra(VoltTesterWelcome.EXTRA_FIRST_START, first),
    ).setup().get()

    @Test
    fun offeredOnceOnEveryTestBuild() {
        val map = Robolectric.buildActivity(Activity::class.java).get()
        assertTrue(VoltTesterWelcome.offer(map))
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(VoltTesterActivity::class.java.name, opened.component?.className)
        assertTrue(opened.getBooleanExtra(VoltTesterWelcome.EXTRA_FIRST_START, false))
        assertFalse(VoltTesterWelcome.offer(map))
    }

    @Test
    fun aTripInHandComesFirst() {
        val map = Robolectric.buildActivity(Activity::class.java).get()
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        VoltTripResume.useContextForTests(app)
        val trip = TripSnapshot(
            status = TripSnapshot.Status.DRIVING,
            destination = SavedStop(49.894, 2.296, "Amiens"),
            stops = emptyList(),
            vehicleId = null,
            routing = "car",
            lastLat = null,
            lastLon = null,
            socPercent = null,
            socOrigin = null,
            socTimeMs = null,
            remainingKm = null,
            remainingS = null,
            lastActivityMs = System.currentTimeMillis(),
            guiding = false,
            tripId = "trip",
        )
        prefs.edit(commit = true) { putString("volt_trip_snapshot", trip.toJson()) }
        VoltTripResume.useContextForTests(app)
        assertFalse(VoltTesterWelcome.offer(map))
        assertTrue(VoltTesterWelcome.due(app))
        prefs.edit(commit = true) { remove("volt_trip_snapshot") }
        assertTrue(VoltTesterWelcome.offer(map))
        VoltTripResume.useContextForTests(null)
    }

    @Test
    fun aTesterIsNotAskedAgain() {
        TesterStore(app).device = "d-1"
        assertFalse(VoltTesterWelcome.due(app))
    }

    @Test
    fun aRelativeWithoutACodeIsNotBlocked() {
        val activity = screen(first = true)
        val skip = activity.findViewById<View>(R.id.volt_testers_skip)
        assertEquals(View.VISIBLE, skip.visibility)
        skip.performClick()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.volt_testers_start).visibility)
        assertFalse(VoltTesters.enrolled(app))
        assertEquals(View.GONE, screen(first = false).findViewById<View>(R.id.volt_testers_skip).visibility)
    }

    @Test
    fun theUpdateRowNamesWhoInstalls() {
        TesterStore(app).device = "d-1"
        TesterStore(app).welcomed = true
        val row = screen(first = false).findViewById<View>(R.id.volt_home_updates)
        val expected = if (play) R.string.volt_testers_updates_play else R.string.volt_testers_updates_text
        assertEquals(app.getString(expected), row.findViewById<TextView>(android.R.id.summary).text)
    }
}

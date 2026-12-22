package fr.hexoria.volt.app.testers

import android.content.Intent
import android.view.View
import android.widget.TextView
import app.organicmaps.BuildConfig
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.MapsReadiness
import fr.hexoria.volt.app.VoltAppStartTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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
    fun offeredOnceAndOnlyOnThePlayBuild() {
        assertEquals(play, VoltTesterWelcome.due(app))
        VoltTesterWelcome.markSeen(app)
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

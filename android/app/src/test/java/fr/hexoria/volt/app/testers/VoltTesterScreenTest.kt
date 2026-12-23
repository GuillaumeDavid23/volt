package fr.hexoria.volt.app.testers

import android.content.Intent
import android.view.View
import android.widget.TextView
import app.organicmaps.BuildConfig
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.MapsReadiness
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.onboarding.VoltFirstRun
import fr.hexoria.volt.app.onboarding.VoltFirstRunActivity
import org.junit.Assert.assertEquals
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
@Config(sdk = [34], application = VoltTesterScreenTest.ReadyApplication::class)
class VoltTesterScreenTest {
    /** Maps loaded, still without native code: the tester screen opens instead of the splash. */
    class ReadyApplication : VoltAppStartTest.NoCoreApplication() {
        private val ready = mock(MapsReadiness::class.java).also { `when`(it.isReady).thenReturn(true) }

        override fun getMapsReadiness(): MapsReadiness = ready
    }

    private val app: MwmApplication get() = RuntimeEnvironment.getApplication() as MwmApplication
    private val play = BuildConfig.VOLT_TESTERS_ALLOWED && !BuildConfig.VOLT_UPDATES_ALLOWED

    private fun screen(first: Boolean): VoltTesterActivity = Robolectric.buildActivity(
        VoltTesterActivity::class.java,
        Intent(app, VoltTesterActivity::class.java).putExtra(VoltTesterActivity.EXTRA_FIRST_RUN, first),
    ).setup().get()

    @Test
    fun joiningFromTheFirstRunGoesBackToIt() {
        TesterStore(app).device = "d-1"
        val activity = screen(first = true)
        activity.findViewById<View>(R.id.volt_share_save).performClick()
        assertTrue(activity.isFinishing)
        assertTrue(TesterStore(app).welcomed)
    }

    @Test
    fun joiningFromALinkOnANewPhoneGoesOnWithTheFirstRun() {
        TesterStore(app).device = "d-1"
        val activity = screen(first = false)
        activity.findViewById<View>(R.id.volt_share_save).performClick()
        assertTrue(activity.isFinishing)
        val next = shadowOf(app).nextStartedActivity?.component?.className
        assertEquals(VoltFirstRunActivity::class.java.name, next)
    }

    @Test
    fun joiningOnAPhoneInUseShowsTheFirstSteps() {
        TesterStore(app).device = "d-1"
        VoltFirstRun.finish(app)
        val activity = screen(first = false)
        activity.findViewById<View>(R.id.volt_share_save).performClick()
        assertTrue(activity.findViewById<View>(R.id.volt_start_done).isShown)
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

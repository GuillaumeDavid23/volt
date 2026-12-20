package fr.hexoria.volt.app.telemetry

import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Alpha 5: short text first, details on demand, the server address under « Avancé ». */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltTelemetryScreenTest {
    private fun open(): VoltTelemetryFragment {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.MwmTheme)
        val fragment = VoltTelemetryFragment()
        activity.supportFragmentManager.beginTransaction().add(android.R.id.content, fragment).commitNow()
        return fragment
    }

    @Test
    fun detailsAreHiddenUntilAskedAndTheServerIsCollapsed() {
        assumeTrue(VoltTelemetryHost.allowed)
        val f = open()
        val text = f.findPreference<Preference>(VoltTelemetryFragment.KEY_DETAILS_TEXT)!!
        assertFalse(text.isVisible)
        f.findPreference<Preference>(VoltTelemetryFragment.KEY_DETAILS)!!.performClick()
        assertTrue(text.isVisible)
        val advanced = f.findPreference<PreferenceCategory>(VoltTelemetryFragment.KEY_ADVANCED)!!
        assertEquals(0, advanced.initialExpandedChildrenCount)
        assertTrue(advanced.findPreference<Preference>(VoltTelemetryFragment.KEY_URL) != null)
    }
}

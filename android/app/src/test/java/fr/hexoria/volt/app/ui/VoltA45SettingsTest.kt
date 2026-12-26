package fr.hexoria.volt.app.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import app.organicmaps.BuildConfig
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltDevTools
import fr.hexoria.volt.app.testers.TesterStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Alpha 4.5: map data attribution on the settings hub, development tools tied to the debug build. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltA45SettingsTest {
    class Prefs : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.prefs_main, requireArguments().getString("root"))
            VoltSettings.bind(
                this,
                object : VoltSettings.RoutingProfileSetting {
                    override fun get() = "fast"

                    override fun set(value: String) = Unit
                },
                FakeMapTheme(),
            )
        }
    }

    private fun open(root: String?): Prefs {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.MwmTheme)
        val fragment = Prefs().apply { arguments = Bundle().apply { putString("root", root) } }
        activity.supportFragmentManager.beginTransaction().add(android.R.id.content, fragment).commitNow()
        return fragment
    }

    @Test
    fun hubEndsWithTheMapDataAttribution() {
        val prefs = open(null)
        val attribution = prefs.findPreference<Preference>(VoltSettings.KEY_ATTRIBUTION)
        assertNotNull(attribution)
        val text = attribution!!.summary.toString()
        assertTrue(text, text.contains("OpenStreetMap") && text.contains("© Organic Maps"))
        val screen = prefs.preferenceScreen
        val last = (0 until screen.preferenceCount).map(screen::getPreference).maxBy { it.order }
        assertEquals(VoltSettings.KEY_ATTRIBUTION, last.key)
    }

    @Test
    fun nestedScreensHaveNoAttribution() {
        assertNull(open("volt_cat_privacy").findPreference<Preference>(VoltSettings.KEY_ATTRIBUTION))
    }

    @Test
    fun telemetryRowFollowsTheBuild() {
        val row = open("volt_cat_privacy").findPreference<Preference>("volt_test_telemetry")
        assertEquals(BuildConfig.VOLT_DEV_TOOLS, row != null)
    }

    @Test
    fun aboutScreenHasNoAttributionButTheHubHasOne() {
        assertNull(open("volt_cat_about").findPreference<Preference>(VoltSettings.KEY_ATTRIBUTION))
    }

    @Test
    fun testToolsSectionFollowsTheBuild() {
        val section = open("volt_cat_privacy").findPreference<Preference>(VoltSettings.KEY_TEST_TOOLS)
        assertEquals(BuildConfig.VOLT_TESTERS_ALLOWED, section != null)
    }

    /** The programme stays within reach after "Later": its row says so, and the texts name the way that exists. */
    @Test
    fun theInvitationIsFoundWhereTheTextsSay() {
        if (!BuildConfig.VOLT_TESTERS_ALLOWED) return
        val row = open("volt_cat_privacy").findPreference<Preference>("volt_testers")!!
        val ctx = row.context
        assertEquals(ctx.getString(R.string.volt_testers_entry_join), row.summary)
        val way = listOf(R.string.volt_cat_data_privacy, R.string.volt_testers_title).joinToString { ctx.getString(it) }
        assertTrue(way in ctx.getString(R.string.volt_data_denied))
        TesterStore(ctx).device = "d-1"
        val joined = open("volt_cat_privacy").findPreference<Preference>("volt_testers")!!
        assertEquals(ctx.getString(R.string.volt_testers_entry), joined.summary)
        // Withdrawn by the server: said here too, for a phone that refuses notifications.
        TesterStore(ctx).accessEnded = true
        val ended = open("volt_cat_privacy").findPreference<Preference>("volt_testers")!!
        assertEquals(ctx.getString(R.string.volt_access_ended_tester), ended.summary)
    }

    @Test
    fun developmentToolsOnlyInDebugBuilds() {
        assertEquals(BuildConfig.DEBUG, VoltDevTools.enabled)
    }
}

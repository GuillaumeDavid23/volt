package fr.hexoria.volt.app.ui

import android.app.Application
import android.os.Bundle
import android.view.ContextThemeWrapper
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceManager
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import androidx.preference.TwoStatePreference
import app.organicmaps.R
import app.organicmaps.downloader.DownloaderActivity
import app.organicmaps.sdk.MapTheme
import fr.hexoria.volt.app.VehicleAppearanceActivity
import fr.hexoria.volt.app.VoltVehicleActivity
import fr.hexoria.volt.app.alerts.VoltAlertsFragment
import fr.hexoria.volt.app.obd.ObdSetupActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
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

/**
 * Interaction and persistence of the settings hub: a preference moved into a category sub-screen still
 * writes the same key of the default SharedPreferences and reads it back on the next start, and the
 * VoltNav rows open their screens. Callbacks bound by SettingsPrefsFragment need the native core and
 * are covered by SettingsTreeTest (keys found in the whole tree), not here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SettingsInteractionTest {
    private val ctx = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.MwmTheme)
    private val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)

    @Before
    fun clear() {
        prefs.edit().clear().commit()
    }

    private fun tree(): PreferenceScreen = PreferenceManager(ctx).inflateFromResource(ctx, R.xml.prefs_main, null)

    private fun key(res: Int) = ctx.getString(res)

    @Test
    fun switchesInSubScreensPersistAndAreReadBack() {
        listOf(R.string.pref_keep_screen_on, R.string.pref_auto_zoom, R.string.pref_3d).map(::key).forEach { k ->
            val before = tree().findPreference<TwoStatePreference>(k)
            assertNotNull(k, before)
            val old = before!!.isChecked
            before.performClick()
            assertEquals(k, !old, prefs.getBoolean(k, old))
            assertEquals("$k after restart", !old, tree().findPreference<TwoStatePreference>(k)!!.isChecked)
            before.performClick()
            assertEquals("$k toggled back", old, prefs.getBoolean(k, !old))
        }
    }

    @Test
    fun listValueInSubScreenPersistsAndIsReadBack() {
        val k = key(R.string.pref_power_management)
        val list = tree().findPreference<ListPreference>(k)
        assertNotNull(k, list)
        val values = list!!.entryValues
        val chosen = values.last().toString()
        assertNotEquals(values.first().toString(), chosen)
        list.value = chosen
        assertEquals(chosen, prefs.getString(k, null))
        assertEquals(chosen, tree().findPreference<ListPreference>(k)!!.value)
    }

    private class FakeRoutingProfile(var value: String) : VoltSettings.RoutingProfileSetting {
        override fun get() = value

        override fun set(value: String) {
            this.value = value
        }
    }

    private fun boundHub(
        routingProfile: VoltSettings.RoutingProfileSetting,
        mapTheme: VoltSettings.MapThemeSetting = FakeMapTheme(),
    ): HubFragment {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).also {
            it.get().setTheme(R.style.MwmTheme)
        }.setup().get()
        val hub = HubFragment()
        activity.supportFragmentManager.beginTransaction().add(android.R.id.content, hub).commitNow()
        VoltSettings.bind(hub, routingProfile, mapTheme)
        return hub
    }

    /** Tapping « Map theme » closed the app: the layout of the dialogs asked for styles its theme did not have. */
    @Test
    fun aListOfTheSettingsOpensWithItsTitleAndChoices() {
        val hub = boundHub(FakeRoutingProfile("fast"))
        val list = hub.findPreference<ListPreference>("volt_map_theme")!!
        hub.onDisplayPreferenceDialog(list)
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(dialog.isShowing)
        assertEquals(list.title, dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)!!.text)
        assertEquals(list.entries.size, dialog.listView.adapter.count)
    }

    /** The same theme, for the dialogs built without Material's own builder: a title with an icon, a text, buttons. */
    @Test
    @Config(qualifiers = "night")
    fun aPlainDialogOpensByNight() {
        boundHub(FakeRoutingProfile("fast")).requireActivity().let {
            AlertDialog.Builder(it).setTitle("Title").setIcon(R.drawable.ic_volt_category_charging)
                .setMessage("Text").setPositiveButton("OK", null).show()
        }
        assertTrue(ShadowDialog.getLatestDialog().isShowing)
    }

    private fun rows(group: PreferenceGroup): List<Preference> = (0 until group.preferenceCount).flatMap {
        val pref = group.getPreference(it)
        listOf(pref) + if (pref is PreferenceGroup) rows(pref) else emptyList()
    }

    /** A list whose dialog cannot be drawn, or a row leading nowhere, closes the app: every one is opened. */
    @Test
    fun everyListOpensAndEveryLinkLeadsToAScreen() {
        val hub = boundHub(FakeRoutingProfile("fast"))
        val all = rows(hub.preferenceScreen)
        // The values of the light or dark mode come from the engine, not loaded here.
        val lists = all.filterIsInstance<ListPreference>().filter { it.key != key(R.string.pref_map_appearance) }
        assertTrue("${lists.size} lists", lists.size > 4)
        lists.forEach { list ->
            hub.onDisplayPreferenceDialog(list)
            ShadowLooper.idleMainLooper()
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            assertTrue(list.key, dialog.isShowing)
            assertEquals(list.key, list.entries.size, dialog.listView.adapter.count)
            dialog.dismiss()
            ShadowLooper.idleMainLooper()
        }
        val packages = hub.requireContext().packageManager
        val screens = all.mapNotNull { it.intent?.component }
        assertTrue("${screens.size} screens", screens.size > 10)
        screens.forEach { assertEquals(it.className, packages.getActivityInfo(it, 0).name) }
    }

    @Test
    fun experimentalRoutingSwitchWritesTheProfileTheRouterReads() {
        val setting = FakeRoutingProfile("fast")
        val hub = boundHub(setting)
        val engine = hub.findPreference<SwitchPreferenceCompat>("volt_route_engine2")!!
        val profile = hub.findPreference<ListPreference>("volt_route_profile")!!
        assertFalse("Alpha 1 engine by default", engine.isChecked)
        assertFalse(profile.isEnabled)

        engine.performClick()
        assertTrue(engine.isChecked)
        assertEquals("intelligent", setting.value)

        profile.callChangeListener("comfort")
        assertEquals("comfort", setting.value)

        profile.value = "comfort"
        engine.performClick()
        assertEquals("fast", setting.value)

        val reopened = boundHub(FakeRoutingProfile("economic"))
        assertTrue(reopened.findPreference<SwitchPreferenceCompat>("volt_route_engine2")!!.isChecked)
        assertEquals("economic", reopened.findPreference<ListPreference>("volt_route_profile")!!.value)
    }

    @Test
    fun mapThemeIsTheOneOfTheNativeEngine() {
        val setting = FakeMapTheme(MapTheme.Graphite)
        val theme = boundHub(FakeRoutingProfile("fast"), setting).findPreference<ListPreference>("volt_map_theme")!!
        assertEquals(MapTheme.entries.map { it.name }, theme.entryValues.map { it.toString() })
        assertEquals("Graphite", theme.value)

        theme.callChangeListener("Nature")
        assertEquals(MapTheme.Nature, setting.value)
    }

    @Test
    fun voltRowsOpenTheirScreens() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).also {
            it.get().setTheme(R.style.MwmTheme)
        }.setup().get()
        val hub = HubFragment()
        activity.supportFragmentManager.beginTransaction().add(android.R.id.content, hub).commitNow()
        VoltSettings.bind(hub, FakeRoutingProfile("fast"), FakeMapTheme())

        fun target(key: String) = hub.findPreference<Preference>(key)!!.intent?.component?.className
        assertEquals(VoltVehicleActivity::class.java.name, target("volt_vehicle"))
        assertEquals("no adapter yet: the guided setup", ObdSetupActivity::class.java.name, target("volt_obd"))
        assertEquals(VoltVehicleActivity::class.java.name, target("volt_charging"))
        assertEquals(VehicleAppearanceActivity::class.java.name, target("volt_nav_appearance"))
        assertEquals(VoltAboutActivity::class.java.name, target("volt_about"))
        assertEquals(DownloaderActivity::class.java.name, target("volt_manage_maps"))
        assertNotNull(hub.findPreference<Preference>("volt_system_notifications")!!.intent)
        val sections = listOf("volt_vehicle", "volt_charging").map {
            hub.findPreference<Preference>(it)!!.intent!!.getStringExtra("volt_section")
        }
        assertEquals(
            listOf(VoltVehicleActivity.Section.VEHICLE, VoltVehicleActivity.Section.CHARGING).map { it.name },
            sections,
        )
    }

    /** Paired while the settings stay open: the next tap opens the screen of the adapter, not the setup again. */
    @Test
    fun aPairedAdapterOpensItsOwnScreen() {
        val row = boundHub(FakeRoutingProfile("fast")).findPreference<Preference>("volt_obd")!!
        prefs.edit().putString("volt_obd_address", "00:00:00:00:00:00").commit()
        row.performClick()
        assertEquals(VoltVehicleActivity.Section.OBD.name, row.intent!!.getStringExtra("volt_section"))
    }

    /** « Choisir en détail » gives its place to the details, which stay there after a rotation. */
    @Test
    fun alertDetailsOpenInPlace() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        val activity = controller.setup().get()
        val alerts = VoltAlertsFragment()
        activity.supportFragmentManager.beginTransaction().add(android.R.id.content, alerts).commitNow()
        val details = VoltAlertsFragment.DETAILS.map { alerts.findPreference<Preference>(it)!! }
        val more = alerts.findPreference<Preference>(VoltAlertsFragment.KEY_MORE)!!
        assertTrue(details.none { it.isVisible })
        more.performClick()
        assertTrue(details.all { it.isVisible })
        assertFalse(more.isVisible)
        val saved = Bundle().also(alerts::onSaveInstanceState)
        assertTrue(saved.getBoolean(VoltAlertsFragment.KEY_MORE))
    }

    class HubFragment : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.prefs_main, rootKey)
        }
    }
}

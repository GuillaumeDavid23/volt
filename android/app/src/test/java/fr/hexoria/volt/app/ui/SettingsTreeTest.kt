package fr.hexoria.volt.app.ui

import android.app.Application
import android.view.ContextThemeWrapper
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceManager
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import app.organicmaps.R
import fr.hexoria.volt.app.alerts.VoltAlertsFragment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Non-regression of the settings hub: every preference of the former flat screen is still in the
 * tree, under the screen the hub promises, so SettingsPrefsFragment and VoltSettings still bind
 * their callbacks, values and visibility rules (they look keys up in the whole tree).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SettingsTreeTest {
    private lateinit var tree: PreferenceScreen
    private val ctx = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.MwmTheme)

    @Before
    fun inflate() {
        tree = PreferenceManager(ctx).inflateFromResource(ctx, R.xml.prefs_main, null)
    }

    private fun key(res: Int) = ctx.getString(res)

    private fun all(group: PreferenceGroup): List<Preference> = (0 until group.preferenceCount).flatMap {
        val pref = group.getPreference(it)
        listOf(pref) + if (pref is PreferenceGroup) all(pref) else emptyList()
    }

    /**
     * Keys of the upstream screen before the redesign, minus pref_help and pref_information (now About) and
     * pref_osm_profile (no OpenStreetMap editor, privacy audit P1).
     */
    private val formerKeys = listOf(
        R.string.pref_3d, R.string.pref_3d_buildings, R.string.pref_auto_night_in_navigation, R.string.pref_auto_zoom,
        R.string.pref_autodownload, R.string.pref_bg_tiles_screen, R.string.pref_bookmarks_backup,
        R.string.pref_bookmarks_text_placement, R.string.pref_emulate_bad_external_storage,
        R.string.pref_enable_logging, R.string.pref_keep_screen_on, R.string.pref_large_fonts_size,
        R.string.pref_map_appearance, R.string.pref_map_locale, R.string.pref_munits,
        R.string.pref_play_services, R.string.pref_power_management,
        R.string.pref_search_history,
        R.string.pref_show_downloaded_regions, R.string.pref_show_on_lock_screen, R.string.pref_show_zoom_buttons,
        R.string.pref_storage, R.string.pref_transliteration, R.string.pref_tts_screen, R.string.pref_use_mobile_data,
        R.string.prefs_routing,
    ).map(::key) + listOf("volt_nav_appearance", "volt_vehicle")

    /** Keys VoltSettings binds an intent to. */
    private val voltKeys = listOf(
        "volt_vehicle",
        "volt_obd",
        "volt_charging",
        "volt_nav_appearance",
        "volt_about",
        "volt_manage_maps",
        "volt_system_notifications",
        // Integration of PR #6 (voice) and PR #10 (driving alerts) into the UI 2.0 hub.
        "volt_nav_voice",
        "volt_nav_alerts",
    )

    @Test
    fun everyFormerPreferenceIsStillThere() {
        val missing = formerKeys.filter { tree.findPreference<Preference>(it) == null }
        assertTrue("Missing after the redesign: $missing", missing.isEmpty())
    }

    @Test
    fun everyBoundVoltEntryExists() {
        voltKeys.forEach { assertNotNull(it, tree.findPreference<Preference>(it)) }
    }

    @Test
    fun hasNoOpenStreetMapAccount() {
        assertNull(tree.findPreference<Preference>(key(R.string.pref_osm_profile)))
    }

    @Test
    fun onlineWeatherIsAPrivacyChoiceOnByDefault() {
        val privacy = tree.findPreference<PreferenceScreen>("volt_cat_privacy")!!
        val weather = privacy.findPreference<SwitchPreferenceCompat>("volt_weather_online")
        assertNotNull(weather)
        assertTrue(weather!!.summary.toString().contains("MET Norway"))
    }

    @Test
    fun privacyPolicyOpensTheVoltNavPage() {
        val privacy = tree.findPreference<PreferenceScreen>("volt_cat_privacy")!!
        val policy = privacy.findPreference<Preference>("volt_privacy_policy")
        assertEquals("https://volt.hexoria.fr/confidentialite", policy!!.intent!!.data.toString())
    }

    @Test
    fun keysAreUnique() {
        val keys = all(tree).mapNotNull { it.key }
        assertEquals(keys.groupBy { it }.filterValues { it.size > 1 }.keys, emptySet<String>())
    }

    @Test
    fun preferencesLandInThePromisedCategory() {
        mapOf(
            "volt_cat_navigation" to listOf(R.string.prefs_routing),
            "volt_cat_voice" to listOf(R.string.pref_tts_screen),
            "volt_cat_display" to
                listOf(R.string.pref_map_appearance, R.string.pref_3d_buildings, R.string.pref_large_fonts_size),
            "volt_cat_privacy" to listOf(R.string.pref_play_services, R.string.pref_search_history),
            "volt_adv_guidance" to listOf(R.string.pref_auto_zoom, R.string.pref_3d),
            "volt_adv_map" to listOf(R.string.pref_munits, R.string.pref_map_locale),
            "volt_adv_downloads" to listOf(R.string.pref_storage, R.string.pref_autodownload),
            "volt_adv_phone" to listOf(R.string.pref_keep_screen_on, R.string.pref_show_on_lock_screen),
        ).forEach { (screenKey, prefs) ->
            val screen = tree.findPreference<PreferenceScreen>(screenKey)
            assertNotNull(screenKey, screen)
            prefs.forEach { assertNotNull("${key(it)} in $screenKey", screen!!.findPreference<Preference>(key(it))) }
        }
        mapOf(
            "volt_cat_garage" to listOf("volt_garage", "volt_vehicle", "volt_obd", "volt_nav_appearance"),
            "volt_cat_navigation" to listOf("volt_avoid_areas", "volt_charge_wishes"),
            "volt_cat_voice" to listOf("volt_nav_alerts"),
            "volt_cat_display" to listOf("volt_nearby_maps", "volt_map_theme"),
            "volt_cat_privacy" to
                listOf("volt_privacy_policy", "volt_delete_my_data", "volt_weather_online", "volt_online_search"),
            "volt_cat_about" to listOf("volt_about", "volt_crash_reports", "volt_testers", "volt_update_center"),
            "volt_adv_guidance" to listOf("volt_vehicle_size", "volt_energy_coloring"),
            "volt_adv_downloads" to listOf("volt_places", "volt_manage_maps", "volt_charging"),
            "volt_adv_trying" to
                listOf("volt_route_engine2", "volt_route_profile", "volt_nav_voice", "volt_test_telemetry"),
        ).forEach { (screenKey, keys) ->
            val screen = tree.findPreference<PreferenceScreen>(screenKey)!!
            keys.forEach { assertNotNull("$it in $screenKey", screen.findPreference<Preference>(it)) }
        }
    }

    /** Five everyday subjects, the help, then everything else. */
    @Test
    fun hubHasSevenEntries() {
        val top = (0 until tree.preferenceCount).map { tree.getPreference(it).key }
        assertEquals(
            listOf(
                "volt_cat_garage",
                "volt_cat_navigation",
                "volt_cat_voice",
                "volt_cat_display",
                "volt_cat_privacy",
                "volt_cat_about",
                "volt_cat_advanced",
            ),
            top,
        )
    }

    @Test
    fun everyCategoryScreenHasATitle() {
        all(tree).filterIsInstance<PreferenceScreen>().forEach {
            assertTrue("${it.key} has no title", !it.title.isNullOrBlank())
        }
    }

    /** A screen is read in one look: few rows, each with its name and at most one short sentence. */
    @Test
    @Config(qualifiers = "fr")
    fun everyScreenStaysShort() {
        (all(tree).filterIsInstance<PreferenceScreen>().filter { it.preferenceCount > 0 } + tree).forEach { screen ->
            val rows = (0 until screen.preferenceCount).map(screen::getPreference).filter { it.isVisible }
            assertTrue("${screen.key}: ${rows.size} rows", rows.size <= 7)
            rows.forEach {
                assertTrue("${it.key} has no title", !it.title.isNullOrBlank())
                assertTrue("${it.key}: ${it.title}", it.title!!.length <= 40)
            }
        }
        val hub = (0 until tree.preferenceCount).map(tree::getPreference)
        hub.forEach {
            assertNotNull("${it.key} has no picture", it.icon)
            assertTrue("${it.key}: ${it.summary}", it.summary!!.length in 1..50)
        }
    }

    /** The alerts: one switch per kind, the details only when asked for. */
    @Test
    fun alertsShowOneSwitchPerKind() {
        val alerts = PreferenceManager(ctx).inflateFromResource(ctx, R.xml.volt_prefs_alerts, null)
        val rows = (0 until alerts.preferenceCount).map(alerts::getPreference)
        assertEquals(
            listOf(
                "volt_alerts_enabled",
                "volt_assist_zones",
                "volt_assist_overspeed_voice",
                "volt_motorway_areas",
                "volt_traffic_enabled",
                VoltAlertsFragment.KEY_MORE,
            ),
            rows.filter { it.isVisible }.map { it.key },
        )
        assertEquals(VoltAlertsFragment.DETAILS, rows.filter { !it.isVisible }.map { it.key })
    }
}

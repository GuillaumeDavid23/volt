package fr.hexoria.volt.app.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import app.organicmaps.BuildConfig
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltDevTools
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.testers.TesterStore
import fr.hexoria.volt.ev.garage.BatterySpec
import fr.hexoria.volt.ev.garage.FuelSpec
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        val row = open("volt_adv_trying").findPreference<Preference>("volt_test_telemetry")
        assertEquals(BuildConfig.VOLT_DEV_TOOLS, row != null)
    }

    @Test
    fun aboutScreenHasNoAttributionButTheHubHasOne() {
        assertNull(open("volt_cat_about").findPreference<Preference>(VoltSettings.KEY_ATTRIBUTION))
    }

    /** The programme stays within reach after "Later": its row says so, and the texts name the way that exists. */
    @Test
    fun theInvitationIsFoundWhereTheTextsSay() {
        if (!BuildConfig.VOLT_TESTERS_ALLOWED) return
        val row = open("volt_cat_about").findPreference<Preference>("volt_testers")!!
        val ctx = row.context
        assertEquals(ctx.getString(R.string.volt_testers_entry_join), row.summary)
        val screens = listOf(R.string.volt_cat_about_support, R.string.volt_testers_title)
        val way = screens.joinToString { ctx.getString(it) }
        assertTrue(way in ctx.getString(R.string.volt_data_denied))
        TesterStore(ctx).device = "d-1"
        val joined = open("volt_cat_about").findPreference<Preference>("volt_testers")!!
        assertEquals(ctx.getString(R.string.volt_testers_entry), joined.summary)
        // Withdrawn by the server: said here too, for a phone that refuses notifications.
        TesterStore(ctx).accessEnded = true
        val ended = open("volt_cat_about").findPreference<Preference>("volt_testers")!!
        assertEquals(ctx.getString(R.string.volt_access_ended_tester), ended.summary)
    }

    /** « Mes recharges » only for a car that plugs in; a petrol car reads its own words. */
    @Test
    fun rowsFollowTheCarOfTheGarage() {
        val hub = open(null)
        val ctx = hub.requireContext()
        val wishes = hub.findPreference<Preference>("volt_charge_wishes")!!
        val level = hub.findPreference<Preference>("volt_vehicle")!!

        fun drive(powertrain: Powertrain) {
            val car = GarageVehicle(
                id = "t",
                name = "Test",
                powertrain = powertrain,
                battery = BatterySpec(usableKwh = null).takeIf { powertrain.hasBattery },
                fuel = FuelSpec(FuelType.SP95).takeIf { powertrain.burnsFuel },
            )
            VoltGarage.update(ctx) { it.put(car).select("t") }
            VoltSettings.showVehicle(hub)
        }
        drive(Powertrain.ELECTRIC)
        assertTrue(wishes.isVisible)
        assertEquals(ctx.getString(R.string.volt_set_vehicle_note), level.summary)
        drive(Powertrain.PETROL)
        assertFalse(wishes.isVisible)
        assertEquals(ctx.getString(R.string.volt_set_fuel_note), level.summary)
    }

    @Test
    fun developmentToolsOnlyInDebugBuilds() {
        assertEquals(BuildConfig.DEBUG, VoltDevTools.enabled)
    }
}

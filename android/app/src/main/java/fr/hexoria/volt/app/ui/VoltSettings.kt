package fr.hexoria.volt.app.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import app.organicmaps.BuildConfig
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.downloader.DownloaderActivity
import app.organicmaps.sdk.MapTheme
import app.organicmaps.sdk.util.Config
import fr.hexoria.volt.app.VehicleAppearanceActivity
import fr.hexoria.volt.app.VoltAvoidAreasActivity
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageActivity
import fr.hexoria.volt.app.VoltSetup
import fr.hexoria.volt.app.VoltVehicleActivity
import fr.hexoria.volt.app.VoltVehicleSizeActivity
import fr.hexoria.volt.app.VoltWeather
import fr.hexoria.volt.app.alerts.VoltAlertsActivity
import fr.hexoria.volt.app.diagnostics.VoltDiagnostics
import fr.hexoria.volt.app.maps.VoltNearbyMapsActivity
import fr.hexoria.volt.app.obd.ObdSetupActivity
import fr.hexoria.volt.app.places.VoltPlacesActivity
import fr.hexoria.volt.app.telemetry.VoltTelemetryActivity
import fr.hexoria.volt.app.testers.TesterStore
import fr.hexoria.volt.app.testers.VoltDataDeletion
import fr.hexoria.volt.app.testers.VoltProfileActivity
import fr.hexoria.volt.app.testers.VoltSuspension
import fr.hexoria.volt.app.testers.VoltTesterActivity
import fr.hexoria.volt.app.testers.VoltTesters
import fr.hexoria.volt.app.update.VoltUpdatesActivity
import fr.hexoria.volt.app.updates.VoltUpdateCenterActivity
import fr.hexoria.volt.app.voice.VoiceSettingsActivity
import fr.hexoria.volt.ev.routing.NavigationProfile

/** Wires the VoltNav rows of the settings hub (res/xml/prefs_main.xml) to their screens. */
object VoltSettings {
    /** Where the routing profile lives: the C++ setting read by the router, or a fake in JVM tests. */
    interface RoutingProfileSetting {
        fun get(): String

        fun set(value: String)
    }

    private object NativeRoutingProfile : RoutingProfileSetting {
        override fun get(): String = Config.getVoltNavigationProfile()

        override fun set(value: String) = Config.setVoltNavigationProfile(value)
    }

    /** Where the colours of the map live: the setting of the native engine, or a fake in JVM tests. */
    interface MapThemeSetting {
        fun get(): MapTheme

        fun set(value: MapTheme)
    }

    private class NativeMapTheme(private val context: Context) : MapThemeSetting {
        override fun get(): MapTheme = MapTheme.get()

        // The map of the phone is not drawn behind the settings, the one of the car is.
        override fun set(value: MapTheme) =
            MapTheme.set(value, MwmApplication.from(context).displayManager.isCarDisplayUsed)
    }

    @JvmStatic
    @JvmOverloads
    fun bind(
        fragment: PreferenceFragmentCompat,
        routingProfile: RoutingProfileSetting = NativeRoutingProfile,
        mapTheme: MapThemeSetting = NativeMapTheme(fragment.requireContext()),
    ) {
        val context = fragment.requireContext()
        val intents = mapOf(
            "volt_garage" to VoltGarageActivity.intent(context),
            "volt_trip_feedback" to fr.hexoria.volt.app.VoltTripFeedbackActivity.intent(context),
            "volt_vehicle" to VoltVehicleActivity.intent(context, VoltVehicleActivity.Section.VEHICLE),
            "volt_obd" to obdScreen(context),
            "volt_charging" to VoltVehicleActivity.intent(context, VoltVehicleActivity.Section.CHARGING),
            "volt_nav_appearance" to Intent(context, VehicleAppearanceActivity::class.java),
            "volt_nav_voice" to Intent(context, VoiceSettingsActivity::class.java),
            "volt_nav_alerts" to Intent(context, VoltAlertsActivity::class.java),
            "volt_about" to Intent(context, VoltAboutActivity::class.java),
            "volt_nearby_maps" to VoltNearbyMapsActivity.intent(context),
            "volt_places" to VoltPlacesActivity.intent(context),
            "volt_avoid_areas" to VoltAvoidAreasActivity.intent(context),
            "volt_vehicle_size" to VoltVehicleSizeActivity.intent(context),
            "volt_manage_maps" to Intent(context, DownloaderActivity::class.java),
            "volt_system_notifications" to notificationSettings(context.packageName),
            "volt_test_telemetry" to VoltTelemetryActivity.intent(context),
            "volt_profile" to VoltProfileActivity.intent(context),
            "volt_testers" to VoltTesterActivity.intent(context),
            "volt_updates" to VoltUpdatesActivity.intent(context),
            "volt_update_center" to VoltUpdateCenterActivity.intent(context),
        )
        intents.forEach { (key, intent) ->
            fragment.findPreference<Preference>(key)?.intent = intent
        }
        fragment.findPreference<Preference>("volt_crash_reports")?.setOnPreferenceClickListener {
            VoltDiagnostics.share(fragment.requireActivity())
            true
        }
        fragment.findPreference<Preference>("volt_delete_my_data")?.setOnPreferenceClickListener {
            VoltDataDeletion.ask(fragment.requireActivity())
            true
        }
        // Read at each tap: the adapter may have been paired since the screen was drawn.
        fragment.findPreference<Preference>("volt_obd")?.setOnPreferenceClickListener {
            it.intent = obdScreen(it.context)
            false
        }
        fragment.findPreference<Preference>("volt_charge_wishes")?.setOnPreferenceClickListener {
            VoltGarage.selected(it.context)?.let { car -> VoltChargeChoiceDialog.show(fragment.requireActivity(), car) }
            true
        }
        showVehicle(fragment)
        bindRoutingProfile(fragment, routingProfile)
        bindMapTheme(fragment, mapTheme)
        val weather = fragment.findPreference<SwitchPreferenceCompat>(VoltWeather.KEY_ONLINE)
        weather?.setOnPreferenceChangeListener { pref, on ->
            VoltWeather.onOnlineChanged(pref.context, on as Boolean)
            true
        }
        // The raw telemetry screen (server, token) is a development tool: only debug builds declare it.
        if (!BuildConfig.VOLT_DEV_TOOLS) remove(fragment, "volt_test_telemetry")
        bindAccess(fragment)
        // An enrolled tester chooses what is shared, level by level, on the programme's own screen.
        if (VoltTesters.enrolled(context)) remove(fragment, "volt_test_telemetry")
        // Private updates likewise: a public build is updated by its store only.
        if (!BuildConfig.VOLT_UPDATES_ALLOWED) remove(fragment, "volt_updates")
        addAttribution(fragment)
    }

    /** Rows that depend on the car of the day, read again on return from the garage. */
    @JvmStatic
    fun showVehicle(fragment: PreferenceFragmentCompat) {
        val powertrain = VoltGarage.selected(fragment.requireContext())?.powertrain
        fragment.findPreference<Preference>("volt_charge_wishes")?.isVisible = powertrain?.hasBattery == true
        val fuelOnly = powertrain?.hasBattery == false
        fragment.findPreference<Preference>("volt_vehicle")?.apply {
            setTitle(if (fuelOnly) R.string.volt_a6_vehicle_title else R.string.volt_vehicle_title)
            setSummary(if (fuelOnly) R.string.volt_set_fuel_note else R.string.volt_set_vehicle_note)
        }
    }

    /** The guided setup first, the screen of the adapter once there is one. */
    private fun obdScreen(context: Context): Intent = if (VoltSetup.obdAddress(context) == null) {
        ObdSetupActivity.intent(context)
    } else {
        VoltVehicleActivity.intent(context, VoltVehicleActivity.Section.OBD)
    }

    /** « My profile » and the testers' programme: who is known here, or what became of the access. */
    private fun bindAccess(fragment: PreferenceFragmentCompat) {
        val context = fragment.requireContext()
        if (!VoltTesters.allowed) listOf("volt_profile", "volt_testers").forEach { remove(fragment, it) }
        if (!VoltTesters.tester(context)) {
            fragment.findPreference<Preference>("volt_testers")?.setSummary(R.string.volt_testers_entry_join)
        }
        if (TesterStore(context).run { accessEnded && withdrawals.isEmpty() }) {
            fragment.findPreference<Preference>(VoltSuspension.endedRow(context))
                ?.setSummary(VoltSuspension.endedTitle(context))
        }
        TesterStore(context).user?.username?.takeIf { VoltTesters.active(context) }?.let {
            fragment.findPreference<Preference>("volt_profile")?.summary =
                context.getString(R.string.volt_profile_entry_named, it)
        }
    }

    /** Key of the map data attribution at the end of the settings hub. */
    const val KEY_ATTRIBUTION = "volt_attribution"

    private fun remove(fragment: PreferenceFragmentCompat, key: String) {
        val pref = fragment.findPreference<Preference>(key) ?: return
        pref.parent?.removePreference(pref)
    }

    /**
     * « Map data © OpenStreetMap contributors and © Organic Maps » at the end of the hub (licence of the map files),
     * opening About, where both have their links. Only on the hub itself, not on the nested screens.
     */
    private fun addAttribution(fragment: PreferenceFragmentCompat) {
        val screen = fragment.preferenceScreen ?: return
        // The hub is the root screen (no key); nested screens have one.
        if (screen.key != null || screen.findPreference<Preference>("volt_about") == null) return
        if (screen.findPreference<Preference>(KEY_ATTRIBUTION) != null) return
        val context = fragment.requireContext()
        screen.addPreference(
            Preference(context).apply {
                key = KEY_ATTRIBUTION
                layoutResource = R.layout.volt_preference_attribution
                summary = context.getString(R.string.volt_garage_a45_attribution)
                isPersistent = false
                order = Int.MAX_VALUE
                intent = Intent(context, VoltAboutActivity::class.java)
            },
        )
    }

    /**
     * Experimental routing switch. The C++ setting read by the router is the only state: off writes
     * "fast" (the Alpha 1 engine), on writes the chosen experimental profile.
     */
    private fun bindRoutingProfile(fragment: PreferenceFragmentCompat, setting: RoutingProfileSetting) {
        val engine = fragment.findPreference<SwitchPreferenceCompat>("volt_route_engine2") ?: return
        val profile = fragment.findPreference<ListPreference>("volt_route_profile") ?: return
        val current = NavigationProfile.fromSettings(setting.get())
        val experimental = current in NavigationProfile.EXPERIMENTAL
        profile.value = (if (experimental) current else NavigationProfile.EXPERIMENTAL.first()).settingsValue
        engine.isChecked = experimental
        engine.setOnPreferenceChangeListener { _, on ->
            setting.set(if (on == true) profile.value else NavigationProfile.FAST.settingsValue)
            true
        }
        profile.setOnPreferenceChangeListener { _, value ->
            setting.set(value as String)
            true
        }
    }

    /** Colours of the map, whatever the day, night or automatic appearance chosen below. */
    private fun bindMapTheme(fragment: PreferenceFragmentCompat, setting: MapThemeSetting) {
        val row = fragment.findPreference<ListPreference>("volt_map_theme") ?: return
        val names = mapOf(
            MapTheme.Clarte to R.string.volt_map_theme_clarte,
            MapTheme.Graphite to R.string.volt_map_theme_graphite,
            MapTheme.Nature to R.string.volt_map_theme_nature,
        )
        row.entries = names.values.map(fragment::getString).toTypedArray()
        row.entryValues = names.keys.map { it.name }.toTypedArray()
        row.value = setting.get().name
        row.setOnPreferenceChangeListener { _, value ->
            setting.set(MapTheme.valueOf(value as String))
            true
        }
    }

    private fun notificationSettings(packageName: String): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.fromParts("package", packageName, null),
            )
        }
}

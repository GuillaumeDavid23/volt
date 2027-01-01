package fr.hexoria.volt.app.alerts

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import app.organicmaps.R
import fr.hexoria.volt.app.ui.VoltSettingsCards
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.announce.DriverAnnouncements

/**
 * Settings > Driving alerts. Also reachable from Android's notification settings of the app ("Additional settings
 * in the app"), through the NOTIFICATION_PREFERENCES intent filter.
 */
class VoltAlertsActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltAlertsFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_alerts_title
}

class VoltAlertsFragment : PreferenceFragmentCompat() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.volt_prefs_alerts, rootKey)
        findPreference<Preference>(DrivingAlertPrefs.KEY_ENABLED)?.setOnPreferenceChangeListener { _, value ->
            if (value == false) DrivingAlertCenter.onDisabled(requireContext())
            true
        }
        findPreference<Preference>(KEY_MORE)?.setOnPreferenceClickListener {
            showDetails()
            true
        }
        if (savedInstanceState?.getBoolean(KEY_MORE) == true) showDetails()
    }

    /** The row that opens the details gives its place to them. */
    private fun showDetails() {
        findPreference<Preference>(KEY_MORE)?.isVisible = false
        DETAILS.forEach { findPreference<Preference>(it)?.isVisible = true }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_MORE, findPreference<Preference>(KEY_MORE)?.isVisible == false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        VoltSettingsCards.install(this)
    }

    override fun onResume() {
        super.onResume()
        // Alerts speak only through the VoltNav voice queue; without it, say so instead of offering a dead switch.
        val voice = findPreference<Preference>(DrivingAlertPrefs.KEY_VOICE) ?: return
        if (!DriverAnnouncements.available) {
            voice.isSelectable = false
            voice.setSummary(R.string.volt_alerts_voice_unavailable)
        }
    }

    companion object {
        const val KEY_MORE = "volt_alerts_more"
        val DETAILS = listOf("volt_alerts_more_battery", "volt_alerts_more_road", "volt_alerts_more_traffic")
    }
}

package fr.hexoria.volt.app.alerts

import android.os.Bundle
import androidx.fragment.app.Fragment
import androidx.preference.PreferenceFragmentCompat
import app.organicmaps.R
import app.organicmaps.base.BaseToolbarActivity

/**
 * Settings > Driving alerts. Also reachable from Android's notification settings of the app ("Additional settings
 * in the app"), through the NOTIFICATION_PREFERENCES intent filter.
 */
class VoltAlertsActivity : BaseToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltAlertsFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_alerts_title
}

class VoltAlertsFragment : PreferenceFragmentCompat() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.volt_prefs_alerts, rootKey)
    }
}

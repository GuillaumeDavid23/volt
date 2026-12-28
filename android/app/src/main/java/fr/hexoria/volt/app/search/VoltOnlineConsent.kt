package fr.hexoria.volt.app.search

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.LayoutInflater
import android.widget.TextView
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.R
import app.organicmaps.sdk.util.ConnectionState
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.ev.search.ConsentState
import fr.hexoria.volt.ev.search.OnlineSearchConsent

/**
 * The online search question (docs/volt/ONLINE_SEARCH.md), asked once. Nothing leaves the phone before « Activer »;
 * « Rester hors ligne » or closing the question keeps the search offline, and it is never asked again.
 */
object VoltOnlineConsent {
    const val KEY_ASKED = "volt_online_search_asked"

    /** Asks if it is the time; [onEnabled] runs after « Activer », to send the search under way. */
    @JvmStatic
    fun askIfDue(activity: Activity, query: String, guiding: Boolean, onEnabled: Runnable): Boolean {
        val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
        val state = ConsentState(
            asked = prefs.getBoolean(KEY_ASKED, false),
            enabled = VoltOnlineSearch.isEnabled(activity),
            configured = VoltOnlineSearch.isConfigured(activity),
            serviceReady = VoltOnlineSearch.isServiceReady(activity),
            online = ConnectionState.INSTANCE.isConnected,
            guiding = guiding,
        )
        // The answer serves a later search: the question and the sending wait for it.
        if (state.enabled || !state.asked) VoltOnlineSearch.probeIfDue(activity)
        if (!OnlineSearchConsent.shouldAsk(query, state)) return false
        // Marked before showing: a question closed by any means is not asked again.
        prefs.edit { putBoolean(KEY_ASKED, true) }
        val view = LayoutInflater.from(activity).inflate(R.layout.volt_online_search_consent, null)
        view.findViewById<TextView>(R.id.volt_online_consent_policy).setOnClickListener {
            val url = activity.getString(R.string.volt_privacy_policy_url)
            runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.volt_online_consent_title)
            .setView(view)
            .setPositiveButton(R.string.volt_online_consent_enable) { _, _ ->
                VoltOnlineSearch.setEnabled(activity, true)
                onEnabled.run()
            }
            .setNegativeButton(R.string.volt_online_consent_stay_offline) { _, _ ->
                VoltOnlineSearch.setEnabled(activity, false)
            }
            .show()
        return true
    }
}

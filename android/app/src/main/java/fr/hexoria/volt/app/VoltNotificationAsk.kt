package fr.hexoria.volt.app

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager

/**
 * The system question « Autoriser VoltNav à vous envoyer des notifications ? » is refused once for all: guidance, a
 * recording or a download do not ask again. The user changes their mind in the settings (ui.VoltSettings).
 */
object VoltNotificationAsk {
    private const val KEY_REFUSED = "volt_notifications_refused"

    @JvmStatic
    fun allowed(context: Context): Boolean =
        !PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_REFUSED, false)

    @JvmStatic
    fun onAnswer(context: Context, granted: Boolean) =
        PreferenceManager.getDefaultSharedPreferences(context).edit { putBoolean(KEY_REFUSED, !granted) }
}

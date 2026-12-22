package fr.hexoria.volt.app.testers

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.telemetry.TelemetryHttp
import fr.hexoria.volt.app.telemetry.TelemetryPrefs
import java.net.HttpURLConnection

/**
 * Réglages > Confidentialité > Supprimer mes données (docs/volt/GOOGLE_PLAY_DATA_SAFETY.md). A tester's data goes from
 * the servers at once; a phone outside the programme has none there, and says so instead of pretending to delete.
 */
object VoltDataDeletion {
    /** The same request without the app; the address declared to Google Play. */
    const val PAGE_URL = "https://volt.hexoria.fr/suppression-donnees"

    internal enum class Case { NONE, ENDED, TESTER, TELEMETRY }

    internal fun case(activity: Activity): Case = when {
        // A development phone that sends measurements with a token typed by hand, outside the programme.
        !VoltTesters.enrolled(activity) ->
            if (TelemetryPrefs(activity).deviceToken.isEmpty()) Case.NONE else Case.TELEMETRY

        VoltTesters.active(activity) -> Case.TESTER

        else -> Case.ENDED
    }

    fun ask(activity: Activity) {
        val case = case(activity)
        val message = when (case) {
            Case.NONE -> R.string.volt_delete_data_none
            Case.ENDED -> R.string.volt_delete_data_ended
            Case.TESTER -> R.string.volt_delete_data_tester
            Case.TELEMETRY -> R.string.volt_delete_data_telemetry
        }
        MaterialAlertDialogBuilder(activity).setTitle(R.string.volt_delete_data_title).setMessage(message).apply {
            if (case == Case.TESTER || case == Case.TELEMETRY) {
                setPositiveButton(R.string.volt_delete_data_accept) { _, _ -> erase(activity, case) }
                if (case == Case.TESTER) {
                    setNeutralButton(R.string.volt_delete_data_telemetry_only) { _, _ ->
                        VoltTesters.eraseTelemetry(activity) { finished(activity, it) }
                    }
                }
            } else {
                setPositiveButton(R.string.volt_delete_data_page) { _, _ -> openPage(activity) }
                setNeutralButton(R.string.volt_delete_data_phone) { _, _ -> openAndroidSettings(activity) }
            }
            setNegativeButton(android.R.string.cancel, null)
        }.show()
    }

    private fun erase(activity: Activity, case: Case) {
        if (case == Case.TESTER) return VoltTesters.eraseAll(activity) { finished(activity, it) }
        val prefs = TelemetryPrefs(activity.applicationContext)
        VoltTesters.background({
            TelemetryHttp.deleteMyData(prefs.serverUrl, prefs.deviceToken) == HttpURLConnection.HTTP_OK
        }) { finished(activity, it) }
    }

    private fun finished(activity: Activity, erased: Boolean) {
        when {
            erased -> Toast.makeText(activity, R.string.volt_delete_data_done, Toast.LENGTH_LONG).show()

            activity.isFinishing || activity.isDestroyed -> Unit

            else ->
                MaterialAlertDialogBuilder(activity)
                    .setMessage(R.string.volt_delete_data_failed)
                    .setPositiveButton(R.string.volt_delete_data_page) { _, _ -> openPage(activity) }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
        }
    }

    fun openPage(activity: Activity) = open(activity, Intent(Intent.ACTION_VIEW, Uri.parse(PAGE_URL)))

    private fun openAndroidSettings(activity: Activity) = open(
        activity,
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)),
    )

    private fun open(activity: Activity, intent: Intent) = try {
        activity.startActivity(intent)
    } catch (@Suppress("SwallowedException") e: ActivityNotFoundException) {
        Toast.makeText(activity, PAGE_URL, Toast.LENGTH_LONG).show()
    }
}

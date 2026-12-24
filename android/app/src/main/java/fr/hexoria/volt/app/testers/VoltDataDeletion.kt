package fr.hexoria.volt.app.testers

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.telemetry.TelemetryHttp
import fr.hexoria.volt.app.telemetry.TelemetryPrefs
import fr.hexoria.volt.app.telemetry.VoltTelemetryHost
import java.net.HttpURLConnection

/**
 * Réglages > Confidentialité > Supprimer mes données (docs/volt/GOOGLE_PLAY_DATA_SAFETY.md). A tester's data goes from
 * the servers at once; a phone outside the programme has none there, and says so instead of pretending to delete.
 */
object VoltDataDeletion {
    /** The same request without the app; the address declared to Google Play. */
    const val PAGE_URL = "https://volt.hexoria.fr/suppression-donnees"

    /** Written in full wherever the page is offered: the page may be away, or no browser may open it. */
    const val CONTACT = "contact@hexoria.fr"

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
            Case.NONE, Case.ENDED -> R.string.volt_delete_data_none
            Case.TESTER -> R.string.volt_delete_data_tester
            Case.TELEMETRY -> R.string.volt_delete_data_telemetry
        }
        if (case == Case.ENDED || (case == Case.NONE && TesterStore(activity).oldRequest)) return onThePage(activity)
        MaterialAlertDialogBuilder(
            activity,
        ).setTitle(R.string.volt_delete_data_title).setMessage(activity.getString(message, CONTACT)).apply {
            if (case == Case.TESTER || case == Case.TELEMETRY) {
                setPositiveButton(R.string.volt_delete_data_accept) { _, _ -> erase(activity, case) }
                if (case == Case.TESTER) {
                    setNeutralButton(R.string.volt_delete_data_telemetry_only) { _, _ ->
                        VoltTesters.eraseTelemetry(activity) { finished(activity, activity, it) }
                    }
                }
            } else {
                setPositiveButton(R.string.volt_delete_data_page) { _, _ -> openPage(activity) }
                setNeutralButton(R.string.volt_delete_data_phone) { _, _ -> openAndroidSettings(activity) }
            }
            setNegativeButton(android.R.string.cancel, null)
        }.show()
    }

    /** The app cannot ask any more: the page, or a message. [closed]: once the user chose. */
    fun onThePage(activity: Activity, closed: () -> Unit = {}) {
        val asked = TesterStore(activity).run { oldRequest || withdrawals.isNotEmpty() }
        val text = if (asked) R.string.volt_withdraw_unknown else R.string.volt_delete_data_ended
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.volt_delete_data_title)
            .setMessage(activity.getString(text, CONTACT))
            .setPositiveButton(R.string.volt_delete_data_page) { _, _ -> openPage(activity) }
            .setNeutralButton(R.string.volt_delete_data_mail) { _, _ -> write(activity) }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { closed() }
            .show()
    }

    private fun erase(activity: Activity, case: Case) {
        if (case == Case.TESTER) return VoltTesters.eraseAll(activity) { finished(activity, activity, it) }
        val prefs = TelemetryPrefs(activity.applicationContext)
        prefs.consent = prefs.consent.copy(enabled = false)
        VoltTelemetryHost.apply()
        VoltTesters.background({
            TelemetryHttp.deleteMyData(prefs.serverUrl, prefs.deviceToken) == HttpURLConnection.HTTP_OK
        }) { finished(activity, activity, it, waiting = R.string.volt_delete_data_failed) }
    }

    /**
     * Says what is done: [done] once the server confirmed, else that this phone has stopped and the server has not
     * answered yet. [activity] may be gone: then a toast.
     */
    fun finished(
        context: Context,
        activity: Activity?,
        confirmed: Boolean,
        done: Int = R.string.volt_delete_data_done,
        waiting: Int = R.string.volt_withdraw_waiting,
    ) {
        val app = context.applicationContext
        val gone = activity == null || activity.isFinishing || activity.isDestroyed
        when {
            confirmed -> Toast.makeText(app, done, Toast.LENGTH_LONG).show()

            gone -> Toast.makeText(app, app.getString(waiting, CONTACT), Toast.LENGTH_LONG).show()

            // Refused, not away: asking again would change nothing.
            VoltTesters.enrolled(app) && !VoltTesters.active(app) -> onThePage(activity)

            else ->
                MaterialAlertDialogBuilder(activity)
                    .setMessage(app.getString(waiting, CONTACT))
                    .setPositiveButton(android.R.string.ok, null)
                    .setNeutralButton(R.string.volt_delete_data_mail) { _, _ -> write(activity) }
                    .show()
        }
    }

    private fun openPage(activity: Activity) = openLink(activity, PAGE_URL)

    /** A page of the site; without a browser, its address and the contact are shown instead. */
    fun openLink(activity: Activity, url: String) =
        open(activity, Intent(Intent.ACTION_VIEW, Uri.parse(url)), "$url\n$CONTACT")

    fun write(activity: Activity) = open(
        activity,
        Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$CONTACT"))
            .putExtra(Intent.EXTRA_SUBJECT, activity.getString(R.string.volt_delete_data_title)),
        CONTACT,
    )

    private fun openAndroidSettings(activity: Activity) = open(
        activity,
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)),
        CONTACT,
    )

    private fun open(activity: Activity, intent: Intent, otherwise: String) = try {
        activity.startActivity(intent)
    } catch (@Suppress("SwallowedException") e: ActivityNotFoundException) {
        Toast.makeText(activity, otherwise, Toast.LENGTH_LONG).show()
    }
}

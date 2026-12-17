package fr.hexoria.volt.app.telemetry

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.telemetry.LocationPrecision
import fr.hexoria.volt.ev.telemetry.TelemetryConsent
import java.text.DateFormat
import java.util.Date

/** Settings > Privacy > Test telemetry: consent, precise-location opt-in, server, deletion. Test builds only. */
class VoltTelemetryActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltTelemetryFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_telemetry_title

    companion object {
        fun intent(context: Context): Intent = Intent(context, VoltTelemetryActivity::class.java)
    }
}

@Suppress("TooManyFunctions")
class VoltTelemetryFragment : PreferenceFragmentCompat() {
    private lateinit var prefs: TelemetryPrefs

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val ctx = requireContext()
        prefs = TelemetryPrefs(ctx)
        preferenceManager.sharedPreferencesName = PREFS_NAME
        val screen = preferenceManager.createPreferenceScreen(ctx)
        preferenceScreen = screen

        screen.addPreference(
            Preference(ctx).apply {
                isSelectable = false
                isIconSpaceReserved = false
                val explain = R.string.volt_telemetry_explain
                setSummary(if (VoltTelemetryHost.allowed) explain else R.string.volt_telemetry_unavailable)
            },
        )
        if (!VoltTelemetryHost.allowed) return

        addConsent(screen)
        addServer(screen)
        addData(screen)
    }

    private fun addConsent(screen: androidx.preference.PreferenceScreen) {
        val ctx = screen.context
        screen.addPreference(
            SwitchPreferenceCompat(ctx).apply {
                key = KEY_ENABLED
                setTitle(R.string.volt_telemetry_enable)
                setSummaryOff(R.string.volt_telemetry_enable_off)
                setSummaryOn(R.string.volt_telemetry_enable_on)
                setDefaultValue(false)
                isIconSpaceReserved = false
                setOnPreferenceChangeListener { _, value -> onEnabled(value == true) }
            },
        )
        screen.addPreference(
            ListPreference(ctx).apply {
                key = KEY_LOCATION
                setTitle(R.string.volt_telemetry_location)
                entries = arrayOf(
                    getString(R.string.volt_telemetry_location_none),
                    getString(R.string.volt_telemetry_location_coarse),
                    getString(R.string.volt_telemetry_location_precise),
                )
                entryValues = LocationPrecision.entries.map { it.name }.toTypedArray()
                setDefaultValue(LocationPrecision.COARSE.name)
                summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
                isIconSpaceReserved = false
                setOnPreferenceChangeListener { pref, value -> onLocation(pref as ListPreference, value as String) }
            },
        )
    }

    private fun addServer(screen: androidx.preference.PreferenceScreen) {
        val ctx = screen.context
        val server = PreferenceCategory(ctx).apply {
            setTitle(R.string.volt_telemetry_server)
            isIconSpaceReserved = false
        }
        screen.addPreference(server)
        server.addPreference(
            EditTextPreference(ctx).apply {
                key = KEY_URL
                setTitle(R.string.volt_telemetry_url)
                dialogMessage = getString(R.string.volt_telemetry_url_hint)
                summaryProvider = Preference.SummaryProvider<EditTextPreference> {
                    it.text?.takeIf(String::isNotEmpty) ?: getString(R.string.volt_telemetry_not_set)
                }
                setOnBindEditTextListener { it.inputType = InputType.TYPE_TEXT_VARIATION_URI }
                setOnPreferenceChangeListener { _, value ->
                    val ok = value.toString().isEmpty() || TelemetryHttp.validUrl(value.toString().trim())
                    if (!ok) toast(R.string.volt_telemetry_url_https)
                    ok
                }
                isIconSpaceReserved = false
            },
        )
        server.addPreference(
            EditTextPreference(ctx).apply {
                key = KEY_TOKEN
                setTitle(R.string.volt_telemetry_token)
                dialogMessage = getString(R.string.volt_telemetry_token_hint)
                summaryProvider = Preference.SummaryProvider<EditTextPreference> {
                    val set = !it.text.isNullOrEmpty()
                    getString(if (set) R.string.volt_telemetry_token_set else R.string.volt_telemetry_not_set)
                }
                setOnBindEditTextListener {
                    it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                    it.setText("")
                }
                isIconSpaceReserved = false
            },
        )
        server.addPreference(action(R.string.volt_telemetry_check, null) { checkServer() })
        server.addPreference(action(R.string.volt_telemetry_upload_now, KEY_STATUS) { uploadNow() })
    }

    private fun addData(screen: androidx.preference.PreferenceScreen) {
        val data = PreferenceCategory(screen.context).apply {
            setTitle(R.string.volt_telemetry_data)
            isIconSpaceReserved = false
        }
        screen.addPreference(data)
        data.addPreference(
            action(R.string.volt_telemetry_delete, null) { confirmDelete() }.apply {
                setSummary(R.string.volt_telemetry_delete_summary)
            },
        )
        data.addPreference(
            action(R.string.volt_telemetry_reset_id, null) { resetId() }.apply {
                setSummary(R.string.volt_telemetry_reset_id_summary)
            },
        )
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun action(title: Int, key: String?, onClick: () -> Unit) = Preference(requireContext()).apply {
        this.key = key
        setTitle(title)
        isPersistent = false
        isIconSpaceReserved = false
        setOnPreferenceClickListener {
            onClick()
            true
        }
    }

    private fun onEnabled(on: Boolean): Boolean {
        if (!on) {
            prefs.consent = prefs.consent.copy(enabled = false)
            VoltTelemetryHost.apply()
            return true
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.volt_telemetry_consent_title)
            .setMessage(R.string.volt_telemetry_consent_message)
            .setPositiveButton(R.string.volt_telemetry_consent_accept) { _, _ ->
                prefs.consent = TelemetryConsent(
                    enabled = true,
                    location = prefs.consent.location,
                    grantedAtMs = System.currentTimeMillis(),
                )
                findPreference<SwitchPreferenceCompat>(KEY_ENABLED)?.isChecked = true
                VoltTelemetryHost.apply()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        return false // checked only after the dialog
    }

    private fun onLocation(pref: ListPreference, value: String): Boolean {
        val precision = LocationPrecision.valueOf(value)
        if (precision != LocationPrecision.PRECISE) {
            prefs.consent = prefs.consent.copy(location = precision)
            if (prefs.consent.enabled) VoltTelemetryHost.apply()
            return true
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.volt_telemetry_precise_title)
            .setMessage(R.string.volt_telemetry_precise_message)
            .setPositiveButton(R.string.volt_telemetry_precise_accept) { _, _ ->
                pref.value = value
                prefs.consent = prefs.consent.copy(location = LocationPrecision.PRECISE)
                if (prefs.consent.enabled) VoltTelemetryHost.apply()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        return false
    }

    private fun background(work: () -> Int, done: (Int) -> Unit) {
        Thread({
            val r = work()
            activity?.runOnUiThread { if (isAdded) done(r) }
        }, "volt-telemetry-ui").start()
    }

    private fun checkServer() {
        background({ TelemetryHttp.check(prefs.serverUrl, prefs.deviceToken) }) { code ->
            toast(
                when (code) {
                    HTTP_OK -> R.string.volt_telemetry_check_ok
                    HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> R.string.volt_telemetry_check_token
                    else -> R.string.volt_telemetry_check_unreachable
                },
            )
        }
    }

    private fun uploadNow() {
        VoltTelemetryHost.uploadNow { refreshStatus() }
    }

    private fun confirmDelete() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.volt_telemetry_delete)
            .setMessage(R.string.volt_telemetry_delete_confirm)
            .setPositiveButton(R.string.volt_telemetry_delete_accept) { _, _ ->
                background({ TelemetryHttp.deleteMyData(prefs.serverUrl, prefs.deviceToken) }) { code ->
                    toast(
                        if (code ==
                            HTTP_OK
                        ) {
                            R.string.volt_telemetry_deleted
                        } else {
                            R.string.volt_telemetry_check_unreachable
                        },
                    )
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun resetId() {
        prefs.resetSalt()
        if (prefs.consent.enabled) VoltTelemetryHost.apply()
        toast(R.string.volt_telemetry_reset_done)
    }

    private fun refreshStatus() {
        val status = findPreference<Preference>(KEY_STATUS) ?: return
        val last = prefs.lastUpload.split(' ')
        val whenText = last.getOrNull(1)?.toLongOrNull()?.let {
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))
        }
        status.summary = getString(
            R.string.volt_telemetry_status,
            VoltTelemetryHost.pendingBytes() / KB,
            whenText ?: getString(R.string.volt_telemetry_never),
            last.getOrNull(0).orEmpty(),
        )
    }

    private fun toast(text: Int) = Toast.makeText(requireContext(), text, Toast.LENGTH_LONG).show()

    private companion object {
        const val PREFS_NAME = "volt_test_telemetry"
        const val KEY_ENABLED = "enabled"
        const val KEY_LOCATION = "location"
        const val KEY_URL = "server_url"
        const val KEY_TOKEN = "device_token"
        const val KEY_STATUS = "status"
        const val HTTP_OK = 200
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
        const val KB = 1024
    }
}

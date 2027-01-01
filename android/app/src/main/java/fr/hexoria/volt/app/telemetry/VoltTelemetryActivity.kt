package fr.hexoria.volt.app.telemetry

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.ui.VoltForm
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.telemetry.CrashSendOutcome
import fr.hexoria.volt.ev.telemetry.LocationPrecision
import fr.hexoria.volt.ev.telemetry.TelemetryConsent
import java.text.DateFormat
import java.util.Date

/**
 * Settings > Privacy > Test telemetry. Test builds only. Turning it on is one switch: the server address is built into
 * test APKs, so the tester pastes the device token once, the app checks it, then shows the consent (with the separate
 * crash-report consent). The status line says what was sent, when, and what went wrong.
 */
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
                val explain = R.string.volt_telemetry_explain_short
                setSummary(if (VoltTelemetryHost.allowed) explain else R.string.volt_telemetry_unavailable)
            },
        )
        if (!VoltTelemetryHost.allowed) return
        addDetails(screen)

        screen.addPreference(
            Preference(ctx).apply {
                key = KEY_STATUS
                setTitle(R.string.volt_telemetry_status_title)
                isIconSpaceReserved = false
                isPersistent = false
                setOnPreferenceClickListener {
                    refreshStatus()
                    true
                }
            },
        )
        addConsent(screen)
        addCrashReports(screen)
        addServer(screen)
        addData(screen)
    }

    private fun addConsent(screen: PreferenceScreen) {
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

    private fun addCrashReports(screen: PreferenceScreen) {
        val ctx = screen.context
        screen.addPreference(
            SwitchPreferenceCompat(ctx).apply {
                key = KEY_CRASH
                setTitle(R.string.volt_telemetry_crash)
                setSummary(R.string.volt_telemetry_crash_summary)
                isPersistent = false
                isChecked = prefs.crashReports
                isIconSpaceReserved = false
                setOnPreferenceChangeListener { _, value -> onCrashReports(value == true) }
            },
        )
        screen.addPreference(action(R.string.volt_telemetry_crash_send_old, KEY_CRASH_OLD) { confirmSendOld() })
    }

    /** What is sent, kept behind one tap: the screen opens on the short text and the switches. */
    private fun addDetails(screen: PreferenceScreen) {
        val ctx = screen.context
        val full = Preference(ctx).apply {
            key = KEY_DETAILS_TEXT
            isSelectable = false
            isIconSpaceReserved = false
            isVisible = false
            setSummary(R.string.volt_telemetry_explain)
        }
        screen.addPreference(
            Preference(ctx).apply {
                key = KEY_DETAILS
                setTitle(SHOW_DETAILS)
                isIconSpaceReserved = false
                isPersistent = false
                setOnPreferenceClickListener {
                    full.isVisible = !full.isVisible
                    setTitle(if (full.isVisible) R.string.volt_telemetry_details_hide else SHOW_DETAILS)
                    true
                }
            },
        )
        screen.addPreference(full)
    }

    private fun addServer(screen: PreferenceScreen) {
        val ctx = screen.context
        // Under « Avancé »: the test builds already hold the address and the testers rarely change it.
        val server = PreferenceCategory(ctx).apply {
            key = KEY_ADVANCED
            setTitle(R.string.volt_telemetry_advanced)
            isIconSpaceReserved = false
            initialExpandedChildrenCount = 0
        }
        screen.addPreference(server)
        server.addPreference(
            EditTextPreference(ctx).apply {
                key = KEY_URL
                setTitle(R.string.volt_telemetry_url)
                dialogMessage = getString(R.string.volt_telemetry_url_hint)
                summaryProvider = Preference.SummaryProvider<EditTextPreference> {
                    prefs.serverUrl.ifEmpty { getString(R.string.volt_telemetry_not_set) }
                }
                setOnBindEditTextListener {
                    it.inputType = InputType.TYPE_TEXT_VARIATION_URI
                    it.setText(prefs.serverUrl)
                }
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
                // Kept encrypted (SecretBox), so never written by the preference itself.
                isPersistent = false
                text = prefs.deviceToken
                setOnPreferenceChangeListener { _, value ->
                    prefs.deviceToken = value as String
                    true
                }
                isIconSpaceReserved = false
            },
        )
        server.addPreference(action(R.string.volt_telemetry_check, null) { checkServer() })
        server.addPreference(action(R.string.volt_telemetry_upload_now, null) { uploadNow() })
    }

    private fun addData(screen: PreferenceScreen) {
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

    // ---- turning it on: token, check, consent ------------------------------------------------------------------

    private fun onEnabled(on: Boolean): Boolean {
        if (!on) {
            prefs.consent = prefs.consent.copy(enabled = false)
            VoltTelemetryHost.apply()
            refreshStatus()
            return true
        }
        if (prefs.deviceToken.isEmpty()) askToken { checkThenConsent() } else checkThenConsent()
        return false // checked only once the consent is given
    }

    private fun askToken(then: () -> Unit) {
        val form = VoltForm.column(requireContext())
        val secret = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        val input = VoltForm.bare(requireContext(), secret, getString(R.string.volt_telemetry_token))
        form.addView(input)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.volt_telemetry_token)
            .setMessage(R.string.volt_telemetry_token_hint)
            .setView(form)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val token = input.text.toString().trim()
                if (token.isNotEmpty()) {
                    prefs.deviceToken = token
                    findPreference<EditTextPreference>(KEY_TOKEN)?.text = token
                    then()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun checkThenConsent() {
        background({ TelemetryHttp.check(prefs.serverUrl, prefs.deviceToken) }) { code ->
            when (code) {
                HTTP_OK -> showConsent()

                HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> {
                    toast(R.string.volt_telemetry_check_token)
                    askToken { checkThenConsent() }
                }

                // No network now: data waits on the phone, nothing depends on the server.
                else -> MaterialAlertDialogBuilder(requireContext())
                    .setMessage(R.string.volt_telemetry_offline_enable)
                    .setPositiveButton(R.string.volt_telemetry_consent_accept) { _, _ -> showConsent() }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
    }

    private fun showConsent() {
        val ctx = requireContext()
        val crash = CheckBox(ctx).apply {
            setText(R.string.volt_telemetry_crash_consent)
            isChecked = false
        }
        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(ctx).apply { setText(R.string.volt_telemetry_consent_message) })
            addView(crash)
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_telemetry_consent_title)
            .setView(padded(body))
            .setPositiveButton(R.string.volt_telemetry_consent_accept) { _, _ ->
                prefs.consent = TelemetryConsent(
                    enabled = true,
                    location = prefs.consent.location,
                    grantedAtMs = System.currentTimeMillis(),
                )
                if (crash.isChecked) setCrashReports(true)
                findPreference<SwitchPreferenceCompat>(KEY_ENABLED)?.isChecked = true
                VoltTelemetryHost.apply()
                refreshStatus()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun padded(view: android.view.View) = LinearLayout(requireContext()).apply {
        val pad = (PAD_DP * resources.displayMetrics.density).toInt()
        setPadding(pad, pad / 2, pad, 0)
        addView(view)
    }

    // ---- crash reports -------------------------------------------------------------------------------------------

    private fun onCrashReports(on: Boolean): Boolean {
        if (!on) {
            setCrashReports(false)
            return true
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.volt_telemetry_crash)
            .setMessage(R.string.volt_telemetry_crash_consent)
            .setPositiveButton(R.string.volt_telemetry_consent_accept) { _, _ -> setCrashReports(true) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        return false
    }

    private fun setCrashReports(on: Boolean) {
        prefs.crashReports = on
        findPreference<SwitchPreferenceCompat>(KEY_CRASH)?.isChecked = on
        refreshStatus()
    }

    private fun confirmSendOld() {
        if (!prefs.consent.enabled) return toast(R.string.volt_telemetry_crash_need_on)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.volt_telemetry_crash_send_old)
            .setMessage(R.string.volt_telemetry_crash_send_old_confirm)
            .setPositiveButton(R.string.volt_telemetry_crash_send_accept) { _, _ ->
                VoltTelemetryHost.sendExistingCrashReports { outcome ->
                    if (!isAdded) return@sendExistingCrashReports
                    Toast.makeText(requireContext(), crashText(outcome), Toast.LENGTH_LONG).show()
                    refreshStatus()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---- other actions -------------------------------------------------------------------------------------------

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

    private fun <T> background(work: () -> T, done: (T) -> Unit) {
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
        if (!prefs.consent.enabled) return toast(R.string.volt_telemetry_crash_need_on)
        VoltTelemetryHost.uploadNow { if (isAdded) refreshStatus() }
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

    // ---- status --------------------------------------------------------------------------------------------------

    private fun refreshStatus() {
        val ctx = context?.applicationContext ?: return
        background({ VoltTelemetryHost.status(ctx) }) { s ->
            findPreference<Preference>(KEY_STATUS)?.summary = statusText(s)
            findPreference<Preference>(KEY_CRASH_OLD)?.summary =
                (s.olderReports + s.pendingReports).let {
                    resources.getQuantityString(R.plurals.volt_telemetry_crash_send_old_summary, it, it)
                }
        }
    }

    private fun statusText(s: VoltTelemetryHost.Status): String {
        val lines = mutableListOf<String>()
        lines += getString(if (s.running) R.string.volt_telemetry_state_on else R.string.volt_telemetry_state_off)
        val last = if (s.lastOkMs > 0) format(s.lastOkMs) else getString(R.string.volt_telemetry_never)
        lines += getString(R.string.volt_telemetry_state_last_ok, last)
        lines += resources.getQuantityString(
            R.plurals.volt_telemetry_state_pending,
            s.pendingReports,
            s.pendingBytes / KB,
            s.pendingReports,
        )
        if (s.lastError.isNotEmpty()) lines += errorText(s.lastError)
        s.lastCrash?.let { lines += getString(R.string.volt_telemetry_crash_last, crashText(it)) }
        return lines.joinToString("\n")
    }

    /** « No new report », « 2 reports received », « Report received, trace missing », « Sending to retry ». */
    private fun crashText(outcome: CrashSendOutcome): String = when (outcome.state) {
        CrashSendOutcome.State.NO_NEW_REPORT -> getString(R.string.volt_telemetry_crash_none_new)

        CrashSendOutcome.State.RECEIVED ->
            resources.getQuantityString(R.plurals.volt_telemetry_crash_received, outcome.received, outcome.received)

        CrashSendOutcome.State.RECEIVED_TRACE_MISSING -> resources.getQuantityString(
            R.plurals.volt_telemetry_crash_trace_missing,
            outcome.receivedWithoutTrace,
            outcome.receivedWithoutTrace,
        )

        CrashSendOutcome.State.RETRY_LATER -> getString(R.string.volt_telemetry_crash_retry)
    }

    private fun errorText(code: String): String = getString(
        when (code.toIntOrNull()) {
            TelemetryHttp.NO_NETWORK -> R.string.volt_telemetry_error_network
            HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> R.string.volt_telemetry_error_token
            HTTP_TOO_MANY -> R.string.volt_telemetry_error_rate
            else -> R.string.volt_telemetry_error_server
        },
        code,
    )

    private fun format(ms: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ms))

    private fun toast(text: Int) = Toast.makeText(requireContext(), text, Toast.LENGTH_LONG).show()

    internal companion object {
        const val PREFS_NAME = "volt_test_telemetry"
        const val KEY_ENABLED = "enabled"
        const val KEY_LOCATION = "location"
        const val KEY_URL = "server_url"
        const val KEY_TOKEN = "device_token"
        const val KEY_STATUS = "status"
        const val KEY_CRASH = "crash_reports_switch"
        const val KEY_CRASH_OLD = "crash_reports_old"
        const val KEY_DETAILS = "details"
        val SHOW_DETAILS = R.string.volt_telemetry_details_show
        const val KEY_DETAILS_TEXT = "details_text"
        const val KEY_ADVANCED = "advanced"
        const val HTTP_OK = 200
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
        const val HTTP_TOO_MANY = 429
        const val KB = 1024
        const val PAD_DP = 24
    }
}

package fr.hexoria.volt.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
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
import fr.hexoria.volt.app.ui.uiLocale
import fr.hexoria.volt.ev.update.UpdateChannel
import fr.hexoria.volt.ev.update.UpdateInvite
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors

/** Settings > Updates (test builds): installed version, channel, Wi-Fi only, what is new, download and install. */
class VoltUpdatesActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltUpdatesFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_update_title

    companion object {
        fun intent(context: Context): Intent = Intent(context, VoltUpdatesActivity::class.java)
    }
}

@Suppress("TooManyFunctions")
class VoltUpdatesFragment : PreferenceFragmentCompat() {
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var prefs: UpdatePrefs
    private lateinit var status: Preference
    private lateinit var offer: Preference
    private lateinit var action: Preference
    private var downloading = false

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val ctx = requireContext()
        prefs = VoltUpdates.prefs(ctx)
        preferenceManager.sharedPreferencesName = "volt_updates"
        val screen = preferenceManager.createPreferenceScreen(ctx)
        preferenceScreen = screen
        status = info(ctx)
        offer = info(ctx).apply { isVisible = false }
        action = Preference(ctx).apply {
            isIconSpaceReserved = false
            isPersistent = false
            setOnPreferenceClickListener {
                onAction()
                true
            }
        }
        screen.addPreference(status)
        screen.addPreference(offer)
        screen.addPreference(action)
        screen.addPreference(
            Preference(ctx).apply {
                isIconSpaceReserved = false
                setTitle(R.string.volt_update_check_now)
                setOnPreferenceClickListener {
                    checkNow()
                    true
                }
            },
        )
        addSettings(ctx, screen)
        refresh()
        if (savedInstanceState == null) offerInvite()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        VoltUpdates.downloads(requireContext().applicationContext)?.observe(viewLifecycleOwner) { works ->
            downloading = works.any { !it.state.isFinished }
            refresh()
        }
    }

    /** A tester's enrolment link or QR code (UpdateInvite): asked once, then nothing to type, ever. */
    private fun offerInvite() {
        val activity = requireActivity()
        val data = activity.intent?.data ?: return
        // Consumed whatever the answer: going back or rotating never asks again.
        activity.intent = Intent(activity.intent).setData(null)
        val invite = UpdateInvite.parse(data.scheme, data.host, data.path, data.encodedFragment)
        if (invite == null) {
            Toast.makeText(activity, R.string.volt_update_invite_invalid, Toast.LENGTH_LONG).show()
            return
        }
        val channel = invite.channel ?: prefs.channel
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.volt_update_invite_title)
            .setMessage(getString(R.string.volt_update_invite_message, invite.login, channelName(channel)))
            .setPositiveButton(R.string.volt_update_invite_accept) { _, _ -> accept(invite, channel) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun accept(invite: UpdateInvite, channel: UpdateChannel) {
        // Through the preferences on screen, so that they show the new values at once.
        findPreference<EditTextPreference>("login")?.text = invite.login
        findPreference<EditTextPreference>("password")?.text = invite.password
        prefs.password = invite.password
        findPreference<ListPreference>("channel")?.value = channel.id
        VoltUpdates.applyMapsCredentials(requireContext().applicationContext)
        prefs.autoCheck = true
        findPreference<SwitchPreferenceCompat>("auto_check")?.isChecked = true
        prefs.lastError = null
        VoltUpdates.schedule(requireContext().applicationContext)
        checkNow()
    }

    private fun channelName(c: UpdateChannel): String = getString(
        when (c) {
            UpdateChannel.DEV -> R.string.volt_update_channel_dev
            UpdateChannel.ALPHA -> R.string.volt_update_channel_alpha
            UpdateChannel.BETA -> R.string.volt_update_channel_beta
            UpdateChannel.STABLE -> R.string.volt_update_channel_stable
        },
    )

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    private fun addSettings(ctx: Context, screen: androidx.preference.PreferenceScreen) {
        val settings = PreferenceCategory(ctx).apply {
            isIconSpaceReserved = false
            setTitle(R.string.volt_update_settings)
        }
        screen.addPreference(settings)
        settings.addPreference(channelPref(ctx))
        settings.addPreference(
            SwitchPreferenceCompat(ctx).apply {
                key = "wifi_only"
                isIconSpaceReserved = false
                setTitle(R.string.volt_update_wifi_only)
                setSummary(R.string.volt_update_wifi_only_summary)
                setDefaultValue(true)
            },
        )
        settings.addPreference(
            SwitchPreferenceCompat(ctx).apply {
                key = "auto_check"
                isIconSpaceReserved = false
                setTitle(R.string.volt_update_auto)
                setSummary(R.string.volt_update_auto_summary)
                setDefaultValue(true)
                setOnPreferenceChangeListener { _, _ ->
                    view?.post { VoltUpdates.schedule(ctx) }
                    true
                }
            },
        )
        settings.addPreference(textPref(ctx, "login", R.string.volt_update_login, InputType.TYPE_CLASS_TEXT))
        settings.addPreference(
            textPref(
                ctx,
                "password",
                R.string.volt_update_password,
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            ).apply {
                // Kept encrypted (SecretBox), so never written by the preference itself.
                isPersistent = false
                text = prefs.password
                setOnPreferenceChangeListener { _, value ->
                    prefs.password = value as String
                    VoltUpdates.applyMapsCredentials(ctx.applicationContext)
                    true
                }
                summaryProvider = Preference.SummaryProvider<EditTextPreference> { p ->
                    val empty = p.text.isNullOrEmpty()
                    getString(if (empty) R.string.volt_update_password_empty else R.string.volt_update_password_set)
                }
            },
        )
    }

    private fun info(ctx: Context) = Preference(ctx).apply {
        isSelectable = false
        isIconSpaceReserved = false
        isPersistent = false
    }

    private fun channelPref(ctx: Context) = ListPreference(ctx).apply {
        key = "channel"
        isIconSpaceReserved = false
        setTitle(R.string.volt_update_channel_title)
        entries = UpdateChannel.entries.map { channelName(it) }.toTypedArray()
        entryValues = UpdateChannel.entries.map { it.id }.toTypedArray()
        setDefaultValue(UpdateChannel.ALPHA.id)
        summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
    }

    private fun textPref(ctx: Context, k: String, title: Int, type: Int) = EditTextPreference(ctx).apply {
        key = k
        isIconSpaceReserved = false
        setTitle(title)
        dialogTitle = getString(title)
        setOnBindEditTextListener { it.inputType = type }
        // The map server takes the new login at once, not at the next start (once the value is saved).
        setOnPreferenceChangeListener { _, _ ->
            view?.post { VoltUpdates.applyMapsCredentials(ctx.applicationContext) }
            true
        }
        if (type and InputType.TYPE_TEXT_VARIATION_PASSWORD == 0) {
            summaryProvider = EditTextPreference.SimpleSummaryProvider.getInstance()
        }
    }

    private fun checkNow() {
        status.setSummary(R.string.volt_update_checking)
        val app = requireContext().applicationContext
        io.execute {
            VoltUpdates.check(app)
            view?.post { if (isAdded) refresh() }
        }
    }

    private fun onAction() {
        val ctx = requireContext()
        val release = prefs.offered() ?: return
        val ready = prefs.readyFile?.let { File(it) }?.takeIf { it.isFile }
        when {
            ready == null -> {
                VoltUpdates.startDownload(ctx.applicationContext)
                action.setSummary(R.string.volt_update_downloading)
            }

            UpdateInstaller.busy() -> action.setSummary(R.string.volt_update_wait_trip)

            !UpdateInstaller.canRequestInstalls(ctx) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")),
            )

            else -> io.execute {
                // Checked again right before installing: the file may have changed since the download.
                val problem = VoltUpdates.verify(ctx.applicationContext, ready, release)
                if (problem == null) {
                    UpdateInstaller.install(ctx.applicationContext, ready)
                } else {
                    ready.delete()
                    prefs.readyFile = null
                    prefs.lastError = "apk_${problem.name.lowercase()}"
                }
                view?.post { if (isAdded) refresh() }
            }
        }
    }

    private fun refresh() {
        val ctx = context ?: return
        val installed = VoltUpdates.installedVersionCode(ctx)
        val last = prefs.lastCheckMs.takeIf { it > 0 }?.let { DateFormat.getDateTimeInstance().format(Date(it)) }
        status.title = getString(R.string.volt_update_installed, installed.toString())
        status.summary = listOfNotNull(
            last?.let { getString(R.string.volt_update_last_check, it) }
                ?: getString(R.string.volt_update_never_checked),
            prefs.lastError?.let { errorText(it) },
        ).joinToString("\n")
        val release = prefs.offered()?.takeIf { it.versionCode > installed }
        offer.isVisible = release != null
        action.isVisible = release != null
        if (release == null) return
        val notes = release.notesFor(uiLocale(ctx).language)
        offer.title =
            getString(
                if (prefs.offeredBecauseRevoked) R.string.volt_update_revoked else R.string.volt_update_new,
                release.versionName,
            )
        offer.summary = listOfNotNull(notes?.title, notes?.highlights?.joinToString("\n") { "• $it" })
            .plus(getString(R.string.volt_update_size, release.size / MB))
            .joinToString("\n")
        val ready = prefs.readyFile?.let { File(it) }?.isFile == true
        action.setTitle(if (ready) R.string.volt_update_install else R.string.volt_update_download)
        action.summary = when {
            ready -> getString(R.string.volt_update_install_summary)
            downloading -> getString(R.string.volt_update_downloading)
            else -> null
        }
    }

    private fun errorText(code: String): String = getString(
        when {
            code == VoltUpdates.ERROR_ACCESS -> R.string.volt_update_error_access
            code == VoltUpdates.ERROR_SPACE -> R.string.volt_update_error_space
            code == VoltUpdates.ERROR_NETWORK -> R.string.volt_update_error_network
            code.startsWith("manifest_") -> R.string.volt_update_error_manifest
            code.startsWith("apk_") -> R.string.volt_update_error_apk
            code.startsWith("install_") -> R.string.volt_update_error_install
            else -> R.string.volt_update_error_server
        },
    )

    private companion object {
        const val MB = 1024 * 1024
    }
}

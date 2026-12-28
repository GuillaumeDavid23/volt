package fr.hexoria.volt.app.updates

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.fragment.app.Fragment
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import app.organicmaps.BuildConfig
import app.organicmaps.R
import app.organicmaps.downloader.DownloaderActivity
import fr.hexoria.volt.app.IrvePackStore
import fr.hexoria.volt.app.data.VoltDataDates
import fr.hexoria.volt.app.data.VoltDataManager
import fr.hexoria.volt.app.playupdate.StoreUpdate
import fr.hexoria.volt.app.playupdate.VoltStoreUpdate
import fr.hexoria.volt.app.tables.VoltTables
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.IrvePack
import fr.hexoria.volt.ev.tables.DataTable
import fr.hexoria.volt.ev.tables.TableUpdate
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** Réglages > Mises à jour: what this phone has, how old it is, and a button to ask for newer. */
class VoltUpdateCenterActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltUpdateCenterFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_center_title

    companion object {
        fun intent(context: Context): Intent = Intent(context, VoltUpdateCenterActivity::class.java)
    }
}

class VoltUpdateCenterFragment : PreferenceFragmentCompat() {
    /** Dates of the files, read off the main thread. */
    private data class Versions(
        val maps: String?,
        val cars: String?,
        val stations: String?,
        val prices: String?,
        val tolls: String?,
    )

    private var checking = false
    private var last: VoltTables.Result? = null
    private val storeChanged = Runnable { refresh() }
    private val packsChanged = VoltDataManager.Listener { refresh() }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.volt_update_center, rootKey)
        row(APP).title = getString(R.string.volt_center_app, BuildConfig.VERSION_NAME)
        row(MAPS).intent = Intent(requireContext(), DownloaderActivity::class.java)
        row(CHECK).setOnPreferenceClickListener {
            check()
            true
        }
        row(APP_ACTION).setOnPreferenceClickListener {
            act()
            true
        }
        val wifi = requireNotNull(findPreference<SwitchPreferenceCompat>(VoltDataManager.KEY_WIFI_ONLY))
        wifi.isChecked = VoltDataManager.isWifiOnly(requireContext())
    }

    override fun onStart() {
        super.onStart()
        VoltStoreUpdate.observe(storeChanged)
        VoltDataManager.addListener(packsChanged)
        VoltStoreUpdate.check(requireContext())
        readVersions()
    }

    override fun onStop() {
        VoltStoreUpdate.forget(storeChanged)
        VoltDataManager.removeListener(packsChanged)
        super.onStop()
    }

    private fun row(key: String): Preference = requireNotNull(findPreference(key))

    private fun check() {
        if (checking) return
        checking = true
        val app = requireContext().applicationContext
        VoltStoreUpdate.check(app)
        // The packs and the list of maps follow the same button, on the network the user allowed.
        VoltDataManager.keepUpToDate(app)
        VoltTables.check(app) {
            checking = false
            last = it
            refresh()
        }
        refresh()
    }

    private fun act() {
        when (VoltStoreUpdate.status.state) {
            StoreUpdate.State.AVAILABLE -> VoltStoreUpdate.download(requireActivity())
            StoreUpdate.State.READY -> if (!VoltStoreUpdate.restart(requireContext())) refresh()
            else -> Unit
        }
    }

    private fun readVersions() {
        val app = requireContext().applicationContext
        io.execute {
            val v = Versions(
                runCatching { VoltDataDates.mapsVersion() }.getOrNull(),
                VoltTables.version(app, DataTable.VEHICLES),
                runCatching { IrvePackStore.load(app)?.let { IrvePack.sourceDate(it.pack.header) } }.getOrNull(),
                VoltTables.version(app, DataTable.CHARGE_TARIFFS),
                VoltTables.version(app, DataTable.TOLLS),
            )
            activity?.runOnUiThread { if (isAdded) show(v) }
        }
    }

    private fun show(v: Versions) {
        row(MAPS).summary = date(v.maps)
        row(CARS).summary = date(v.cars)
        row(CHARGING).summary = getString(R.string.volt_center_charging_dates, date(v.stations), date(v.prices))
        row(TOLLS).summary = date(v.tolls)
    }

    private fun date(iso: String?) = iso?.let(VoltDataDates::frenchDate) ?: getString(R.string.volt_data_date_none)

    private fun refresh() {
        val ctx = context ?: return
        refreshApp(ctx)
        val at = VoltTables.checkedAtMs(ctx)
        row(LAST).summary = at?.let {
            DateUtils.formatDateTime(ctx, it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)
        } ?: getString(R.string.volt_center_never)
        val packs = VoltDataManager.state
        row(CHECK).summary = when {
            checking -> getString(R.string.volt_center_checking)
            packs.running && packs.current != null -> getString(R.string.volt_center_packs)
            VoltTables.isStaged(ctx) -> getString(R.string.volt_center_staged)
            else -> last?.let { getString(said(it)) }
        }
    }

    private fun refreshApp(ctx: Context) {
        val state = VoltStoreUpdate.status.state
        row(APP).summary = getString(
            when {
                !VoltStoreUpdate.exists(ctx) -> R.string.volt_center_app_other
                state == StoreUpdate.State.UP_TO_DATE -> R.string.volt_center_app_latest
                state == StoreUpdate.State.AVAILABLE -> R.string.volt_center_available
                state == StoreUpdate.State.DOWNLOADING -> R.string.volt_center_downloading
                state == StoreUpdate.State.READY -> R.string.volt_center_ready
                else -> R.string.volt_center_app_unknown
            },
        )
        val action = row(APP_ACTION)
        action.isVisible = state == StoreUpdate.State.AVAILABLE || state == StoreUpdate.State.READY
        val ready = state == StoreUpdate.State.READY
        action.setTitle(if (ready) R.string.volt_center_restart else R.string.volt_center_download)
        val waits = ready && !VoltStoreUpdate.mayRestart(ctx)
        action.isEnabled = !waits
        action.summary = if (waits) getString(R.string.volt_center_after_trip) else null
    }

    @StringRes
    private fun said(result: VoltTables.Result): Int = when (result) {
        is VoltTables.Result.Done -> when (result.outcome) {
            TableUpdate.Outcome.UP_TO_DATE -> R.string.volt_center_up_to_date
            TableUpdate.Outcome.STAGED -> R.string.volt_center_staged
            TableUpdate.Outcome.WAITING_FOR_WIFI -> R.string.volt_center_wifi
        }

        is VoltTables.Result.Failed -> when (result.reason) {
            VoltDataManager.NO_NETWORK -> R.string.volt_center_no_network
            VoltDataManager.ACCESS_DENIED -> R.string.volt_center_denied
            VoltDataManager.NO_CATALOG -> R.string.volt_center_no_server
            else -> R.string.volt_center_failed
        }
    }

    internal companion object {
        private const val APP = "app_version"
        private const val APP_ACTION = "app_action"
        private const val MAPS = "maps_version"
        private const val CARS = "cars_version"
        private const val CHARGING = "charging_version"
        private const val TOLLS = "tolls_version"
        private const val LAST = "last_sync"
        private const val CHECK = "check_now"

        /** Replaced in tests, which mock the native library on their own thread. */
        var io: Executor = Executors.newSingleThreadExecutor()
    }
}

package fr.hexoria.volt.app.places

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.SwitchCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import app.organicmaps.BuildConfig
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.data.VoltDataManager
import fr.hexoria.volt.app.maps.VoltOfflineCard
import fr.hexoria.volt.app.search.VoltOnlineSearch
import fr.hexoria.volt.app.testers.VoltTesters
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.packs.DataPackAction
import fr.hexoria.volt.ev.packs.PackImport
import fr.hexoria.volt.ev.packs.PackLayers
import fr.hexoria.volt.ev.places.PackRegions
import java.util.concurrent.Executors

/**
 * "Offline shops": Places packs (Overture Maps and SIRENE, no OpenStreetMap data) whose places appear in the
 * normal search results. No server yet: packs are imported from a file on the phone.
 */
class VoltPlacesActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltPlacesFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_places_title

    companion object {
        @JvmStatic
        fun intent(context: Context): Intent = Intent(context, VoltPlacesActivity::class.java)
    }
}

class VoltPlacesFragment : Fragment() {
    private lateinit var enabled: SwitchCompat
    private lateinit var status: TextView
    private lateinit var list: LinearLayout

    private companion object {
        /** YYYY-MM-DD of an ISO date. */
        const val DATE_LENGTH = 10
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    // Several files at once: the addresses, the places and their OpenStreetMap layer of each region are separate packs.
    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) import(uris)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_places, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        enabled = view.findViewById(R.id.volt_places_enabled)
        status = view.findViewById(R.id.volt_places_status)
        list = view.findViewById(R.id.volt_places_list)
        enabled.isChecked = VoltPlacesStore.isEnabled(requireContext())
        enabled.setOnCheckedChangeListener { _, checked ->
            val app = requireContext().applicationContext
            worker.execute {
                VoltPlacesStore.setEnabled(app, checked)
                main.post { if (isAdded) refresh() }
            }
        }
        view.findViewById<Button>(R.id.volt_places_import).setOnClickListener {
            picker.launch(arrayOf("*/*"))
        }
        bindOnlineSearch(view)
        if (BuildConfig.DEBUG) bindDataManager(view)
        refresh()
    }

    private val dataListener = VoltDataManager.Listener { showData(it) }
    private var dataStatus: TextView? = null
    private var dataAction: Button? = null

    private fun bindDataManager(view: View) {
        val ctx = requireContext()
        view.findViewById<View>(R.id.volt_data_card).visibility = View.VISIBLE
        val catalog = view.findViewById<EditText>(R.id.volt_data_catalog)
        catalog.setText(VoltDataManager.catalogUrl(ctx).orEmpty())
        catalog.doAfterTextChanged { VoltDataManager.setCatalogUrl(ctx, it?.toString().orEmpty()) }
        val wifi = view.findViewById<SwitchCompat>(R.id.volt_data_wifi_only)
        wifi.isChecked = VoltDataManager.isWifiOnly(ctx)
        wifi.setOnCheckedChangeListener { _, checked -> VoltDataManager.setWifiOnly(ctx, checked) }
        dataStatus = view.findViewById(R.id.volt_data_status)
        dataAction = view.findViewById<Button>(R.id.volt_data_action).apply {
            setOnClickListener {
                val s = VoltDataManager.state
                when {
                    s.running -> VoltDataManager.cancel()
                    s.pending.isNotEmpty() -> VoltDataManager.downloadAll(ctx)
                    else -> VoltDataManager.check(ctx)
                }
            }
        }
        VoltDataManager.addListener(dataListener)
    }

    private fun showData(s: VoltDataManager.State) {
        val status = dataStatus ?: return
        val action = dataAction ?: return
        status.text = dataText(s)
        action.text = when {
            s.running -> getString(R.string.volt_data_stop)

            s.pending.isNotEmpty() -> getString(
                R.string.volt_data_download,
                android.text.format.Formatter.formatShortFileSize(requireContext(), s.pending.sumOf { it.entry.size }),
            )

            else -> getString(R.string.volt_data_check)
        }
        if (!s.running && s.checkedAtMs != null) refresh()
    }

    private fun deniedText(): Int = when (VoltTesters.whyRefused(requireContext())) {
        VoltTesters.FilesAccess.NONE -> R.string.volt_data_denied
        else -> VoltOfflineCard.refusedText(requireContext())
    }

    private fun dataText(s: VoltDataManager.State): String {
        val upToDate = s.actions.count { it is DataPackAction.UpToDate }
        return when {
            s.running && s.current != null -> getString(R.string.volt_data_downloading, s.current)

            s.running -> getString(R.string.volt_data_running)

            s.lastCancelled -> getString(R.string.volt_data_cancelled)

            s.lastError == VoltDataManager.NO_CATALOG -> getString(R.string.volt_data_none)

            s.lastError == VoltDataManager.ACCESS_DENIED -> getString(deniedText())

            s.lastError == VoltDataManager.NO_NETWORK -> getString(R.string.volt_data_offline)

            s.lastError != null -> getString(R.string.volt_data_failed, s.lastError)

            s.checkedAtMs == null -> ""

            else -> getString(
                R.string.volt_data_result,
                s.mapsVersion?.toString() ?: "—",
                upToDate,
                s.pending.size,
                s.actions.size - s.pending.size - upToDate,
            )
        }
    }

    private fun bindOnlineSearch(view: View) {
        val ctx = requireContext()
        val toggle = view.findViewById<SwitchCompat>(R.id.volt_online_search_enabled)
        val onlineStatus = view.findViewById<TextView>(R.id.volt_online_search_status)
        val endpoint = view.findViewById<EditText>(R.id.volt_online_search_endpoint)
        fun showStatus() {
            onlineStatus.setText(
                when {
                    !VoltOnlineSearch.isEnabled(ctx) -> R.string.volt_online_search_off
                    VoltOnlineSearch.isActive(ctx) -> R.string.volt_online_search_on
                    else -> R.string.volt_online_search_unavailable
                },
            )
        }
        toggle.isChecked = VoltOnlineSearch.isEnabled(ctx)
        toggle.setOnCheckedChangeListener { _, checked ->
            VoltOnlineSearch.setEnabled(ctx, checked)
            showStatus()
        }
        if (BuildConfig.DEBUG) {
            endpoint.visibility = View.VISIBLE
            endpoint.setText(VoltOnlineSearch.endpoint(ctx))
            endpoint.doAfterTextChanged {
                VoltOnlineSearch.setEndpoint(ctx, it?.toString().orEmpty())
                showStatus()
            }
        }
        showStatus()
    }

    override fun onDestroy() {
        VoltDataManager.removeListener(dataListener)
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun refresh() {
        val app = requireContext().applicationContext
        worker.execute {
            val packs = VoltPlacesStore.installed(app).filterNot { it.isNationalIndex }
            main.post { if (isAdded) show(packs) }
        }
    }

    private fun show(packs: List<PlacesPackInfo>) {
        list.removeAllViews()
        status.text = when {
            packs.isEmpty() -> getString(R.string.volt_places_none)
            !enabled.isChecked -> getString(R.string.volt_places_off)
            else -> resources.getQuantityString(R.plurals.volt_places_count, packs.size, packs.size)
        }
        val inflater = LayoutInflater.from(requireContext())
        for (pack in packs) {
            val row = inflater.inflate(R.layout.volt_places_row, list, false)
            row.findViewById<TextView>(R.id.volt_places_row_title).text = getString(
                when {
                    pack.isAddresses -> R.string.volt_addresses_row_title
                    pack.kind == "places-osm" -> R.string.volt_places_osm_row_title
                    else -> R.string.volt_places_row_title
                },
                regionName(pack.region),
                pack.places,
            )
            row.findViewById<TextView>(R.id.volt_places_row_summary).text = getString(
                if (pack.isAddresses) R.string.volt_addresses_row_summary else R.string.volt_places_row_summary,
                pack.generated.take(10),
                pack.attribution,
            )
            row.setOnClickListener { confirmDelete(pack) }
            list.addView(row)
        }
    }

    private fun regionName(region: String): String = PackRegions.name(region)

    private fun confirmDelete(pack: PlacesPackInfo) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.volt_places_delete_title, regionName(pack.region)))
            .setPositiveButton(R.string.volt_places_delete) { _, _ ->
                val app = requireContext().applicationContext
                worker.execute {
                    VoltPlacesStore.delete(app, pack)
                    main.post { if (isAdded) refresh() }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** The message of one imported file, whatever goes wrong: a message, never a crash. Worker thread. */
    private fun importOne(app: Context, uri: Uri): String {
        fun failed(e: Exception) =
            app.getString(R.string.volt_places_import_failed, e.message ?: e.javaClass.simpleName)
        return try {
            importChecked(app, uri)
        } catch (e: SecurityException) {
            failed(e) // access to the file withdrawn
        } catch (e: android.database.SQLException) {
            failed(e) // a database the system refuses to open
        } catch (e: IllegalArgumentException) {
            failed(e) // a document its provider no longer knows
        }
    }

    /** What was installed, or why the pack was refused. */
    private fun importChecked(app: Context, uri: Uri): String = try {
        val (info, outcome) = VoltPlacesStore.import(app, uri)
        if (outcome == PackImport.Outcome.SAME) {
            app.getString(R.string.volt_places_import_same, regionName(info.region))
        } else {
            app.getString(
                if (info.isAddresses) R.string.volt_addresses_imported else R.string.volt_places_imported,
                regionName(info.region),
                info.places,
            )
        }
    } catch (e: VoltPlacesStore.OlderThanInstalled) {
        app.getString(R.string.volt_places_import_older, e.installed.take(DATE_LENGTH))
    } catch (e: VoltPlacesStore.SameDateAsInstalled) {
        app.getString(R.string.volt_places_import_same_date, e.installed.take(DATE_LENGTH))
    } catch (_: VoltPlacesStore.Damaged) {
        app.getString(R.string.volt_places_import_damaged)
    } catch (e: VoltPlacesStore.LayerWithoutCore) {
        app.getString(
            if (e.problem == PackLayers.Problem.NO_CORE) {
                R.string.volt_places_import_layer_no_core
            } else {
                R.string.volt_places_import_layer_other_build
            },
        )
    } catch (_: VoltPlacesStore.NeedsAppUpdate) {
        app.getString(R.string.volt_places_import_app_update)
    } catch (e: java.io.IOException) {
        app.getString(R.string.volt_places_import_failed, e.message ?: "")
    }

    private fun import(uris: List<Uri>) {
        val app = requireContext().applicationContext
        status.setText(R.string.volt_places_importing)
        worker.execute {
            val messages = uris.map { uri -> importOne(app, uri) }
            main.post {
                // A dialog, not a toast: a toast cut the longer messages of the campaign of 22/12.
                if (isAdded) {
                    MaterialAlertDialogBuilder(requireContext())
                        .setMessage(messages.joinToString("\n\n"))
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                    refresh()
                } else {
                    Toast.makeText(app, messages.joinToString("\n"), Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}

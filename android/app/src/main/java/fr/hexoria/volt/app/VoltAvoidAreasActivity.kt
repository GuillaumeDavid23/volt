package fr.hexoria.volt.app

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.util.Config
import app.organicmaps.sdk.util.log.Logger
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import fr.hexoria.volt.app.ui.VoltSelectors
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.routing.AvoidAreasFile
import fr.hexoria.volt.ev.routing.AvoidPreset
import fr.hexoria.volt.ev.routing.AvoidZone
import fr.hexoria.volt.ev.routing.NavigationProfile
import java.io.File
import java.io.IOException
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * App entry point for the driver's avoid areas. The list lives in the file the C++ router reads for each car route
 * (see [AvoidAreasFile]); every change rewrites it and rebuilds a planned route. Main thread only.
 */
object VoltAvoidAreas {
    private const val TAG = "VoltAvoidAreas"

    private val file: File
        get() = File(Framework.nativeGetWritableDir(), AvoidAreasFile.FILE_NAME)

    /** The driver's own areas; the ready-made ones are switches of the route options ([VoltRouteAvoids]). */
    @JvmStatic
    fun list(): List<AvoidZone> = read().filterNot(AvoidPreset::isPreset)

    internal fun presets(): Set<AvoidPreset> = AvoidPreset.enabledIn(read())

    private fun read() = AvoidAreasFile.read(file) { Logger.w(TAG, "Avoid areas ignored, the file is unreadable", it) }

    /** The route is not built again here: the options screen does it once left. */
    internal fun setPreset(preset: AvoidPreset, on: Boolean) {
        write(list(), if (on) presets() + preset else presets() - preset)
    }

    /** False when the phone refuses the file: the driver is told, nothing changes. */
    private fun write(own: List<AvoidZone>, presets: Set<AvoidPreset>): Boolean = try {
        AvoidAreasFile.write(file, AvoidPreset.apply(own, presets))
        true
    } catch (e: IOException) {
        Logger.e(TAG, "Avoid areas not saved", e)
        VoltTripPrep.appContext?.let {
            Toast.makeText(it, R.string.volt_setting_not_saved, Toast.LENGTH_LONG).show()
        }
        false
    }

    /** Stop placement along the route and its change check need the experimental engine; avoid areas apply always. */
    @JvmStatic
    fun isEngineOn(): Boolean =
        NavigationProfile.fromSettings(Config.getVoltNavigationProfile()) != NavigationProfile.FAST

    /** Adds a circle and returns it, null when it could not be saved. The radius is kept between 100 m and 50 km. */
    @Suppress("LongParameterList") // Mirrors one entry of the shared file.
    @JvmStatic
    fun addCircle(
        lat: Double,
        lon: Double,
        radiusM: Double,
        name: String,
        strict: Boolean,
        expiresAtMs: Long?,
    ): AvoidZone? {
        val radius = radiusM.coerceIn(AvoidAreasFile.MIN_RADIUS_M, AvoidAreasFile.MAX_RADIUS_M)
        val zone = AvoidZone(UUID.randomUUID().toString(), name, lat, lon, radius, strict, expiresAtMs = expiresAtMs)
        return zone.takeIf { save(list() + zone) }
    }

    @JvmStatic
    fun setEnabled(id: String, enabled: Boolean) = update(id) { it.copy(enabled = enabled) }

    @JvmStatic
    fun setStrict(id: String, strict: Boolean) = update(id) { it.copy(strict = strict) }

    @JvmStatic
    fun remove(id: String) = save(list().filterNot { it.id == id })

    /** Puts [zone] back where it was, after [remove]. */
    fun restore(zone: AvoidZone, position: Int) = list().let { zones ->
        if (zones.none { it.id == zone.id }) {
            save(zones.toMutableList().apply { add(position.coerceAtMost(size), zone) })
        }
    }

    private fun update(id: String, change: (AvoidZone) -> AvoidZone) =
        save(list().map { if (it.id == id) change(it) else it })

    private fun save(zones: List<AvoidZone>): Boolean {
        if (!write(zones, presets())) return false
        // Same path as the routing options screen: a planned route is rebuilt, a navigation in progress is not.
        RoutingController.get().onRoutingOptionsChanged()
        return true
    }
}

class VoltAvoidAreasActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltAvoidAreasFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_avoid_title

    companion object {
        @JvmStatic
        fun intent(context: Context): Intent = Intent(context, VoltAvoidAreasActivity::class.java)
    }
}

class VoltAvoidAreasFragment : Fragment() {
    private lateinit var list: LinearLayout
    private lateinit var empty: View

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_avoid, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        list = view.findViewById(R.id.volt_avoid_list)
        empty = view.findViewById(R.id.volt_avoid_empty)
        view.findViewById<Button>(R.id.volt_avoid_add).setOnClickListener {
            VoltAvoidAreaDialog.show(childFragmentManager, Framework.nativeGetScreenRectCenter())
        }
    }

    override fun onStart() {
        super.onStart()
        render()
    }

    internal fun render() {
        val zones = VoltAvoidAreas.list()
        empty.visibility = if (zones.isEmpty()) View.VISIBLE else View.GONE
        list.removeAllViews()
        val inflater = LayoutInflater.from(requireContext())
        for ((position, zone) in zones.withIndex()) {
            val item = inflater.inflate(R.layout.volt_avoid_item, list, false)
            val enabled = item.findViewById<SwitchCompat>(R.id.volt_avoid_enabled)
            enabled.text = zone.name
            enabled.isChecked = zone.enabled
            enabled.setOnCheckedChangeListener { _, checked -> VoltAvoidAreas.setEnabled(zone.id, checked) }
            item.findViewById<TextView>(R.id.volt_avoid_detail).text = detail(zone)
            item.findViewById<Button>(R.id.volt_avoid_mode).apply {
                setText(if (zone.strict) R.string.volt_avoid_make_prefer else R.string.volt_avoid_make_strict)
                setOnClickListener {
                    VoltAvoidAreas.setStrict(zone.id, !zone.strict)
                    render()
                }
            }
            item.findViewById<Button>(R.id.volt_avoid_delete).setOnClickListener {
                VoltAvoidAreas.remove(zone.id)
                render()
                offerBack(zone, position)
            }
            list.addView(item)
        }
    }

    private fun offerBack(zone: AvoidZone, position: Int) {
        Snackbar.make(requireView(), getString(R.string.volt_avoid_deleted, zone.name), UNDO_MS)
            .setAction(R.string.volt_avoid_put_back) {
                VoltAvoidAreas.restore(zone, position)
                if (isAdded) render()
            }
            .show()
    }

    private fun detail(zone: AvoidZone): String {
        val radius = if (zone.radiusM < KM) {
            "${zone.radiusM.toInt()} m"
        } else {
            String.format(Locale.getDefault(), "%.1f km", zone.radiusM / KM)
        }
        val mode = getString(if (zone.strict) R.string.volt_avoid_mode_strict else R.string.volt_avoid_mode_prefer)
        val expiry = zone.expiresAtMs
        val duration = when {
            expiry == null -> getString(R.string.volt_avoid_permanent)

            expiry <= System.currentTimeMillis() -> getString(R.string.volt_avoid_expired)

            else -> getString(
                R.string.volt_avoid_until,
                DateFormat.getDateFormat(requireContext()).format(Date(expiry)),
            )
        }
        return "$radius · $mode · $duration"
    }

    private companion object {
        const val KM = 1000.0

        /** Snackbar.LENGTH_LONG leaves under 3 s to read the name and change one's mind. */
        const val UNDO_MS = 10_000
    }
}

/** The new area, around the centre the map had when the question opened; what was typed stays over a rotation. */
class VoltAvoidAreaDialog : DialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val form = LayoutInflater.from(requireContext()).inflate(R.layout.volt_avoid_add_dialog, null)
        val choices = { id: Int, entries: Int ->
            form.findViewById<Spinner>(id).apply {
                adapter = VoltSelectors.adapter(context, resources.getStringArray(entries))
            }
        }
        choices(R.id.volt_avoid_radius, R.array.volt_avoid_radius_entries).setSelection(1)
        choices(R.id.volt_avoid_duration, R.array.volt_avoid_duration_entries)
        return MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.volt_avoid_add)
            .setView(form)
            .setPositiveButton(R.string.ok) { _, _ -> add(form) }
            .setNegativeButton(R.string.cancel, null)
            .create()
    }

    private fun add(form: View) {
        val lat = requireArguments().getDouble(KEY_LAT)
        val lon = requireArguments().getDouble(KEY_LON)
        val label = form.findViewById<EditText>(R.id.volt_avoid_name).text.toString().trim().ifEmpty {
            getString(R.string.volt_avoid_default_name, lat, lon)
        }
        val ttl = DURATIONS_MS[form.findViewById<Spinner>(R.id.volt_avoid_duration).selectedItemPosition]
        val added = VoltAvoidAreas.addCircle(
            lat,
            lon,
            RADII_M[form.findViewById<Spinner>(R.id.volt_avoid_radius).selectedItemPosition],
            label,
            form.findViewById<CompoundButton>(R.id.volt_avoid_strict).isChecked,
            ttl?.let { System.currentTimeMillis() + it },
        )
        if (added != null) {
            Toast.makeText(requireContext(), getString(R.string.volt_avoid_added, label), Toast.LENGTH_SHORT).show()
        }
        (parentFragment as? VoltAvoidAreasFragment)?.render()
    }

    companion object {
        private const val KEY_LAT = "lat"
        private const val KEY_LON = "lon"
        private const val HOUR_MS = 3_600_000L

        /** Same order as R.array.volt_avoid_radius_entries. */
        private val RADII_M = doubleArrayOf(500.0, 1000.0, 2000.0, 5000.0)

        /** Same order as R.array.volt_avoid_duration_entries; null = permanent. */
        private val DURATIONS_MS = arrayOf(null, 24 * HOUR_MS, 7 * 24 * HOUR_MS)

        /** [center]: latitude, then longitude. */
        fun show(manager: FragmentManager, center: DoubleArray) {
            val dialog = VoltAvoidAreaDialog()
            dialog.arguments = Bundle().apply {
                putDouble(KEY_LAT, center[0])
                putDouble(KEY_LON, center[1])
            }
            dialog.show(manager, "volt_avoid_add")
        }
    }
}

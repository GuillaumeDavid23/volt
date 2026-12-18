package fr.hexoria.volt.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.Fragment
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.util.Config
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.routing.AvoidAreasFile
import fr.hexoria.volt.ev.routing.AvoidZone
import fr.hexoria.volt.ev.routing.NavigationProfile
import java.io.File
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * App entry point for the driver's avoid areas. The list lives in the file the C++ router reads for each car route
 * (see [AvoidAreasFile]); every change rewrites it and rebuilds a planned route. Main thread only.
 */
object VoltAvoidAreas {
    private val file: File
        get() = File(Framework.nativeGetWritableDir(), AvoidAreasFile.FILE_NAME)

    @JvmStatic
    fun list(): List<AvoidZone> = AvoidAreasFile.read(file)

    /** Avoid areas, stop placement along the route and its change check apply only with the experimental engine. */
    @JvmStatic
    fun isEngineOn(): Boolean =
        NavigationProfile.fromSettings(Config.getVoltNavigationProfile()) != NavigationProfile.FAST

    /** Adds a circle and returns it. The radius is kept between 100 m and 50 km. */
    @Suppress("LongParameterList") // Mirrors one entry of the shared file.
    @JvmStatic
    fun addCircle(
        lat: Double,
        lon: Double,
        radiusM: Double,
        name: String,
        strict: Boolean,
        expiresAtMs: Long?,
    ): AvoidZone {
        val radius = radiusM.coerceIn(AvoidAreasFile.MIN_RADIUS_M, AvoidAreasFile.MAX_RADIUS_M)
        val zone = AvoidZone(UUID.randomUUID().toString(), name, lat, lon, radius, strict, expiresAtMs = expiresAtMs)
        save(list() + zone)
        return zone
    }

    @JvmStatic
    fun setEnabled(id: String, enabled: Boolean) = update(id) { it.copy(enabled = enabled) }

    @JvmStatic
    fun setStrict(id: String, strict: Boolean) = update(id) { it.copy(strict = strict) }

    @JvmStatic
    fun remove(id: String) = save(list().filterNot { it.id == id })

    private fun update(id: String, change: (AvoidZone) -> AvoidZone) =
        save(list().map { if (it.id == id) change(it) else it })

    private fun save(zones: List<AvoidZone>) {
        AvoidAreasFile.write(file, zones)
        // Same path as the routing options screen: a planned route is rebuilt, a navigation in progress is not.
        RoutingController.get().onRoutingOptionsChanged()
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
    private lateinit var engineOff: View

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_avoid, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        list = view.findViewById(R.id.volt_avoid_list)
        empty = view.findViewById(R.id.volt_avoid_empty)
        engineOff = view.findViewById(R.id.volt_avoid_engine_off)
        view.findViewById<Button>(R.id.volt_avoid_add).setOnClickListener { askNewArea() }
    }

    override fun onStart() {
        super.onStart()
        render()
    }

    private fun render() {
        val zones = VoltAvoidAreas.list()
        empty.visibility = if (zones.isEmpty()) View.VISIBLE else View.GONE
        engineOff.visibility = if (VoltAvoidAreas.isEngineOn()) View.GONE else View.VISIBLE
        list.removeAllViews()
        val inflater = LayoutInflater.from(requireContext())
        for (zone in zones) {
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
            }
            list.addView(item)
        }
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

    private fun askNewArea() {
        val center = Framework.nativeGetScreenRectCenter()
        val (lat, lon) = center[0] to center[1]
        val form = LayoutInflater.from(requireContext()).inflate(R.layout.volt_avoid_add_dialog, null)
        val name = form.findViewById<EditText>(R.id.volt_avoid_name)
        val radius = form.findViewById<Spinner>(R.id.volt_avoid_radius).apply { setSelection(1) }
        val duration = form.findViewById<Spinner>(R.id.volt_avoid_duration)
        val strict = form.findViewById<CheckBox>(R.id.volt_avoid_strict)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.volt_avoid_add)
            .setView(form)
            .setPositiveButton(R.string.ok) { _, _ ->
                val label = name.text.toString().trim().ifEmpty {
                    getString(R.string.volt_avoid_default_name, lat, lon)
                }
                val ttl = DURATIONS_MS[duration.selectedItemPosition]
                val expires = ttl?.let { System.currentTimeMillis() + it }
                VoltAvoidAreas.addCircle(
                    lat,
                    lon,
                    RADII_M[radius.selectedItemPosition],
                    label,
                    strict.isChecked,
                    expires,
                )
                Toast.makeText(requireContext(), getString(R.string.volt_avoid_added, label), Toast.LENGTH_SHORT).show()
                render()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    companion object {
        private const val KM = 1000.0
        private const val HOUR_MS = 3_600_000L

        /** Same order as R.array.volt_avoid_radius_entries. */
        private val RADII_M = doubleArrayOf(500.0, 1000.0, 2000.0, 5000.0)

        /** Same order as R.array.volt_avoid_duration_entries; null = permanent. */
        private val DURATIONS_MS = arrayOf(null, 24 * HOUR_MS, 7 * 24 * HOUR_MS)
    }
}

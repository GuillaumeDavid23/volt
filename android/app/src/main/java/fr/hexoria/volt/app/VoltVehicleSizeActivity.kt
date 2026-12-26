package fr.hexoria.volt.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.EditText
import androidx.fragment.app.Fragment
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.util.log.Logger
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.routing.SizeCheck
import fr.hexoria.volt.ev.routing.SizeLimit
import fr.hexoria.volt.ev.routing.VehicleSize
import fr.hexoria.volt.ev.routing.VehicleSizeCheck
import fr.hexoria.volt.ev.routing.VehicleSizeFile
import java.io.File
import java.io.IOException

/**
 * Experimental vehicle size: stored on the phone, checked after each new car route against the restrictions the
 * maps really contain. Today's maps contain none, so the answer is always "no data"
 * (docs/volt/VEHICLE_RESTRICTIONS.md).
 */
object VoltVehicleSize {
    private const val TAG = "VoltVehicleSize"

    private val file: File
        get() = File(Framework.nativeGetWritableDir(), VehicleSizeFile.FILE_NAME)

    /** Size of the active garage vehicle; before any vehicle exists, the size typed in the earlier single file. */
    @JvmStatic
    fun load(context: Context): VehicleSize = VoltGarage.selected(context)?.size ?: loadLegacy()

    /** The single-vehicle file of Alpha 2, still written so the size is never lost. */
    @JvmStatic
    fun loadLegacy(): VehicleSize =
        VehicleSizeFile.read(file) { Logger.w(TAG, "Vehicle size ignored, the file is unreadable", it) }

    @JvmStatic
    fun save(context: Context, size: VehicleSize) {
        try {
            VehicleSizeFile.write(file, size)
        } catch (e: IOException) {
            // The garage below is what the app reads.
            Logger.w(TAG, "Old vehicle size file not written", e)
        }
        val vehicle = VoltGarage.selected(context) ?: return
        VoltGarage.update(context) { it.put(vehicle.copy(size = size)) }
    }

    /** No restriction source exists yet: the maps thread adds one (vehicle_restrictions section) after Alpha 2. */
    fun checkCurrentRoute(size: VehicleSize): SizeCheck = VehicleSizeCheck.check(size, emptyList(), covered = false)

    /**
     * Shown once per new destination, only when a size is entered and the route breaks one of its limits. Without
     * restriction data (today's maps) the answer would always be "no data": the size screen says it once, the route
     * says nothing, and no dialog piles up over the map download or route prompts (campaign 4.5.2).
     */
    fun showRouteNotice(context: Context, size: VehicleSize) {
        val check = checkCurrentRoute(size) as? SizeCheck.Conflicts ?: return
        val activity = MwmApplication.from(context).topActivity ?: return
        val names = check.conflicts.map { it.limit }.distinct().joinToString { activity.getString(label(it)) }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.volt_size_route_title_conflict)
            .setMessage(activity.getString(R.string.volt_size_route_conflicts, names))
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun label(limit: SizeLimit): Int = when (limit) {
        SizeLimit.HEIGHT -> R.string.volt_size_limit_height
        SizeLimit.WIDTH -> R.string.volt_size_limit_width
        SizeLimit.LENGTH -> R.string.volt_size_limit_length
        SizeLimit.WEIGHT -> R.string.volt_size_limit_weight
        SizeLimit.TRAILER -> R.string.volt_size_limit_trailer
    }
}

class VoltVehicleSizeActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltVehicleSizeFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_size_title

    companion object {
        @JvmStatic
        fun intent(context: Context): Intent = Intent(context, VoltVehicleSizeActivity::class.java)
    }
}

class VoltVehicleSizeFragment : Fragment() {
    private lateinit var height: EditText
    private lateinit var width: EditText
    private lateinit var length: EditText
    private lateinit var weight: EditText
    private lateinit var trailer: CompoundButton

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_vehicle_size, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        height = view.findViewById(R.id.volt_size_height)
        width = view.findViewById(R.id.volt_size_width)
        length = view.findViewById(R.id.volt_size_length)
        weight = view.findViewById(R.id.volt_size_weight)
        trailer = view.findViewById(R.id.volt_size_trailer)
        val size = VoltVehicleSize.load(requireContext())
        height.setText(size.heightCm?.toString().orEmpty())
        width.setText(size.widthCm?.toString().orEmpty())
        length.setText(size.lengthCm?.toString().orEmpty())
        weight.setText(size.weightKg?.toString().orEmpty())
        trailer.isChecked = size.trailer
    }

    override fun onPause() {
        fun value(field: EditText) = field.text.toString().trim().toIntOrNull()?.takeIf { it > 0 }
        val size = VehicleSize(value(height), value(width), value(length), value(weight), trailer.isChecked)
        VoltVehicleSize.save(requireContext(), size)
        super.onPause()
    }
}

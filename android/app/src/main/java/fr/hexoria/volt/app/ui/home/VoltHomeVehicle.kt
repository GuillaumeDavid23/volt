package fr.hexoria.volt.app.ui.home

import android.app.Activity
import android.text.format.DateFormat
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import fr.hexoria.volt.app.VoltBatteryUi
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageActivity
import fr.hexoria.volt.app.VoltVehicleActivity
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ui.HomeLayout
import fr.hexoria.volt.ev.ui.HomeVehicleSummary
import java.util.Date

/**
 * Active vehicle card of the home sheet (A3 hybrid): garage name, level with its origin and time, VoltNav's range
 * estimate, and the two actions "Change vehicle" and "Update level". Reuses the garage, the battery picker and the
 * vehicle dashboard; nothing here computes energy.
 */
internal object VoltHomeVehicle {
    /** Binds the card inside [root] (no-op without one). [onChanged] runs after a change made from the card. */
    fun bind(root: View, activity: Activity, onChanged: () -> Unit) {
        val card = root.findViewById<View>(R.id.volt_home_vehicle) ?: return
        val vehicle = VoltGarage.selected(activity)
        val name = card.findViewById<TextView>(R.id.volt_home_vehicle_name)
        val level = card.findViewById<TextView>(R.id.volt_home_vehicle_level)
        val bar = card.findViewById<LinearProgressIndicator>(R.id.volt_home_vehicle_bar)
        val detail = card.findViewById<TextView>(R.id.volt_home_vehicle_detail)
        val change = card.findViewById<TextView>(R.id.volt_home_vehicle_change)
        val update = card.findViewById<View>(R.id.volt_home_vehicle_update)

        layoutActions(card)
        change.setText(if (vehicle == null) R.string.volt_home_vehicle_add else R.string.volt_home_vehicle_change)
        change.setOnClickListener { changeVehicle(activity, onChanged) }
        card.findViewById<View>(R.id.volt_home_vehicle_card).setOnClickListener {
            activity.startActivity(VoltVehicleActivity.intent(activity, VoltVehicleActivity.Section.VEHICLE))
        }

        if (vehicle == null) {
            name.setText(R.string.volt_dash_no_vehicle)
            level.isVisible = false
            bar.isVisible = false
            detail.isVisible = false
            update.isVisible = false
            return
        }
        name.text = vehicle.name
        val telemetry = VoltVehicle.snapshot()
        val summary =
            HomeVehicleSummary.of(telemetry.battery, telemetry.status, telemetry.rangeKm, telemetry.measured)
        val percent = summary.percent
        level.isVisible = percent != null
        bar.isVisible = percent != null
        if (percent != null) {
            level.text =
                activity.getString(if (summary.stale) R.string.volt_percent_stale else R.string.volt_percent, percent)
            bar.progress = percent
        }
        detail.isVisible = true
        detail.text = detailLine(activity, summary)
        val warn = percent == null || summary.stale || !telemetry.measured
        detail.setTextColor(
            ContextCompat.getColor(activity, if (warn) R.color.volt_warning else R.color.volt_on_surface_secondary),
        )
        update.isVisible = summary.offerUpdate
        update.setOnClickListener { VoltBatteryUi.askManualLevel(activity) { onChanged() } }
        card.findViewById<View>(R.id.volt_home_vehicle_card).contentDescription = activity.getString(
            R.string.volt_home_vehicle_card_description,
            vehicle.name,
            if (percent != null) level.text else activity.getString(R.string.volt_home_vehicle_no_level),
        )
    }

    /** "≈ 190 km estimated · typed by you at 07:58", or "Level unknown". */
    private fun detailLine(activity: Activity, summary: HomeVehicleSummary): String {
        val origin = summary.origin
        val readAt = summary.readAtMs
        if (summary.percent == null || origin == null || readAt == null) {
            return activity.getString(R.string.volt_home_vehicle_no_level)
        }
        val parts = mutableListOf<String>()
        summary.rangeKm?.let { parts += activity.getString(R.string.volt_home_vehicle_range, it) }
        parts += activity.getString(
            R.string.volt_home_vehicle_read_at,
            activity.getString(VoltBatteryUi.originLabel(origin)),
            DateFormat.getTimeFormat(activity).format(Date(readAt)),
        )
        return parts.joinToString(" · ")
    }

    /** Side by side, or stacked from font ×1.3 and on narrow screens (A3 responsive check). */
    private fun layoutActions(card: View) {
        val actions = card.findViewById<LinearLayout>(R.id.volt_home_vehicle_actions)
        val config = card.resources.configuration
        val stack = HomeLayout.stackActions(config.fontScale, config.screenWidthDp)
        actions.orientation = if (stack) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        val gap = card.resources.getDimensionPixelSize(R.dimen.volt_space_s)
        for (i in 0 until actions.childCount) {
            actions.getChildAt(i).updateLayoutParams<LinearLayout.LayoutParams> {
                width = if (stack) ViewGroup.LayoutParams.MATCH_PARENT else 0
                weight = if (stack) 0f else 1f
                marginStart = if (!stack && i > 0) gap else 0
                topMargin = if (stack && i > 0) gap else 0
            }
        }
    }

    /** Two vehicles or more: pick the active one here; otherwise the garage, to add one. */
    private fun changeVehicle(activity: Activity, onChanged: () -> Unit) {
        val garage = VoltGarage.get(activity)
        if (garage.vehicles.size < 2) {
            activity.startActivity(VoltGarageActivity.intent(activity))
            return
        }
        val names = garage.vehicles.map { it.name } + activity.getString(R.string.volt_route_vehicle_manage)
        val checked = garage.vehicles.indexOfFirst { it.id == garage.selectedId }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.volt_home_vehicle_choose_title)
            .setSingleChoiceItems(names.toTypedArray(), checked) { dialog, which ->
                dialog.dismiss()
                if (which >= garage.vehicles.size) {
                    activity.startActivity(VoltGarageActivity.intent(activity))
                    return@setSingleChoiceItems
                }
                val id = garage.vehicles[which].id
                if (id != garage.selectedId) {
                    // The garage drops the level typed for the previous vehicle and restarts the data sources.
                    VoltGarage.update(activity) { it.select(id) }
                    onChanged()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}

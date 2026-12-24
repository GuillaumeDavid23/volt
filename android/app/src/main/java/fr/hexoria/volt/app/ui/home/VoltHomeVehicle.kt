package fr.hexoria.volt.app.ui.home

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.TextViewCompat
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import fr.hexoria.volt.app.VoltBatteryUi
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageActivity
import fr.hexoria.volt.app.VoltVehicleActivity
import fr.hexoria.volt.app.ui.VoltFuelLevel
import fr.hexoria.volt.app.ui.VoltVehicleSwitch
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ui.HomeLayout
import fr.hexoria.volt.ev.ui.HomeVehicleSummary
import fr.hexoria.volt.ev.ui.LevelState

/**
 * Active vehicle card of the home sheet (A3 hybrid, finishing 4.5): two tap zones instead of two permanent buttons.
 * The vehicle row changes the vehicle (two or more) or opens the garage; the battery row shows the level with its
 * state and time (the same words as every other screen) and opens the level entry. Reuses the garage, the battery
 * picker and the vehicle dashboard; nothing here computes energy.
 */
internal object VoltHomeVehicle {
    /** Binds the card inside [root] (no-op without one). [onChanged] runs after a change made from the card. */
    fun bind(root: View, activity: Activity, onChanged: () -> Unit) {
        val card = root.findViewById<View>(R.id.volt_home_vehicle) ?: return
        card.clipToOutline = true
        val vehicle = VoltGarage.selected(activity)
        val name = card.findViewById<TextView>(R.id.volt_home_vehicle_name)
        val range = card.findViewById<TextView>(R.id.volt_home_vehicle_range)
        val vehicleRow = card.findViewById<View>(R.id.volt_home_vehicle_card)
        val batteryRow = card.findViewById<View>(R.id.volt_home_vehicle_battery)
        val several = VoltGarage.get(activity).vehicles.size >= 2

        vehicleRow.setOnClickListener { changeVehicle(activity, onChanged) }
        if (vehicle == null) {
            name.setText(R.string.volt_finhome_vehicle_add)
            vehicleRow.contentDescription = name.text
            range.isVisible = false
            batteryRow.isVisible = false
            card.findViewById<View>(R.id.volt_home_vehicle_divider).isVisible = false
            return
        }
        name.text = vehicle.name
        vehicleRow.contentDescription = activity.getString(
            if (several) R.string.volt_finhome_vehicle_choose_desc else R.string.volt_finhome_vehicle_garage_desc,
            vehicle.name,
        )
        batteryRow.isVisible = true
        card.findViewById<View>(R.id.volt_home_vehicle_divider).isVisible = true

        VoltFuelLevel.of(activity)?.let { return bindFuel(card, activity, it, onChanged) }

        val telemetry = VoltVehicle.snapshot()
        val summary =
            HomeVehicleSummary.of(telemetry.battery, telemetry.status, telemetry.rangeKm, telemetry.measured)
        val config = activity.resources.configuration
        range.isVisible = summary.rangeKm != null && HomeLayout.showRange(config.fontScale, config.screenWidthDp)
        summary.rangeKm?.let { range.text = activity.getString(R.string.volt_finhome_range, it) }

        bindBattery(card, activity, summary, VoltBatteryUi.stateLine(activity, telemetry), onChanged)
        layoutBattery(card, summary.offerUpdate, HomeLayout.stackBattery(config.fontScale, config.screenWidthDp))
    }

    /** A car without a traction battery: its tank, never a battery level to type. */
    private fun bindFuel(card: View, activity: Activity, fuel: VoltFuelLevel, onChanged: () -> Unit) {
        val config = activity.resources.configuration
        val range = card.findViewById<TextView>(R.id.volt_home_vehicle_range)
        range.isVisible = fuel.rangeKm != null && HomeLayout.showRange(config.fontScale, config.screenWidthDp)
        fuel.rangeKm?.let { range.text = activity.getString(R.string.volt_finhome_range, it) }
        val level = card.findViewById<TextView>(R.id.volt_home_vehicle_level)
        level.isVisible = fuel.liters != null
        level.text = fuel.liters
        val bar = card.findViewById<LinearProgressIndicator>(R.id.volt_home_vehicle_bar)
        bar.isVisible = fuel.percent != null
        bar.progress = fuel.percent ?: 0
        val detail = card.findViewById<TextView>(R.id.volt_home_vehicle_detail)
        detail.text = fuel.origin
        val color = if (fuel.liters == null) R.color.volt_brand else R.color.volt_on_surface_secondary
        detail.setTextColor(ContextCompat.getColor(activity, color))
        val row = card.findViewById<View>(R.id.volt_home_vehicle_battery)
        val spoken = listOfNotNull(fuel.liters, fuel.origin).joinToString()
        row.contentDescription = activity.getString(R.string.volt_a6_fuel_edit_desc, spoken)
        row.setOnClickListener { VoltFuelLevel.ask(activity, onChanged) }
        layoutBattery(card, true, HomeLayout.stackBattery(config.fontScale, config.screenWidthDp))
    }

    /**
     * Side by side, or, when the state line would break words (large font, narrow screen), the level and its pencil
     * on top and the state below over the full width.
     */
    private fun layoutBattery(card: View, editable: Boolean, stack: Boolean) {
        val row = card.findViewById<LinearLayout>(R.id.volt_home_vehicle_battery)
        val level = card.findViewById<TextView>(R.id.volt_home_vehicle_level)
        val detail = card.findViewById<TextView>(R.id.volt_home_vehicle_detail)
        val edit = card.findViewById<View>(R.id.volt_home_vehicle_edit)
        row.orientation = if (stack) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        row.gravity = if (stack) Gravity.START else Gravity.CENTER_VERTICAL
        detail.updateLayoutParams<LinearLayout.LayoutParams> {
            width = if (stack) ViewGroup.LayoutParams.MATCH_PARENT else 0
            weight = if (stack) 0f else 1f
            marginStart = if (stack) 0 else card.resources.getDimensionPixelSize(R.dimen.volt_space_m)
            topMargin = if (stack) card.resources.getDimensionPixelSize(R.dimen.volt_space_xs) else 0
        }
        detail.maxLines = if (stack) STACKED_LINES else 2
        edit.isVisible = editable && !stack
        val pencil = if (editable && stack) R.drawable.ic_volt_edit else 0
        level.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, pencil, 0)
        level.compoundDrawablePadding = card.resources.getDimensionPixelSize(R.dimen.volt_space_s)
        TextViewCompat.setCompoundDrawableTintList(
            level,
            ContextCompat.getColorStateList(card.context, R.color.volt_brand),
        )
    }

    private const val STACKED_LINES = 3

    private fun bindBattery(
        card: View,
        activity: Activity,
        summary: HomeVehicleSummary,
        stateLine: String,
        onChanged: () -> Unit,
    ) {
        val row = card.findViewById<View>(R.id.volt_home_vehicle_battery)
        val level = card.findViewById<TextView>(R.id.volt_home_vehicle_level)
        val bar = card.findViewById<LinearProgressIndicator>(R.id.volt_home_vehicle_bar)
        val detail = card.findViewById<TextView>(R.id.volt_home_vehicle_detail)
        val percent = summary.percent
        level.isVisible = percent != null
        bar.isVisible = percent != null
        if (percent != null) {
            level.text = activity.getString(R.string.volt_percent, percent)
            bar.progress = percent
        }
        // Without a level, the row says what to do; with one, its state and when it was read (LevelState).
        detail.text = if (percent == null) activity.getString(R.string.volt_finhome_set_level) else stateLine
        val warn = summary.state.warn && summary.state != LevelState.UNKNOWN
        detail.setTextColor(
            ContextCompat.getColor(
                activity,
                when {
                    percent == null -> R.color.volt_brand
                    warn -> R.color.volt_warning
                    else -> R.color.volt_on_surface_secondary
                },
            ),
        )
        card.findViewById<View>(R.id.volt_home_vehicle_edit).isVisible = summary.offerUpdate
        val spoken = if (percent != null) "${level.text}, $stateLine" else stateLine
        if (summary.offerUpdate) {
            row.contentDescription = activity.getString(R.string.volt_finhome_battery_edit_desc, spoken)
            row.setOnClickListener { VoltBatteryUi.askManualLevel(activity) { onChanged() } }
        } else {
            // A live measure feeds the level: nothing to type, the dashboard tells more.
            row.contentDescription = activity.getString(R.string.volt_finhome_battery_open_desc, spoken)
            row.setOnClickListener {
                activity.startActivity(VoltVehicleActivity.intent(activity, VoltVehicleActivity.Section.VEHICLE))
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
                    VoltVehicleSwitch.ask(activity) {
                        VoltGarage.update(activity) { it.select(id) }
                        onChanged()
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}

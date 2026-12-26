package fr.hexoria.volt.app.ui.home

import android.app.Activity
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
import fr.hexoria.volt.app.VoltFuel
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageActivity
import fr.hexoria.volt.app.VoltVehicleActivity
import fr.hexoria.volt.app.ui.VoltFuelLevel
import fr.hexoria.volt.app.ui.VoltVehicleSwitch
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ui.HomeLayout
import fr.hexoria.volt.ev.ui.HomeVehicleSummary
import fr.hexoria.volt.ev.ui.LevelState
import kotlin.math.roundToInt

/**
 * Active vehicle of the home sheet: one line with two tap zones. The vehicle, with its range and the state and time of
 * the level (the same words as every other screen), changes the vehicle (two or more) or opens the garage; the level
 * opens its entry. Reuses the garage, the battery picker and the vehicle dashboard; nothing here computes energy.
 */
internal object VoltHomeVehicle {
    /** Binds the card inside [root] (no-op without one). [onChanged] runs after a change made from the card. */
    fun bind(root: View, activity: Activity, onChanged: () -> Unit) {
        val card = root.findViewById<View>(R.id.volt_home_vehicle) ?: return
        card.clipToOutline = true
        val vehicle = VoltGarage.selected(activity)
        val name = card.findViewById<TextView>(R.id.volt_home_vehicle_name)
        val vehicleRow = card.findViewById<View>(R.id.volt_home_vehicle_card)
        val batteryRow = card.findViewById<View>(R.id.volt_home_vehicle_battery)
        val several = VoltGarage.get(activity).vehicles.size >= 2

        vehicleRow.setOnClickListener { changeVehicle(activity, onChanged) }
        if (vehicle == null) {
            name.setText(R.string.volt_finhome_vehicle_add)
            vehicleRow.contentDescription = name.text
            card.findViewById<View>(R.id.volt_home_vehicle_detail).isVisible = false
            batteryRow.isVisible = false
            layout(card, stack = false)
            return
        }
        name.text = vehicle.nameOnScreen
        vehicleRow.contentDescription = activity.getString(
            if (several) R.string.volt_finhome_vehicle_choose_desc else R.string.volt_finhome_vehicle_garage_desc,
            vehicle.name,
        )
        card.findViewById<View>(R.id.volt_home_vehicle_detail).isVisible = true
        batteryRow.isVisible = true
        activity.resources.configuration.let {
            layout(card, HomeLayout.stackBattery(it.fontScale, it.screenWidthDp))
        }

        VoltFuelLevel.of(activity)?.let { return bindFuel(card, activity, it, onChanged) }

        val telemetry = VoltVehicle.snapshot()
        val summary =
            HomeVehicleSummary.of(telemetry.battery, telemetry.status, telemetry.rangeKm, telemetry.measured)
        bindBattery(card, activity, summary, VoltBatteryUi.stateLine(activity, telemetry), onChanged)
    }

    /** A car without a traction battery: its tank, never a battery level to type. */
    private fun bindFuel(card: View, activity: Activity, fuel: VoltFuelLevel, onChanged: () -> Unit) {
        showLevel(card, fuel.liters)
        val bar = card.findViewById<LinearProgressIndicator>(R.id.volt_home_vehicle_bar)
        bar.isVisible = fuel.percent != null
        bar.progress = fuel.percent ?: 0
        val detail = card.findViewById<TextView>(R.id.volt_home_vehicle_detail)
        detail.text = withRange(activity, fuel.rangeKm, fuel.origin)
        detail.setTextColor(ContextCompat.getColor(activity, R.color.volt_on_surface_secondary))
        card.findViewById<View>(R.id.volt_home_vehicle_edit).isVisible = fuel.liters != null
        val row = card.findViewById<View>(R.id.volt_home_vehicle_battery)
        val spoken = listOfNotNull(fuel.liters, fuel.origin).joinToString()
        row.contentDescription = activity.getString(R.string.volt_a6_fuel_edit_desc, spoken)
        row.setOnClickListener { VoltFuelLevel.ask(activity, onChanged) }
    }

    /** Side by side or, when that would break words (large font, narrow screen), the level under the vehicle. */
    private fun layout(card: View, stack: Boolean) {
        (card as LinearLayout).orientation = if (stack) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        val across = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        card.findViewById<View>(R.id.volt_home_vehicle_card).updateLayoutParams<LinearLayout.LayoutParams> {
            width = if (stack) across else 0
            height = if (stack) wrap else across
            weight = if (stack) 0f else 1f
        }
        card.findViewById<View>(R.id.volt_home_vehicle_battery).updateLayoutParams<LinearLayout.LayoutParams> {
            width = if (stack) across else wrap
            height = if (stack) wrap else across
        }
        card.findViewById<View>(R.id.volt_home_vehicle_divider).isVisible = stack
        card.findViewById<TextView>(R.id.volt_home_vehicle_name).maxLines = 2
        card.findViewById<TextView>(R.id.volt_home_vehicle_detail).maxLines = if (stack) STACKED_LINES else 2
    }

    /** The level, or the word that asks for it. */
    private fun showLevel(card: View, value: String?) = card.findViewById<TextView>(R.id.volt_home_vehicle_level).run {
        text = value ?: context.getString(R.string.volt_home_level_enter)
        val color = if (value == null) R.color.volt_brand else R.color.volt_on_surface
        setTextColor(ContextCompat.getColor(context, color))
    }

    private fun withRange(activity: Activity, km: Int?, state: String): String {
        val config = activity.resources.configuration
        val shown = km?.takeIf { HomeLayout.showRange(config.fontScale, config.screenWidthDp) } ?: return state
        return activity.getString(R.string.volt_home_range_and_state, shown, state)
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
        val bar = card.findViewById<LinearProgressIndicator>(R.id.volt_home_vehicle_bar)
        val detail = card.findViewById<TextView>(R.id.volt_home_vehicle_detail)
        val percent = summary.percent
        val level = percent?.let { activity.getString(R.string.volt_percent, it) }
        showLevel(card, level)
        bar.isVisible = percent != null
        bar.progress = percent ?: 0
        val range = summary.rangeKm ?: VoltFuel.electricKm(activity)?.roundToInt()
        val tank = VoltFuelLevel.besideBattery(activity)?.liters
        detail.text = withRange(activity, range, listOfNotNull(tank, stateLine).joinToString(" · "))
        val warn = summary.state.warn && summary.state != LevelState.UNKNOWN
        detail.setTextColor(
            ContextCompat.getColor(
                activity,
                if (warn) R.color.volt_warning else R.color.volt_on_surface_secondary,
            ),
        )
        card.findViewById<View>(R.id.volt_home_vehicle_edit).isVisible = summary.offerUpdate && percent != null
        val spoken = if (level != null) "$level, $stateLine" else stateLine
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

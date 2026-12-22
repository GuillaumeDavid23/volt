package fr.hexoria.volt.app

import android.widget.EditText
import android.widget.LinearLayout
import app.organicmaps.R
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.garage.BatterySpec
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.range.DashboardFigures

/** The battery's fields of the garage form: its figures, and what the driver may copy from the dashboard, optional. */
internal class VoltBatteryForm(
    private val form: LinearLayout,
    battery: BatterySpec,
    private val vehicleId: String,
    label: (Int, Sourced<*>?) -> String,
    field: (LinearLayout, String, Any?, Boolean) -> EditText,
) {
    private val ctx = form.context
    private val capacity =
        field(form, label(R.string.volt_garage_edit_battery, battery.usableKwh), battery.usableKwh?.value, false)
    private val consumption = field(
        form,
        label(R.string.volt_garage_edit_ev_consumption, battery.consumptionWhKm),
        battery.consumptionWhKm?.value?.div(VoltGarageFragment.WH_KM_PER_KWH_100KM),
        false,
    )
    private val range = field(form, ctx.getString(R.string.volt_a6_garage_range), null, false)
    private val health =
        field(form, ctx.getString(R.string.volt_a6_garage_health), battery.healthPercent?.value, false)
    private val dc = field(form, label(R.string.volt_garage_edit_dc, battery.maxDcKw), battery.maxDcKw?.value, false)
    private val ac = field(form, label(R.string.volt_garage_edit_ac, battery.maxAcKw), battery.maxAcKw?.value, false)

    fun applyTo(vehicle: GarageVehicle): GarageVehicle = vehicle.corrected(
        usableKwh = decimal(capacity),
        consumptionWhKm = shownMean() ?: decimal(consumption)?.times(VoltGarageFragment.WH_KM_PER_KWH_100KM),
        maxDcKw = decimal(dc),
        maxAcKw = decimal(ac),
        healthPercent = decimal(health),
    )

    /** The range the car shows says its mean consumption, for the active vehicle only: its level is the one known. */
    private fun shownMean(): Double? {
        val km = decimal(range)?.takeIf { VoltGarage.selected(ctx)?.id == vehicleId }
        val level = VoltVehicle.freshBattery()?.socPercent
        if (km == null || level == null) return null
        return DashboardFigures.meanFromRange(km, level, VoltVehicle.capacity().effectiveKwh)
    }

    private fun decimal(field: EditText): Double? =
        field.text.toString().trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
}

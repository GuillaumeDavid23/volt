package fr.hexoria.volt.app

import android.widget.EditText
import android.widget.LinearLayout
import app.organicmaps.R
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.garage.BatterySpec
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.garage.TypedLimits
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

    /** Every field is looked at, so that each wrong one says it. */
    fun isPlausible(): Boolean = listOf(
        capacity.isPlausible(TypedLimits.USABLE_KWH),
        consumption.isPlausible(TypedLimits.KWH_PER_100KM),
        range.isPlausible(TypedLimits.RANGE_KM),
        health.isPlausible(TypedLimits.HEALTH_PERCENT),
        dc.isPlausible(TypedLimits.DC_KW),
        ac.isPlausible(TypedLimits.AC_KW),
    ).all { it }

    fun applyTo(vehicle: GarageVehicle): GarageVehicle = vehicle.corrected(
        usableKwh = capacity.typedNumber(),
        consumptionWhKm = shownMean() ?: consumption.typedNumber()?.times(VoltGarageFragment.WH_KM_PER_KWH_100KM),
        maxDcKw = dc.typedNumber(),
        maxAcKw = ac.typedNumber(),
        healthPercent = health.typedNumber(),
    )

    /** The range the car shows says its mean consumption, for the active vehicle only: its level is the one known. */
    private fun shownMean(): Double? {
        val km = range.typedNumber()?.takeIf { VoltGarage.selected(ctx)?.id == vehicleId }
        val level = VoltVehicle.freshBattery()?.socPercent
        if (km == null || level == null) return null
        return DashboardFigures.meanFromRange(km, level, VoltVehicle.capacity().effectiveKwh)
    }
}

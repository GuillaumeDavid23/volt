package fr.hexoria.volt.app

import android.content.DialogInterface
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.ui.VoltForm
import fr.hexoria.volt.app.ui.VoltFuelText
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.HybridKind
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.TypedLimits
import java.text.NumberFormat

/** Fuel part of « Modifier » in the garage: tank, what is left, which hybrid, and « J'ai fait le plein ». */
class VoltFuelForm(
    private val form: LinearLayout,
    private val vehicle: GarageVehicle,
    private val field: (LinearLayout, String, Any?, Boolean) -> EditText,
) {
    private val ctx = form.context
    private val tank: EditText =
        field(form, ctx.getString(R.string.volt_fuel_tank), vehicle.fuel?.tankLiters?.value, false)
    private val shown = VoltFuel.tank(ctx, vehicle.id).level()?.value
    private val level: EditText = field(form, ctx.getString(R.string.volt_fuel_level), shown, false)
    private var typedBefore = level.text.toString()
    private val fuels = PETROLS.takeIf { vehicle.fuel?.fuel in it }
    private val type: Spinner? = fuels?.let { list ->
        choice(R.string.volt_fuel_type_title, list.map(VoltFuelText::name), list.indexOf(vehicle.fuel?.fuel))
    }
    private val hybrid: Spinner? = if (vehicle.powertrain == Powertrain.HYBRID) hybridChoice() else null

    init {
        form.addView(
            Button(ctx, null, android.R.attr.borderlessButtonStyle).apply {
                text = ctx.getString(R.string.volt_fuel_filled)
                setOnClickListener { askFill() }
            },
        )
    }

    fun isPlausible(): Boolean = tank.isPlausible(TypedLimits.TANK_LITERS)

    /** [now] with the fuel chosen, when the driver changed it; before the figures typed, which are for that fuel. */
    fun fuelOf(now: GarageVehicle): GarageVehicle =
        fuels?.get(type!!.selectedItemPosition)?.takeIf { it != vehicle.fuel?.fuel }?.let(now::runningOn) ?: now

    /** Saves the level when the driver changed it, and gives [fixed] with the kind of hybrid chosen. */
    fun applyTo(corrected: GarageVehicle): GarageVehicle {
        val fixed = corrected.corrected(tankLiters = tank.typedNumber())
        saveLevel(fixed)
        val kind = hybrid?.let { KINDS[it.selectedItemPosition] } ?: return fixed
        // « Je ne sais pas » leaves the name of the car decide.
        return fixed.copy(fuel = fixed.fuel?.copy(hybrid = kind.takeIf { it != HybridKind.UNKNOWN }))
    }

    private fun saveLevel(of: GarageVehicle) {
        val typed = level.text.toString()
        val most = of.fuel?.tankLiters?.value ?: Double.MAX_VALUE
        if (typed != typedBefore) decimal(typed)?.let { VoltFuel.typed(ctx, vehicle.id, it.coerceAtMost(most)) }
    }

    private fun hybridChoice(): Spinner = choice(
        R.string.volt_fuel_hybrid_title,
        listOf(R.string.volt_fuel_hybrid_unknown, R.string.volt_fuel_hybrid_full, R.string.volt_fuel_hybrid_mild),
        KINDS.indexOf(vehicle.hybridKind()),
    )

    private fun choice(title: Int, names: List<Int>, selected: Int): Spinner =
        VoltForm.select(form, ctx.getString(title), names.map(ctx::getString), selected)

    private fun askFill() {
        val box = VoltForm.column(ctx)
        val liters = field(box, ctx.getString(R.string.volt_fuel_filled_liters), null, false)
        val full = VoltForm.toggle(box, ctx.getString(R.string.volt_fuel_filled_full), true)
        val odometer = field(box, ctx.getString(R.string.volt_fuel_filled_odometer), null, false)
        odometer.inputType = InputType.TYPE_CLASS_NUMBER
        val builder = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_fuel_filled)
            .setPositiveButton(R.string.volt_form_save, null)
            .setNegativeButton(R.string.cancel, null)
        val dialog = VoltForm.show(builder, box)
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            // The size may have been typed just now, in the form below.
            val car = vehicle.corrected(tankLiters = tank.typedNumber()?.takeIf { it in TypedLimits.TANK_LITERS })
            val added = decimal(liters.text.toString())?.takeIf { it > 0 }
            val size = car.fuel?.tankLiters?.value?.takeIf { full.isChecked }
            if (added == null && size == null) {
                liters.error = ctx.getString(R.string.volt_fuel_filled_missing)
                liters.requestFocus()
                return@setOnClickListener
            }
            saveLevel(car)
            // A full tank whose litres are not given sets the level, and teaches nothing of the consumption.
            val km = if (added == null) null else decimal(odometer.text.toString())
            VoltFuel.filled(ctx, car, added ?: size!!, full.isChecked, km)
            showLevel()
            dialog.dismiss()
        }
    }

    /** The level as it is now, not taken for one the driver typed. */
    private fun showLevel() {
        val now = VoltFuel.tank(ctx, vehicle.id).level()?.value ?: return
        level.setText(NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(now))
        typedBefore = level.text.toString()
    }

    private fun decimal(text: String): Double? =
        text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() }

    companion object {
        internal val PETROLS = listOf(FuelType.SP95_E10, FuelType.SP95, FuelType.SP98, FuelType.E85, FuelType.LPG)
        private val KINDS = listOf(HybridKind.UNKNOWN, HybridKind.FULL, HybridKind.MILD)
    }
}

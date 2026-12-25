package fr.hexoria.volt.app

import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.ui.VoltFuelText
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.HybridKind
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.TypedLimits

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
    private val typedBefore = level.text.toString()
    private val fuels =
        listOf(FuelType.SP95_E10, FuelType.SP95, FuelType.SP98, FuelType.E85, FuelType.LPG)
            .takeIf { vehicle.fuel?.fuel in it }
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
        val typed = level.text.toString()
        val most = fixed.fuel?.tankLiters?.value ?: Double.MAX_VALUE
        if (typed != typedBefore) decimal(typed)?.let { VoltFuel.typed(ctx, vehicle.id, it.coerceAtMost(most)) }
        val kind = hybrid?.let { KINDS[it.selectedItemPosition] } ?: return fixed
        // « Je ne sais pas » leaves the name of the car decide.
        return fixed.copy(fuel = fixed.fuel?.copy(hybrid = kind.takeIf { it != HybridKind.UNKNOWN }))
    }

    private fun hybridChoice(): Spinner = choice(
        R.string.volt_fuel_hybrid_title,
        listOf(R.string.volt_fuel_hybrid_unknown, R.string.volt_fuel_hybrid_full, R.string.volt_fuel_hybrid_mild),
        KINDS.indexOf(vehicle.hybridKind()),
    )

    private fun choice(title: Int, names: List<Int>, selected: Int): Spinner {
        form.addView(
            TextView(ctx).apply {
                text = ctx.getString(title)
                setTextAppearance(R.style.Volt_TextAppearance_Label)
                setPadding(0, resources.getDimensionPixelSize(R.dimen.volt_space_l), 0, 0)
            },
        )
        val spinner = Spinner(ctx).apply {
            adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, names.map(ctx::getString))
            setSelection(selected)
        }
        form.addView(spinner)
        return spinner
    }

    private fun askFill() {
        val pad = ctx.resources.getDimensionPixelSize(R.dimen.volt_space_l)
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, 0)
        }
        val liters = field(box, ctx.getString(R.string.volt_fuel_filled_liters), null, false)
        val full = CheckBox(ctx).apply {
            text = ctx.getString(R.string.volt_fuel_filled_full)
            isChecked = true
        }
        box.addView(full)
        val odometer = field(box, ctx.getString(R.string.volt_fuel_filled_odometer), null, false)
        odometer.inputType = InputType.TYPE_CLASS_NUMBER
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_fuel_filled)
            .setView(box)
            .setPositiveButton(R.string.ok) { _, _ ->
                val added = decimal(liters.text.toString()) ?: return@setPositiveButton
                VoltFuel.filled(ctx, vehicle, added, full.isChecked, decimal(odometer.text.toString()))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun decimal(text: String): Double? =
        text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() }

    private companion object {
        val KINDS = listOf(HybridKind.UNKNOWN, HybridKind.FULL, HybridKind.MILD)
    }
}

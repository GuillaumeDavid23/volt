package fr.hexoria.volt.app.ui

import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltFuel
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Provenance
import java.text.NumberFormat
import kotlin.math.roundToInt

/** Fuel left in a car without a traction battery, where the others show their battery level. */
data class VoltFuelLevel(val liters: String?, val percent: Int?, val origin: String, val rangeKm: Int?) {
    companion object {
        /** Null for a car with a battery, or without any vehicle: those keep the battery level. */
        fun of(context: Context): VoltFuelLevel? {
            val vehicle = fuelOnly(context) ?: return null
            val level = VoltFuel.level(context)
                ?: return VoltFuelLevel(null, null, context.getString(R.string.volt_a6_fuel_set), null)
            val number = NumberFormat.getNumberInstance(context.resources.configuration.locales[0])
                .apply { maximumFractionDigits = 0 }.format(level.value)
            return VoltFuelLevel(
                context.getString(R.string.volt_a6_fuel_liters, number),
                vehicle.fuel?.tankLiters?.let { (level.value / it.value * PERCENT).roundToInt().coerceIn(0, PERCENT) },
                context.getString(originLabel(level.provenance)),
                VoltFuel.rangeKm(context),
            )
        }

        /**
         * « Que montre la jauge ? »: five answers when the size of the tank is known, else litres. Nothing else is
         * asked.
         */
        fun ask(context: Context, onDone: () -> Unit) {
            val vehicle = fuelOnly(context) ?: return
            val size = vehicle.fuel?.tankLiters?.value ?: return askLiters(context, vehicle, onDone)
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.volt_a6_fuel_gauge)
                .setItems(context.resources.getStringArray(R.array.volt_a6_fuel_gauge_levels)) { _, which ->
                    VoltFuel.typed(context, vehicle.id, size * SHARES[which])
                    onDone()
                }
                .setNeutralButton(R.string.volt_a6_fuel_in_liters) { _, _ -> askLiters(context, vehicle, onDone) }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        private fun askLiters(context: Context, vehicle: GarageVehicle, onDone: () -> Unit) {
            val field = EditText(context).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                hint = context.getString(R.string.volt_fuel_level)
            }
            val pad = context.resources.getDimensionPixelSize(R.dimen.volt_space_l)
            val box = FrameLayout(context).apply {
                setPadding(pad, pad, pad, 0)
                addView(field)
            }
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.volt_fuel_level)
                .setView(box)
                .setPositiveButton(R.string.ok) { _, _ ->
                    val liters = field.text.toString().toDoubleOrNull() ?: return@setPositiveButton
                    val most = vehicle.fuel?.tankLiters?.value ?: MOST_LITERS
                    VoltFuel.typed(context, vehicle.id, liters.coerceAtMost(most))
                    onDone()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        private fun originLabel(provenance: Provenance) = when (provenance) {
            Provenance.MEASURED -> R.string.volt_a6_fuel_from_car
            Provenance.MANUAL -> R.string.volt_a6_fuel_from_driver
            else -> R.string.volt_a6_fuel_estimated
        }

        private fun fuelOnly(context: Context): GarageVehicle? =
            VoltGarage.selected(context)?.takeIf { !it.powertrain.hasBattery }

        /** Same order as volt_a6_fuel_gauge_levels; « presque vide » counts a tenth. */
        private val SHARES = listOf(1.0, 0.75, 0.5, 0.25, 0.1)
        private const val PERCENT = 100

        /** Larger than any car's or van's tank. */
        private const val MOST_LITERS = 150.0
    }
}

package fr.hexoria.volt.app.ui

import android.content.Context
import android.text.InputType
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltFuel
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Provenance
import java.text.NumberFormat
import kotlin.math.roundToInt

/** Fuel left in the active car: in place of a battery level, or beside it for a plug-in hybrid. */
data class VoltFuelLevel(val liters: String?, val percent: Int?, val origin: String, val rangeKm: Int?) {
    companion object {
        /** Null for a car with a battery, or without any vehicle: those keep the battery level. */
        fun of(context: Context): VoltFuelLevel? {
            return read(context, burning(context)?.takeIf { !it.powertrain.hasBattery } ?: return null)
        }

        /** The tank of a car that has a battery too; null for the others. */
        fun besideBattery(context: Context): VoltFuelLevel? =
            burning(context)?.takeIf { it.powertrain.hasBattery }?.let { read(context, it) }

        private fun read(context: Context, vehicle: GarageVehicle): VoltFuelLevel {
            val level = VoltFuel.level(context)
                ?: return VoltFuelLevel(null, null, context.getString(R.string.volt_a6_fuel_set), null)
            val number = NumberFormat.getNumberInstance(uiLocale(context))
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
            val vehicle = burning(context) ?: return
            if (vehicle.fuel?.tankLiters == null) return askLiters(context, vehicle, onDone)
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.volt_a6_fuel_gauge)
                .setItems(context.resources.getStringArray(R.array.volt_a6_fuel_gauge_levels)) { _, which ->
                    gauge(context, which)
                    onDone()
                }
                .setNeutralButton(R.string.volt_a6_fuel_in_liters) { _, _ -> askLiters(context, vehicle, onDone) }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        /** The gauge shows the answer [which] of volt_a6_fuel_gauge_levels. */
        internal fun gauge(context: Context, which: Int) {
            val vehicle = burning(context) ?: return
            val size = vehicle.fuel?.tankLiters?.value ?: return
            VoltFuel.typed(context, vehicle.id, size * SHARES[which])
        }

        /** Nobody said lately what is left in the tank of a car without battery, and its gauge can be asked for. */
        internal fun isGaugeMissing(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
            val vehicle = burning(context)?.takeIf { !it.powertrain.hasBattery } ?: return false
            if (vehicle.fuel?.tankLiters == null) return false
            val saidMs = VoltFuel.level(context)?.asOfMs ?: return true
            return nowMs - saidMs > RECENT_MS
        }

        private fun askLiters(context: Context, vehicle: GarageVehicle, onDone: () -> Unit) {
            val form = VoltForm.column(context)
            val field = VoltForm.bare(context, InputType.TYPE_CLASS_NUMBER, null)
            form.addView(field)
            val builder = MaterialAlertDialogBuilder(context)
                .setTitle(R.string.volt_fuel_level)
                .setPositiveButton(R.string.ok) { _, _ ->
                    val liters = field.text.toString().toDoubleOrNull() ?: return@setPositiveButton
                    val most = vehicle.fuel?.tankLiters?.value ?: MOST_LITERS
                    VoltFuel.typed(context, vehicle.id, liters.coerceAtMost(most))
                    onDone()
                }
                .setNegativeButton(R.string.cancel, null)
            VoltForm.show(builder, form)
        }

        private fun originLabel(provenance: Provenance) = when (provenance) {
            Provenance.MEASURED -> R.string.volt_a6_fuel_from_car
            Provenance.MANUAL -> R.string.volt_a6_fuel_from_driver
            else -> R.string.volt_a6_fuel_estimated
        }

        private fun burning(context: Context): GarageVehicle? =
            VoltGarage.selected(context)?.takeIf { it.powertrain.burnsFuel }

        /** Same order as volt_a6_fuel_gauge_levels; « presque vide » counts a tenth. */
        private val SHARES = listOf(1.0, 0.75, 0.5, 0.25, 0.1)
        private const val PERCENT = 100

        /** The car may have been driven, or filled up, without VoltNav since. */
        private const val RECENT_MS = 3 * 24 * 3_600_000L

        /** Larger than any car's or van's tank. */
        private const val MOST_LITERS = 150.0
    }
}

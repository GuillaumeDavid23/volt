package fr.hexoria.volt.app.ui

import android.content.Context
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltFuel
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.TariffDefaults
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.garage.TollClass

/** Reads the form into tariffs, at the given time. */
private typealias Reader = (EnergyTariffs, Long) -> EnergyTariffs

/**
 * Energy prices of one vehicle (A3-5): home, off-peak and its share, public AC and DC for an electric car, the pump
 * price for a combustion one. Fields are prefilled with the driver's price or the labelled indicative one.
 */
object VoltTariffsDialog {
    /** The form shown; [onSaved] must not hold a screen that is made again when the phone is turned. */
    @JvmStatic
    fun show(ctx: Context, vehicle: GarageVehicle, onSaved: () -> Unit): View {
        val form = VoltForm.column(ctx)
        val readers = listOfNotNull(
            vehicle.battery?.let { electricFields(form, vehicle.tariffs) },
            vehicle.fuel?.let { fuelFields(form, vehicle.tariffs, VoltFuel.tariffs(ctx, vehicle).fuelEurPerLiter) },
        )
        val tollClass = tollClassField(form, vehicle)
        VoltForm.note(form, ctx.getString(R.string.volt_tariff_note))
        val builder = MaterialAlertDialogBuilder(ctx)
            .setTitle(ctx.getString(R.string.volt_tariff_title, vehicle.name))
            .setPositiveButton(R.string.volt_form_save) { _, _ ->
                val now = System.currentTimeMillis()
                VoltGarage.update(ctx) { garage ->
                    garage.edit(vehicle.id) { v ->
                        v.copy(
                            tariffs = readers.fold(v.tariffs) { acc, read ->
                                read(acc, now)
                            },
                            tollClass = tollClass(),
                        )
                    }
                }
                onSaved()
            }
            .setNegativeButton(R.string.cancel, null)
            .apply {
                if (vehicle.battery != null) {
                    setNeutralButton(R.string.volt_choice_button) { _, _ ->
                        VoltGarage.get(ctx).vehicles.firstOrNull { it.id == vehicle.id }
                            ?.let { VoltChargeChoiceDialog.show(ctx, it, onSaved) }
                    }
                }
            }
        val dialog = VoltForm.show(builder, form)
        VoltTurnedForm.keep(dialog, form) { turned ->
            VoltGarage.get(turned).vehicles.firstOrNull { it.id == vehicle.id }?.let { show(turned, it, onSaved) }
        }
        return form
    }

    private fun electricFields(form: LinearLayout, t: EnergyTariffs): Reader {
        val shown = TariffDefaults.filled(t)
        val home = field(form, R.string.volt_tariff_home, shown.homeEurPerKwh)
        val offPeak = field(form, R.string.volt_tariff_off_peak, shown.homeOffPeakEurPerKwh)
        val share = field(form, R.string.volt_tariff_off_peak_share, null, t.offPeakShare * PERCENT)
        val ac = field(form, R.string.volt_tariff_public_ac, shown.publicAcEurPerKwh)
        val dc = field(form, R.string.volt_tariff_public_dc, shown.publicDcEurPerKwh)
        return { acc, now ->
            acc.copy(
                homeEurPerKwh = TariffDefaults.typed(t.homeEurPerKwh, shown.homeEurPerKwh, home.number(), now),
                homeOffPeakEurPerKwh = TariffDefaults.typed(t.homeOffPeakEurPerKwh, null, offPeak.number(), now),
                offPeakShare = ((share.number() ?: 0.0) / PERCENT).coerceIn(0.0, 1.0),
                publicAcEurPerKwh = TariffDefaults.typed(
                    t.publicAcEurPerKwh,
                    shown.publicAcEurPerKwh,
                    ac.number(),
                    now,
                ),
                publicDcEurPerKwh = TariffDefaults.typed(
                    t.publicDcEurPerKwh,
                    shown.publicDcEurPerKwh,
                    dc.number(),
                    now,
                ),
            )
        }
    }

    private fun fuelFields(form: LinearLayout, t: EnergyTariffs, shown: Sourced<Double>?): Reader {
        val fuel = field(form, R.string.volt_tariff_fuel, shown)
        return { acc, now ->
            acc.copy(fuelEurPerLiter = TariffDefaults.typed(t.fuelEurPerLiter, shown, fuel.number(), now))
        }
    }

    /**
     * Toll class (A3-6): the driver's choice, else the one derived from the size, else « unknown », in which case
     * tolls stay « prix inconnu ». Returns what to store.
     */
    private fun tollClassField(form: LinearLayout, vehicle: GarageVehicle): () -> Sourced<TollClass>? {
        val ctx = form.context
        val choices = listOf(null, TollClass.CLASS_1, TollClass.CLASS_2, TollClass.CLASS_5)
        val names = ctx.resources.getStringArray(R.array.volt_toll_classes)
        val spinner = VoltForm.select(
            form,
            ctx.getString(R.string.volt_toll_class),
            names.toList(),
            choices.indexOf(vehicle.effectiveTollClass()?.value),
        )
        return {
            val picked = choices[spinner.selectedItemPosition]
            when {
                picked == vehicle.effectiveTollClass()?.value -> vehicle.tollClass
                picked == null -> null
                else -> Sourced.manual(picked)
            }
        }
    }

    /** Label « Électricité à la maison (€/kWh) », the number field, then where the number comes from. */
    private fun field(parent: LinearLayout, label: Int, value: Sourced<Double>?, raw: Double? = null): EditText {
        val ctx = parent.context
        val origin = when (value?.provenance) {
            null -> null
            Provenance.MANUAL -> ctx.getString(R.string.volt_tariff_yours)
            else -> ctx.getString(R.string.volt_tariff_indicative, value.source.orEmpty())
        }
        val number = value?.value ?: raw?.takeIf { it > 0 }
        return VoltForm.number(parent, ctx.getString(label), number).also {
            if (origin != null) VoltForm.note(parent, origin)
        }
    }

    private fun EditText.number(): Double? = VoltForm.value(this)

    private const val PERCENT = 100.0
}

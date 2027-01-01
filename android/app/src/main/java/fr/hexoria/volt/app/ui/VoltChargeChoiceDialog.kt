package fr.hexoria.volt.app.ui

import android.content.Context
import android.text.InputType
import android.view.View
import android.widget.AdapterView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import androidx.appcompat.widget.SwitchCompat
import androidx.core.widget.doAfterTextChanged
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltMealBreak
import fr.hexoria.volt.app.VoltRouteCharging
import fr.hexoria.volt.ev.ChargerSummary.PowerClass
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.charge.ArrivalMargin
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.charge.ChargeStrategy
import fr.hexoria.volt.ev.garage.GarageVehicle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Charging preferences of one vehicle: strategy, its plugs, the kinds of charge wanted, preferred and avoided networks,
 * the fast food and shops liked, the driver's own prices by network, price and detour limits, and (advanced) the time
 * accepted per euro saved. All optional; the default is Balanced.
 */
object VoltChargeChoiceDialog {
    @JvmStatic
    fun show(ctx: Context, vehicle: GarageVehicle, onSaved: () -> Unit = {}): View {
        val c = vehicle.chargeChoice
        val form = VoltForm.column(ctx)
        val strategies = ChargeStrategy.entries
        val strategy = VoltForm.select(
            form,
            ctx.getString(R.string.volt_choice_strategy),
            ctx.resources.getStringArray(R.array.volt_choice_strategies).toList(),
            strategies.indexOf(c.strategy),
        )
        val plugs = plugs(form, vehicle)
        val powers = powers(form, c)
        val hideSlow = VoltForm.toggle(form, ctx.getString(R.string.volt_choice_hide_slow), c.hideSlow)
        VoltForm.note(form, ctx.getString(R.string.volt_choice_hide_slow_note))
        val preferred = c.preferredNetworks.toMutableSet()
        val avoided = c.avoidedNetworks.toMutableSet()
        networks(form, R.string.volt_choice_preferred, preferred)
        networks(form, R.string.volt_choice_avoided, avoided)
        val brands = VoltMealText.brands(form)
        VoltForm.note(form, ctx.getString(R.string.volt_choice_brands_note))
        val (reserve, strict) = reserveFields(form, c)
        val prices = pricesField(form, c)
        val limits = listOf(c.maxEurPerKwh, c.maxDetourMin, c.secondsPerEuro)
        val rare = VoltForm.folded(form, ctx.getString(R.string.volt_form_advanced), limits.any { it != null })
        val maxPrice = numberField(rare, R.string.volt_choice_max_price, c.maxEurPerKwh)
        val maxDetour = numberField(rare, R.string.volt_choice_max_detour, c.maxDetourMin)
        val perEuro = numberField(rare, R.string.volt_choice_seconds_per_euro, c.secondsPerEuro)
        perEuro.hint = ctx.getString(R.string.volt_choice_seconds_per_euro_hint, c.strategy.secondsPerEuro.roundToInt())
        VoltForm.note(form, ctx.getString(R.string.volt_choice_note))
        val builder = MaterialAlertDialogBuilder(ctx)
            .setTitle(ctx.getString(R.string.volt_choice_title, vehicle.name))
            .setPositiveButton(R.string.volt_form_save) { _, _ ->
                val wanted = powers()
                val choice = ChargeChoicePrefs(
                    strategy = strategies[strategy.selectedItemPosition],
                    secondsPerEuro = perEuro.positive(),
                    preferredNetworks = preferred - avoided,
                    avoidedNetworks = avoided.toSet(),
                    subscriptions = parsePrices(prices.text.toString()),
                    maxEurPerKwh = maxPrice.positive(),
                    maxDetourMin = maxDetour.positive(),
                    arrivalReservePercent = reserve.positive()?.coerceAtMost(MAX_RESERVE_PERCENT),
                    strictReserve = strict.isChecked,
                    // Normal charging asked for is not hidden.
                    hideSlow = hideSlow.isChecked && PowerClass.NORMAL !in wanted,
                    powers = wanted,
                )
                save(ctx, vehicle, choice, plugs())
                VoltMealBreak.brands = brands.toSet()
                onSaved()
            }
            .setNegativeButton(R.string.cancel, null)
        val dialog = VoltForm.show(builder, form)
        VoltTurnedForm.keep(dialog, form) { turned ->
            VoltGarage.get(turned).vehicles.firstOrNull { it.id == vehicle.id }?.let { show(turned, it, onSaved) }
        }
        return form
    }

    private fun save(ctx: Context, vehicle: GarageVehicle, choice: ChargeChoicePrefs, plugs: Set<Connector>) =
        VoltGarage.update(ctx) { garage ->
            garage.edit(vehicle.id) { it.copy(chargeChoice = choice, battery = it.battery?.copy(connectors = plugs)) }
        }

    private fun pricesField(form: LinearLayout, c: ChargeChoicePrefs): EditText = VoltForm.field(
        form,
        form.context.getString(R.string.volt_choice_network_prices),
        c.subscriptions.entries.joinToString("\n") { "${it.key} : ${number(it.value)}" },
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
        form.context.getString(R.string.volt_choice_network_prices_hint),
    )

    /** Battery wanted on arrival and whether it is strict (Hesdin: a short charge just before arriving). */
    private fun reserveFields(form: LinearLayout, c: ChargeChoicePrefs): Pair<EditText, SwitchCompat> {
        val ctx = form.context
        val byDefault = PlannerPreferences().arrivalMinSocPercent.roundToInt()
        val margins = ctx.resources.getStringArray(R.array.volt_choice_margins)
        val names = listOf(ctx.getString(R.string.volt_choice_margin_default, byDefault)) +
            ArrivalMargin.entries.map { "${margins[it.ordinal]} (${it.percent.roundToInt()} %)" } +
            ctx.getString(R.string.volt_choice_margin_own)
        val margin = VoltForm.select(
            form,
            ctx.getString(R.string.volt_choice_margin),
            names,
            marginIndex(c.arrivalReservePercent),
        )
        val reserve = numberField(form, R.string.volt_choice_reserve, c.arrivalReservePercent)
        reserve.hint = ctx.getString(R.string.volt_choice_reserve_hint, byDefault)
        VoltForm.note(form, ctx.getString(R.string.volt_choice_margin_note))
        together(margin, reserve)
        val strict = VoltForm.toggle(form, ctx.getString(R.string.volt_choice_reserve_strict), c.strictReserve)
        VoltForm.note(form, ctx.getString(R.string.volt_choice_reserve_strict_note))
        return reserve to strict
    }

    /** Default first, then the margins, then a level of the driver's own. */
    private fun marginIndex(percent: Double?): Int =
        if (percent == null) 0 else 1 + (ArrivalMargin.of(percent)?.ordinal ?: ArrivalMargin.entries.size)

    /** A margin chosen writes its level, a level typed shows its margin: one setting, two ways to give it. */
    private fun together(margin: Spinner, reserve: EditText) {
        reserve.doAfterTextChanged {
            val i = marginIndex(reserve.positive())
            if (margin.selectedItemPosition != i) margin.setSelection(i)
        }
        margin.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, i: Int, id: Long) {
                if (i == marginIndex(reserve.positive())) return
                when (i) {
                    0 -> reserve.setText("")
                    in 1..ArrivalMargin.entries.size -> reserve.setText(number(ArrivalMargin.entries[i - 1].percent))
                    else -> reserve.requestFocus()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    /** « Ionity : 0,35 » per line; lines that do not read are ignored. */
    internal fun parsePrices(text: String): Map<String, Double> = text.lines().mapNotNull { line ->
        val cut = line.lastIndexOfAny(charArrayOf(':', '='))
        if (cut <= 0) return@mapNotNull null
        val name = line.substring(0, cut).trim()
        val price = line.substring(cut + 1).trim().replace(',', '.').toDoubleOrNull()
        if (name.isEmpty() || price == null || price <= 0) null else name to price
    }.toMap()

    private fun networks(form: LinearLayout, title: Int, chosen: MutableSet<String>) =
        VoltForm.several(form, title, R.string.volt_choice_none, chosen) { VoltRouteCharging.networks }

    /** The plugs of the car: what the catalogue says, or what was assumed of a car typed by hand, to correct. */
    private fun plugs(form: LinearLayout, vehicle: GarageVehicle): () -> Set<Connector> {
        val names = listOf(
            Connector.CCS to R.string.volt_choice_plug_ccs,
            Connector.TYPE2 to R.string.volt_connector_type2,
            Connector.CHADEMO to R.string.volt_connector_chademo,
        )
        val has = vehicle.battery?.connectors.orEmpty()
        val chosen = VoltForm.chips(form, R.string.volt_choice_plugs, names, has)
        VoltForm.note(form, form.context.getString(R.string.volt_choice_plugs_note))
        // A car without any plug could charge nowhere: nothing ticked changes nothing.
        return { chosen().ifEmpty { has } }
    }

    private fun powers(form: LinearLayout, c: ChargeChoicePrefs): () -> Set<PowerClass> {
        val names = listOf(
            PowerClass.NORMAL to R.string.volt_choice_power_normal,
            PowerClass.FAST to R.string.volt_choice_power_fast,
            PowerClass.ULTRA_FAST to R.string.volt_choice_power_ultra,
        )
        val chosen = VoltForm.chips(form, R.string.volt_choice_powers, names, c.powers)
        VoltForm.note(form, form.context.getString(R.string.volt_choice_powers_note))
        // All of them is no wish.
        return { chosen().takeIf { it.size < names.size }.orEmpty() }
    }

    private fun numberField(form: LinearLayout, label: Int, value: Double?): EditText =
        VoltForm.number(form, form.context.getString(label), value)

    private fun number(v: Double) = String.format(Locale.ROOT, "%.3f", v).trimEnd('0').trimEnd('.')

    /** A reserve above half the battery would turn every trip into charging stops: a typing error. */
    private const val MAX_RESERVE_PERCENT = 50.0

    private fun EditText.positive(): Double? = VoltForm.value(this)?.takeIf { it > 0 }
}

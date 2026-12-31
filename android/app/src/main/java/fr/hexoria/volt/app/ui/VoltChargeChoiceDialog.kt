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
import fr.hexoria.volt.app.VoltRouteCharging
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.charge.ArrivalMargin
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.charge.ChargeStrategy
import fr.hexoria.volt.ev.charge.FavouriteChargers
import fr.hexoria.volt.ev.garage.GarageVehicle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Charging preferences of one vehicle: strategy, preferred and avoided networks, the driver's own prices by network,
 * price and detour limits, and (advanced) the time accepted per euro saved. All optional; the default is Balanced.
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
        val hideSlow = VoltForm.toggle(form, ctx.getString(R.string.volt_choice_hide_slow), c.hideSlow)
        VoltForm.note(form, ctx.getString(R.string.volt_choice_hide_slow_note))
        val preferred = c.preferredNetworks.toMutableSet()
        val avoided = c.avoidedNetworks.toMutableSet()
        networks(form, R.string.volt_choice_preferred, preferred)
        networks(form, R.string.volt_choice_avoided, avoided)
        val favourites = c.favouriteStations.toMutableMap()
        favourites(form, favourites)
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
                    hideSlow = hideSlow.isChecked,
                    favouriteStations = favourites.toMap(),
                )
                VoltGarage.update(ctx) { garage ->
                    garage.edit(vehicle.id) { it.copy(chargeChoice = choice) }
                }
                onSaved()
            }
            .setNegativeButton(R.string.cancel, null)
        val dialog = VoltForm.show(builder, form)
        VoltTurnedForm.keep(dialog, form) { turned ->
            VoltGarage.get(turned).vehicles.firstOrNull { it.id == vehicle.id }?.let { show(turned, it, onSaved) }
        }
        return form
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

    private fun networks(form: LinearLayout, title: Int, chosen: MutableSet<String>) {
        val ctx = form.context
        val button = VoltForm.opener(form, ctx.getString(title))
        fun refresh() {
            button.text = chosen.sorted().joinToString(", ").ifEmpty { ctx.getString(R.string.volt_choice_none) }
        }
        refresh()
        button.tag = object : VoltTurnedForm.Held {
            override var value: String
                get() = chosen.joinToString("\n")
                set(names) {
                    chosen.clear()
                    chosen += names.lines().filter { it.isNotEmpty() }
                    refresh()
                }
        }
        button.setOnClickListener {
            val all = (VoltRouteCharging.networks + chosen).distinct()
            val checked = BooleanArray(all.size) { all[it] in chosen }
            MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setMultiChoiceItems(all.toTypedArray(), checked) { _, i, on -> checked[i] = on }
                .setPositiveButton(R.string.ok) { _, _ ->
                    chosen.clear()
                    all.filterIndexed { i, _ -> checked[i] }.forEach { chosen += it }
                    refresh()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    /** The preferred chargers, to take off here; they are added from the map (« Préférer cette borne »). */
    private fun favourites(form: LinearLayout, chosen: MutableMap<String, String>) {
        val ctx = form.context
        val button = VoltForm.opener(form, ctx.getString(R.string.volt_favourite_list))
        VoltForm.note(
            form,
            ctx.getString(
                R.string.volt_favourite_note,
                VoltTripSheetView.duration(ctx, FavouriteChargers.MAX_EXTRA_S),
            ),
        )
        val all = chosen.toList().sortedBy { it.second }
        fun refresh() {
            button.text = chosen.values.sorted().joinToString(", ")
                .ifEmpty { ctx.getString(R.string.volt_favourite_none) }
        }
        refresh()
        button.isEnabled = all.isNotEmpty()
        button.tag = object : VoltTurnedForm.Held {
            override var value: String
                get() = chosen.keys.joinToString("\n")
                set(ids) {
                    chosen.keys.retainAll(ids.lines().toSet())
                    refresh()
                }
        }
        button.setOnClickListener {
            val checked = BooleanArray(all.size) { all[it].first in chosen }
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.volt_favourite_list)
                .setMultiChoiceItems(all.map { it.second }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
                .setPositiveButton(R.string.ok) { _, _ ->
                    chosen.clear()
                    all.filterIndexed { i, _ -> checked[i] }.forEach { (id, name) -> chosen[id] = name }
                    refresh()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun numberField(form: LinearLayout, label: Int, value: Double?): EditText =
        VoltForm.number(form, form.context.getString(label), value)

    private fun number(v: Double) = String.format(Locale.ROOT, "%.3f", v).trimEnd('0').trimEnd('.')

    /** A reserve above half the battery would turn every trip into charging stops: a typing error. */
    private const val MAX_RESERVE_PERCENT = 50.0

    private fun EditText.positive(): Double? = VoltForm.value(this)?.takeIf { it > 0 }
}

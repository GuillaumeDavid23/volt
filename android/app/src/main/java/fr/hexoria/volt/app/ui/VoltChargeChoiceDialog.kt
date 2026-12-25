package fr.hexoria.volt.app.ui

import android.content.Context
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import app.organicmaps.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltRouteCharging
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.charge.ChargeStrategy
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
        val form = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val pad = resources.getDimensionPixelSize(R.dimen.volt_space_l)
            setPadding(pad, pad, pad, 0)
            // The form holds the first focus: no field is selected and no keyboard opens until the driver taps one.
            isFocusableInTouchMode = true
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        }
        form.addView(label(ctx, R.string.volt_choice_strategy))
        val strategies = ChargeStrategy.entries
        val strategy = Spinner(ctx).apply {
            adapter = VoltSelectors.adapter(ctx, ctx.resources.getStringArray(R.array.volt_choice_strategies))
            setSelection(strategies.indexOf(c.strategy))
        }
        form.addView(strategy)
        val preferred = c.preferredNetworks.toMutableSet()
        val avoided = c.avoidedNetworks.toMutableSet()
        form.addView(networksButton(ctx, R.string.volt_choice_preferred, preferred))
        form.addView(networksButton(ctx, R.string.volt_choice_avoided, avoided))
        val prices = pricesField(form, c)
        val maxPrice = numberField(form, R.string.volt_choice_max_price, c.maxEurPerKwh)
        val maxDetour = numberField(form, R.string.volt_choice_max_detour, c.maxDetourMin)
        val perEuro = numberField(form, R.string.volt_choice_seconds_per_euro, c.secondsPerEuro)
        perEuro.hint = ctx.getString(R.string.volt_choice_seconds_per_euro_hint, c.strategy.secondsPerEuro.roundToInt())
        val (reserve, strict) = reserveFields(form, c)
        form.addView(TextView(ctx).apply { setText(R.string.volt_choice_note) })
        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(ctx.getString(R.string.volt_choice_title, vehicle.name))
            .setView(ScrollView(ctx).apply { addView(form) })
            .setPositiveButton(R.string.ok) { _, _ ->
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
                )
                VoltGarage.update(ctx) { garage ->
                    garage.edit(vehicle.id) { it.copy(chargeChoice = choice) }
                }
                onSaved()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
        VoltTurnedForm.keep(dialog, form) { turned ->
            VoltGarage.get(turned).vehicles.firstOrNull { it.id == vehicle.id }?.let { show(turned, it, onSaved) }
        }
        return form
    }

    private fun pricesField(form: LinearLayout, c: ChargeChoicePrefs): EditText {
        form.addView(label(form.context, R.string.volt_choice_network_prices))
        return EditText(form.context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            hint = context.getString(R.string.volt_choice_network_prices_hint)
            setText(c.subscriptions.entries.joinToString("\n") { "${it.key} : ${number(it.value)}" })
            form.addView(this)
        }
    }

    /** Battery wanted on arrival and whether it is strict (Hesdin: a short charge just before arriving). */
    private fun reserveFields(form: LinearLayout, c: ChargeChoicePrefs): Pair<EditText, MaterialCheckBox> {
        val ctx = form.context
        val reserve = numberField(form, R.string.volt_choice_reserve, c.arrivalReservePercent)
        reserve.hint = ctx.getString(
            R.string.volt_choice_reserve_hint,
            PlannerPreferences().arrivalMinSocPercent.roundToInt(),
        )
        val strict = MaterialCheckBox(ctx).apply {
            setText(R.string.volt_choice_reserve_strict)
            isChecked = c.strictReserve
        }
        form.addView(strict)
        form.addView(
            TextView(ctx).apply {
                setText(R.string.volt_choice_reserve_strict_note)
                setTextAppearance(R.style.Volt_TextAppearance_Body_Secondary)
            },
        )
        return reserve to strict
    }

    /** « Ionity : 0,35 » per line; lines that do not read are ignored. */
    internal fun parsePrices(text: String): Map<String, Double> = text.lines().mapNotNull { line ->
        val cut = line.lastIndexOfAny(charArrayOf(':', '='))
        if (cut <= 0) return@mapNotNull null
        val name = line.substring(0, cut).trim()
        val price = line.substring(cut + 1).trim().replace(',', '.').toDoubleOrNull()
        if (name.isEmpty() || price == null || price <= 0) null else name to price
    }.toMap()

    private fun networksButton(ctx: Context, title: Int, chosen: MutableSet<String>): MaterialButton {
        val button = MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
        fun refresh() {
            val names = chosen.sorted().joinToString(", ").ifEmpty { ctx.getString(R.string.volt_choice_none) }
            button.text = ctx.getString(title) + " : " + names
            button.isAllCaps = false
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
        return button
    }

    private fun numberField(form: LinearLayout, label: Int, value: Double?): EditText {
        form.addView(label(form.context, label))
        return EditText(form.context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(value?.let(::number).orEmpty())
            form.addView(this)
        }
    }

    private fun label(ctx: Context, res: Int) = TextView(ctx).apply {
        setText(res)
        setTextAppearance(R.style.Volt_TextAppearance_Label)
        setPadding(0, resources.getDimensionPixelSize(R.dimen.volt_space_m), 0, 0)
    }

    private fun number(v: Double) = String.format(Locale.ROOT, "%.3f", v).trimEnd('0').trimEnd('.')

    /** A reserve above half the battery would turn every trip into charging stops: a typing error. */
    private const val MAX_RESERVE_PERCENT = 50.0

    private fun EditText.positive(): Double? =
        text.toString().trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
}

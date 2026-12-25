package fr.hexoria.volt.app.ui

import android.content.Context
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.core.content.ContextCompat
import app.organicmaps.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltFuelPlan
import fr.hexoria.volt.app.VoltFuelStops
import fr.hexoria.volt.ev.fuel.FuelPrices
import fr.hexoria.volt.ev.refuel.RefuelChoice
import fr.hexoria.volt.ev.refuel.RefuelPlanner
import fr.hexoria.volt.ev.refuel.RefuelPrefs
import fr.hexoria.volt.ev.refuel.RefuelRank

/** Fuel stops of the trip being prepared: the advised ones, the other stations by three rankings, the preferences. */
internal object VoltFuelStopsDialog {
    /** @param onChange something the plan depends on changed. */
    fun show(ctx: Context, shown: VoltFuelPlan.Shown, onChange: () -> Unit) {
        val form = column(ctx)
        val stops = shown.plan.stops
        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(ctx.resources.getQuantityString(R.plurals.volt_fuel_stops_title, stops.size, stops.size))
            .setView(ScrollView(ctx).apply { addView(form) })
            .setPositiveButton(R.string.volt_a6_add_stop) { _, _ -> VoltFuelPlan.add(ctx, stops.map { it.choice }) }
            .setNeutralButton(R.string.volt_fuel_prefs) { _, _ -> prefs(ctx, shown.prices, onChange) }
            .setNegativeButton(R.string.cancel, null)
            .create()
        for (stop in stops) {
            form.addView(text(ctx, choice(ctx, stop.choice), R.style.Volt_TextAppearance_Body))
            form.addView(
                MaterialButton(ctx, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                    setText(R.string.volt_fuel_other_stations)
                    setOnClickListener {
                        dialog.dismiss()
                        others(ctx, stop, shown.prices, onChange)
                    }
                },
            )
        }
        VoltFuelText.coverage(ctx, shown.plan)?.let { form.addView(text(ctx, it, R.style.Volt_TextAppearance_Body)) }
        form.addView(source(ctx, shown.prices))
        dialog.show()
    }

    private fun others(ctx: Context, stop: RefuelPlanner.PlannedRefuel, prices: FuelPrices, onChange: () -> Unit) {
        val form = column(ctx)
        val list = RadioGroup(ctx)
        var picked = stop.choice.stop.id
        fun fill(rank: RefuelRank) {
            list.removeAllViews()
            for (choice in stop.ranked(rank).take(SHOWN)) {
                list.addView(
                    RadioButton(ctx).apply {
                        id = View.generateViewId()
                        text = choice(ctx, choice)
                        isChecked = choice.stop.id == picked
                        minHeight = resources.getDimensionPixelSize(R.dimen.volt_finhome_row_min)
                        val gap = resources.getDimensionPixelSize(R.dimen.volt_space_s)
                        setPadding(paddingLeft, gap, paddingRight, gap)
                        setOnClickListener { picked = choice.stop.id }
                    },
                )
            }
        }
        val ranks = RefuelRank.entries
        val order = Spinner(ctx).apply {
            adapter = VoltSelectors.adapter(ctx, ranks.map { ctx.getString(label(it)) }.toTypedArray())
            setSelection(ranks.indexOf(VoltFuelStops.prefs(ctx).rank))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) =
                    fill(ranks[position])

                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }
        form.addView(text(ctx, ctx.getString(R.string.volt_fuel_rank_title), R.style.Volt_TextAppearance_Label))
        form.addView(order)
        form.addView(list)
        form.addView(source(ctx, prices))
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_fuel_other_stations)
            .setView(ScrollView(ctx).apply { addView(form) })
            .setPositiveButton(R.string.ok) { _, _ ->
                VoltFuelPlan.pick(picked, stop.choice.stop.id)
                onChange()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun prefs(ctx: Context, prices: FuelPrices, onChange: () -> Unit) {
        val p = VoltFuelStops.prefs(ctx)
        val form = column(ctx)
        val brands = prices.stations.mapNotNull { it.brand }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(BRANDS).map { it.key }
        val preferred = p.preferredBrands.toMutableSet()
        val avoided = p.avoidedBrands.toMutableSet()
        form.addView(brandsButton(ctx, R.string.volt_fuel_brands_preferred, brands, preferred))
        form.addView(brandsButton(ctx, R.string.volt_fuel_brands_avoided, brands, avoided))
        val supermarkets = checkBox(ctx, R.string.volt_fuel_supermarkets, p.supermarkets)
        // Nothing to prefer while the file does not say which stations they are.
        if (p.supermarkets || prices.stations.any { it.supermarket == true }) form.addView(supermarkets)
        val detour = numberField(form, R.string.volt_fuel_max_detour, p.maxDetourMin)
        val liters = numberField(form, R.string.volt_fuel_usual_liters, p.liters)
        val e10 = checkBox(ctx, R.string.volt_fuel_accepts_e10, p.acceptsE10)
        form.addView(e10)
        val rank = RadioGroup(ctx)
        RefuelRank.entries.forEach { r ->
            rank.addView(
                RadioButton(ctx).apply {
                    id = View.generateViewId()
                    setText(label(r))
                    tag = r
                    isChecked = r == p.rank
                },
            )
        }
        form.addView(text(ctx, ctx.getString(R.string.volt_fuel_rank_title), R.style.Volt_TextAppearance_Label))
        form.addView(rank)
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_fuel_prefs)
            .setView(ScrollView(ctx).apply { addView(form) })
            .setPositiveButton(R.string.ok) { _, _ ->
                val chosen = rank.findViewById<RadioButton>(rank.checkedRadioButtonId)?.tag as? RefuelRank
                VoltFuelStops.save(
                    ctx,
                    RefuelPrefs(
                        preferredBrands = preferred - avoided,
                        avoidedBrands = avoided,
                        maxDetourMin = detour.positive(),
                        liters = liters.positive(),
                        rank = chosen ?: p.rank,
                        acceptsE10 = e10.isChecked,
                        supermarkets = supermarkets.isChecked,
                    ),
                )
                onChange()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun checkBox(ctx: Context, label: Int, checked: Boolean) = MaterialCheckBox(ctx).apply {
        setText(label)
        isChecked = checked
        buttonTintList = ContextCompat.getColorStateList(ctx, R.color.volt_brand)
    }

    private fun label(rank: RefuelRank) = when (rank) {
        RefuelRank.RECOMMENDED -> R.string.volt_fuel_rank_recommended
        RefuelRank.CHEAPEST -> R.string.volt_fuel_rank_cheapest
        RefuelRank.FASTEST -> R.string.volt_fuel_rank_fastest
    }

    private fun brandsButton(ctx: Context, title: Int, all: List<String>, chosen: MutableSet<String>): MaterialButton {
        val button = MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
        fun refresh() {
            val names = chosen.sorted().joinToString(", ").ifEmpty { ctx.getString(R.string.volt_choice_none) }
            button.text = ctx.getString(R.string.volt_fuel_setting, ctx.getString(title), names)
            button.isAllCaps = false
        }
        refresh()
        button.setOnClickListener {
            val names = (all + chosen).distinct()
            val checked = BooleanArray(names.size) { names[it] in chosen }
            MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setMultiChoiceItems(names.toTypedArray(), checked) { _, i, on -> checked[i] = on }
                .setPositiveButton(R.string.ok) { _, _ ->
                    chosen.clear()
                    chosen += names.filterIndexed { i, _ -> checked[i] }
                    refresh()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        return button
    }

    private fun numberField(form: LinearLayout, label: Int, value: Double?): EditText {
        form.addView(text(form.context, form.context.getString(label), R.style.Volt_TextAppearance_Label))
        return EditText(form.context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(value?.toString()?.removeSuffix(".0").orEmpty())
            form.addView(this)
        }
    }

    private fun EditText.positive(): Double? =
        text.toString().trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }

    private fun source(ctx: Context, prices: FuelPrices) =
        text(ctx, VoltFuelText.source(ctx, prices), R.style.Volt_TextAppearance_Label)

    private fun choice(ctx: Context, choice: RefuelChoice) = VoltStyledText.choice(ctx, VoltFuelText.stop(ctx, choice))

    private fun text(ctx: Context, value: CharSequence, style: Int) = TextView(ctx).apply {
        text = value
        setTextAppearance(style)
        setPadding(0, resources.getDimensionPixelSize(R.dimen.volt_space_m), 0, 0)
    }

    private fun column(ctx: Context) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        val pad = resources.getDimensionPixelSize(R.dimen.volt_space_l)
        setPadding(pad, pad, pad, 0)
        // No field is selected and no keyboard opens until the driver taps one.
        isFocusableInTouchMode = true
        descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
    }

    private const val SHOWN = 8
    private const val BRANDS = 25
}

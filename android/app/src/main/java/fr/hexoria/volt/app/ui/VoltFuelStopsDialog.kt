package fr.hexoria.volt.app.ui

import android.content.Context
import android.view.View
import android.widget.AdapterView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import app.organicmaps.R
import com.google.android.material.button.MaterialButton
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
        val form = VoltForm.column(ctx)
        val stops = shown.plan.stops
        lateinit var dialog: AlertDialog
        val builder = MaterialAlertDialogBuilder(ctx)
            .setTitle(ctx.resources.getQuantityString(R.plurals.volt_fuel_stops_title, stops.size, stops.size))
            .setPositiveButton(R.string.volt_a6_add_stop) { _, _ -> VoltFuelPlan.add(ctx, stops.map { it.choice }) }
            .setNeutralButton(R.string.volt_fuel_prefs) { _, _ -> prefs(ctx, shown.prices, onChange) }
            .setNegativeButton(R.string.cancel, null)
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
        dialog = VoltForm.show(builder, form)
    }

    private fun others(ctx: Context, stop: RefuelPlanner.PlannedRefuel, prices: FuelPrices, onChange: () -> Unit) {
        val form = VoltForm.column(ctx)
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
        val order = VoltForm.select(
            form,
            ctx.getString(R.string.volt_fuel_rank_title),
            ranks.map { ctx.getString(label(it)) },
            ranks.indexOf(VoltFuelStops.prefs(ctx).rank),
        )
        order.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) =
                fill(ranks[position])

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        form.addView(list)
        form.addView(source(ctx, prices))
        val builder = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_fuel_other_stations)
            .setPositiveButton(R.string.volt_form_save) { _, _ ->
                VoltFuelPlan.pick(picked, stop.choice.stop.id)
                onChange()
            }
            .setNegativeButton(R.string.cancel, null)
        VoltForm.show(builder, form)
    }

    private fun prefs(ctx: Context, prices: FuelPrices, onChange: () -> Unit) {
        val p = VoltFuelStops.prefs(ctx)
        val form = VoltForm.column(ctx)
        val brands = prices.stations.mapNotNull { it.brand }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(BRANDS).map { it.key }
        val preferred = p.preferredBrands.toMutableSet()
        val avoided = p.avoidedBrands.toMutableSet()
        brandsOpener(form, R.string.volt_fuel_brands_preferred, brands, preferred)
        brandsOpener(form, R.string.volt_fuel_brands_avoided, brands, avoided)
        val supermarkets = VoltForm.toggle(form, ctx.getString(R.string.volt_fuel_supermarkets), p.supermarkets)
        // Nothing to prefer while the file does not say which stations they are.
        supermarkets.isVisible = p.supermarkets || prices.stations.any { it.supermarket == true }
        val detour = numberField(form, R.string.volt_fuel_max_detour, p.maxDetourMin)
        val liters = numberField(form, R.string.volt_fuel_usual_liters, p.liters)
        val e10 = VoltForm.toggle(form, ctx.getString(R.string.volt_fuel_accepts_e10), p.acceptsE10)
        val ranks = RefuelRank.entries
        val rank = VoltForm.select(
            form,
            ctx.getString(R.string.volt_fuel_rank_title),
            ranks.map { ctx.getString(label(it)) },
            ranks.indexOf(p.rank),
        )
        val builder = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_fuel_prefs)
            .setPositiveButton(R.string.volt_form_save) { _, _ ->
                VoltFuelStops.save(
                    ctx,
                    RefuelPrefs(
                        preferredBrands = preferred - avoided,
                        avoidedBrands = avoided,
                        maxDetourMin = detour.positive(),
                        liters = liters.positive(),
                        rank = ranks[rank.selectedItemPosition],
                        acceptsE10 = e10.isChecked,
                        supermarkets = supermarkets.isChecked,
                    ),
                )
                onChange()
            }
            .setNegativeButton(R.string.cancel, null)
        VoltForm.show(builder, form)
    }

    private fun label(rank: RefuelRank) = when (rank) {
        RefuelRank.RECOMMENDED -> R.string.volt_fuel_rank_recommended
        RefuelRank.CHEAPEST -> R.string.volt_fuel_rank_cheapest
        RefuelRank.FASTEST -> R.string.volt_fuel_rank_fastest
    }

    private fun brandsOpener(form: LinearLayout, title: Int, all: List<String>, chosen: MutableSet<String>) {
        val ctx = form.context
        val button = VoltForm.opener(form, ctx.getString(title))
        fun refresh() {
            button.text = chosen.sorted().joinToString(", ").ifEmpty { ctx.getString(R.string.volt_choice_none) }
        }
        refresh()
        button.setOnClickListener {
            val names = (all + chosen).distinct()
            val checked = BooleanArray(names.size) { names[it] in chosen }
            MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setMultiChoiceItems(names.toTypedArray(), checked) { _, i, on -> checked[i] = on }
                .setPositiveButton(R.string.volt_form_save) { _, _ ->
                    chosen.clear()
                    chosen += names.filterIndexed { i, _ -> checked[i] }
                    refresh()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun numberField(form: LinearLayout, label: Int, value: Double?): EditText =
        VoltForm.number(form, form.context.getString(label), value)

    private fun EditText.positive(): Double? = VoltForm.value(this)?.takeIf { it > 0 }

    private fun source(ctx: Context, prices: FuelPrices) =
        text(ctx, VoltFuelText.source(ctx, prices), R.style.Volt_TextAppearance_Label)

    private fun choice(ctx: Context, choice: RefuelChoice) = VoltStyledText.choice(ctx, VoltFuelText.stop(ctx, choice))

    private fun text(ctx: Context, value: CharSequence, style: Int) = TextView(ctx).apply {
        text = value
        setTextAppearance(style)
        setPadding(0, resources.getDimensionPixelSize(R.dimen.volt_space_m), 0, 0)
    }

    private const val SHOWN = 8
    private const val BRANDS = 25
}

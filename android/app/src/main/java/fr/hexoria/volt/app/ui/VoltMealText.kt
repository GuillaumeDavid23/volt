package fr.hexoria.volt.app.ui

import android.content.Context
import androidx.annotation.StringRes
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltMealBreak
import fr.hexoria.volt.app.VoltTripPrep
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.charge.MealKind
import fr.hexoria.volt.ev.trip.TripOption

/** The meal during a charge, in words: at the stop, and as one line of the trip details. */
object VoltMealText {
    private const val ROUND_M = 10

    /** « Recharge 22 min » ; « Repas et recharge 1 h 05 » when the driver eats there. */
    fun time(ctx: Context, stop: ChargeStop): String = ctx.getString(
        if (stop.meal == null) R.string.volt_trip_charge_time else R.string.volt_meal_time,
        VoltTripSheetView.duration(ctx, stop.chargeTimeS),
    )

    /** « 2 h 17 de charge » for the whole trip; « 2 h 37 d'arrêt » when the driver also eats. */
    fun total(ctx: Context, option: TripOption): String = ctx.getString(
        if (eats(option)) R.string.volt_meal_stopped else R.string.volt_prep_charge_time,
        VoltTripSheetView.duration(ctx, option.chargeS),
    )

    /** The time stopped is not all charging. */
    fun eats(option: TripOption): Boolean = option.stops.any { it.charge.meal != null }

    /** « Boulangerie du Port, à environ 120 m, horaires inconnus » ; null without a meal. */
    fun place(ctx: Context, stop: ChargeStop): String? {
        val meal = stop.meal ?: return null
        val metres = (meal.place.metres / ROUND_M).coerceAtLeast(1) * ROUND_M
        val hours = if (meal.open) R.string.volt_meal_open else R.string.volt_meal_hours_unknown
        return ctx.getString(R.string.volt_meal_place, meal.place.name, metres, ctx.getString(hours))
    }

    /** The line of the trip details; null when the trip runs over no meal, or needs no charge. */
    @JvmStatic
    fun line(ctx: Context): String? {
        if (VoltMealBreak.meals(ctx).isEmpty()) return null
        val kinds = VoltMealBreak.current(ctx) ?: return ctx.getString(R.string.volt_meal_line_ask)
        if (kinds.isEmpty()) return ctx.getString(R.string.volt_meal_line_none)
        val places = VoltTripPrep.options.active?.stops.orEmpty().mapNotNull { it.charge.meal?.place?.name }
        if (places.isEmpty()) return ctx.getString(R.string.volt_meal_line_missed)
        return ctx.getString(R.string.volt_meal_line, places.joinToString(", "))
    }

    /** Changes the answer from the trip details. */
    @JvmStatic
    fun edit(ctx: Context) {
        val kinds = MealKind.entries
        val chosen = (VoltMealBreak.current(ctx)?.ifEmpty { null } ?: VoltMealBreak.last(ctx)).toMutableSet()
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_meal_title)
            .setMultiChoiceItems(
                kinds.map { ctx.getString(name(it)) }.toTypedArray(),
                kinds.map { it in chosen }.toBooleanArray(),
            ) { _, i, on -> if (on) chosen += kinds[i] else chosen -= kinds[i] }
            .setPositiveButton(R.string.volt_form_save) { _, _ -> VoltMealBreak.answer(ctx, chosen) }
            .setNegativeButton(R.string.volt_meal_no) { _, _ -> VoltMealBreak.answer(ctx, emptySet()) }
            .show()
    }

    @JvmStatic
    @StringRes
    fun name(kind: MealKind): Int = when (kind) {
        MealKind.FAST_FOOD -> R.string.volt_meal_fast_food
        MealKind.RESTAURANT -> R.string.volt_meal_restaurant
        MealKind.BAKERY -> R.string.volt_meal_bakery
        MealKind.GROCERY -> R.string.volt_meal_grocery
    }
}

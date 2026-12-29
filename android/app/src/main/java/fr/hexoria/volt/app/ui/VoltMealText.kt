package fr.hexoria.volt.app.ui

import android.content.Context
import android.text.format.DateFormat
import android.widget.LinearLayout
import android.widget.Spinner
import androidx.annotation.StringRes
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltMealBreak
import fr.hexoria.volt.app.VoltMealPause
import fr.hexoria.volt.app.VoltTripPrep
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.charge.MealBrands
import fr.hexoria.volt.ev.charge.MealKind
import fr.hexoria.volt.ev.trip.MealPause
import fr.hexoria.volt.ev.trip.MealStop
import fr.hexoria.volt.ev.trip.MealTimes
import fr.hexoria.volt.ev.trip.TripOption
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt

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
        VoltTripSheetView.duration(ctx, option.stoppedS),
    )

    /** The time stopped is not all charging. */
    fun eats(option: TripOption): Boolean = option.mealS > 0 || option.stops.any { it.charge.meal != null }

    /** « Boulangerie du Port, à environ 120 m, horaires inconnus » ; null without a meal. */
    fun place(ctx: Context, stop: ChargeStop): String? = stop.meal?.let { place(ctx, it) }

    private fun place(ctx: Context, meal: MealStop): String {
        val metres = (meal.place.metres / ROUND_M).coerceAtLeast(1) * ROUND_M
        val hours = if (meal.open) R.string.volt_meal_open else R.string.volt_meal_hours_unknown
        return ctx.getString(R.string.volt_meal_place, meal.place.name, metres, ctx.getString(hours))
    }

    /** « Vers 12:40, à 85 km, environ 4 min de détour », then the hours, and the time it adds. */
    fun pause(ctx: Context, pause: MealPause): String {
        val at = clock(ctx, pause.at.minute)
        val km = pause.routeKm.roundToInt()
        val detour = (pause.detourS / S_PER_MIN).roundToInt().coerceAtLeast(1)
        val hours = if (pause.stop.open) R.string.volt_meal_open else R.string.volt_meal_hours_unknown
        return ctx.getString(R.string.volt_meal_pause, at, km, detour, ctx.getString(hours)) + "\n" +
            ctx.getString(R.string.volt_meal_pause_time, VoltTripSheetView.duration(ctx, pause.stop.stayS))
    }

    /** The line of the trip details; null when the trip runs over no meal. */
    @JvmStatic
    fun line(ctx: Context): String? {
        if (VoltMealBreak.meals(ctx).isEmpty()) return null
        val kinds = VoltMealBreak.current(ctx) ?: return ctx.getString(R.string.volt_meal_line_ask)
        if (kinds.isEmpty()) return ctx.getString(R.string.volt_meal_line_none)
        val charging = VoltTripPrep.options.active?.stops.orEmpty().mapNotNull { it.charge.meal?.place?.name }
        val places = charging + listOfNotNull(VoltMealPause.added)
        val text = when {
            charging.isNotEmpty() -> ctx.getString(R.string.volt_meal_line, places.joinToString(", "))

            places.isNotEmpty() -> ctx.getString(R.string.volt_meal_line_stop, places.joinToString(", "))

            VoltMealPause.none -> return ctx.getString(R.string.volt_meal_line_missed)

            else -> return ctx.getString(
                R.string.volt_meal_line_wish,
                kinds.joinToString(", ") {
                    ctx.getString(name(it))
                },
            )
        }
        val brand = VoltMealBreak.brand?.takeIf { b -> b !in places && kinds.any { b in MealBrands.of(it) } }
        return if (brand == null) text else "$text ${ctx.getString(R.string.volt_meal_line_no_brand, brand)}"
    }

    /** What to eat on this trip, the chain preferred and the usual hours of the meals. */
    @JvmStatic
    fun edit(ctx: Context) {
        val form = VoltForm.column(ctx)
        val wished = VoltMealBreak.current(ctx)?.ifEmpty { null } ?: VoltMealBreak.last(ctx)
        val toggles = MealKind.entries.map { it to VoltForm.toggle(form, ctx.getString(name(it)), it in wished) }
        val brands = MealKind.entries.flatMap { MealBrands.of(it) }
        val brand = VoltForm.select(
            form,
            ctx.getString(R.string.volt_meal_brand),
            listOf(ctx.getString(R.string.volt_meal_brand_any)) + brands,
            brands.indexOf(VoltMealBreak.brand) + 1,
        )
        val times = VoltMealBreak.times
        val lunch = hour(form, R.string.volt_meal_lunch, LUNCHES, times.lunch)
        val dinner = hour(form, R.string.volt_meal_dinner, DINNERS, times.dinner)
        fun save(eats: Boolean) {
            VoltMealBreak.brand = brands.getOrNull(brand.selectedItemPosition - 1)
            VoltMealBreak.times = MealTimes(LUNCHES[lunch.selectedItemPosition], DINNERS[dinner.selectedItemPosition])
            val chosen = VoltMealBreak.brand?.let { b -> MealKind.entries.first { b in MealBrands.of(it) } }
            val kinds = toggles.filter { it.second.isChecked }.map { it.first } + listOfNotNull(chosen)
            VoltMealBreak.answer(ctx, if (eats) kinds.toSet() else emptySet())
        }
        val builder = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_meal_title)
            .setPositiveButton(R.string.volt_form_save) { _, _ -> save(eats = true) }
            .setNegativeButton(R.string.volt_meal_no) { _, _ -> save(eats = false) }
        VoltForm.show(builder, form)
    }

    private fun hour(form: LinearLayout, label: Int, all: List<Int>, chosen: Int): Spinner = VoltForm.select(
        form,
        form.context.getString(label),
        all.map { clock(form.context, it) },
        all.indexOf(all.minByOrNull { abs(it - chosen) }),
    )

    private fun clock(ctx: Context, minute: Int): String {
        val at = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, minute / MIN_PER_H)
            set(Calendar.MINUTE, minute % MIN_PER_H)
        }
        return DateFormat.getTimeFormat(ctx).format(at.time)
    }

    private const val MIN_PER_H = 60
    private const val S_PER_MIN = 60.0
    private const val STEP = 15
    private val LUNCHES = (11 * MIN_PER_H..14 * MIN_PER_H step STEP).toList()
    private val DINNERS = (18 * MIN_PER_H..22 * MIN_PER_H step STEP).toList()

    @JvmStatic
    @StringRes
    fun name(kind: MealKind): Int = when (kind) {
        MealKind.FAST_FOOD -> R.string.volt_meal_fast_food
        MealKind.RESTAURANT -> R.string.volt_meal_restaurant
        MealKind.BAKERY -> R.string.volt_meal_bakery
        MealKind.GROCERY -> R.string.volt_meal_grocery
    }
}

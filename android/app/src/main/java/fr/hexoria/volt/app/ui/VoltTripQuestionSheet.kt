package fr.hexoria.volt.app.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import app.organicmaps.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.progressindicator.LinearProgressIndicator
import fr.hexoria.volt.app.VoltQuestionText
import fr.hexoria.volt.ev.charge.MealKind
import fr.hexoria.volt.ev.trip.DestinationStay
import fr.hexoria.volt.ev.trip.OnSiteCharge
import kotlin.math.roundToInt

/** The bottom sheet of the quick questions before a long trip: draws one at a time, decides nothing. */
internal class VoltTripQuestionSheet(private val context: Context, private val answers: Answers) {
    /** What is drawn. The same one is not drawn again: an answer being given stays. */
    sealed interface Shown {
        data class Battery(val preset: Int?) : Shown

        data object Fuel : Shown

        data object Departure : Shown

        /** @param last the kinds chosen the last time. */
        data class Meal(val last: Set<MealKind>) : Shown

        data class Arrival(val place: String) : Shown

        /** The destination is a town: only the way back is asked about. */
        data class WayBack(val place: String) : Shown

        data object After : Shown

        data object Wait : Shown

        /** The answers moved the charge: names of the chargers planned [now] and [before] them. */
        data class Changed(val now: List<String>, val before: List<String>) : Shown
    }

    interface Answers {
        fun level(percent: Int) = Unit

        /** @param which place in volt_a6_fuel_gauge_levels. */
        fun fuel(which: Int) = Unit

        fun leavesNow() = Unit

        fun leavesLater() = Unit

        fun meal(kinds: Set<MealKind>) = Unit

        fun arrival(charge: OnSiteCharge) = Unit

        fun wayBack(returns: Boolean) = Unit

        /** @param aroundKm counted for the drives there, before the way back if the car [returns]. */
        fun after(returns: Boolean, aroundKm: Int) = Unit

        /** The question on screen, or the wait, is passed. */
        fun skip() = Unit

        /** The driver closed the sheet: no more questions. */
        fun closed() = Unit
    }

    val dialog = BottomSheetDialog(context)
    val view: View = LayoutInflater.from(context).inflate(R.layout.volt_trip_question, null)
    private val body = view.findViewById<LinearLayout>(R.id.volt_quick_body)
    private val skip = view.findViewById<View>(R.id.volt_quick_skip)
    private val ok = view.findViewById<Button>(R.id.volt_quick_ok)
    private var shown: Shown? = null

    init {
        dialog.setContentView(view)
        // Fully open: at half height the actions are off the screen in landscape.
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        dialog.setOnCancelListener { answers.closed() }
        skip.setOnClickListener { answers.skip() }
    }

    fun show(next: Shown) {
        if (next == shown) return
        shown = next
        body.removeAllViews()
        ok.isVisible = false
        skip.isInvisible = next is Shown.Changed
        when (next) {
            is Shown.Battery -> battery(next.preset)

            Shown.Fuel -> fuel()

            Shown.Departure -> departure()

            is Shown.Meal -> meal(next.last)

            is Shown.Arrival -> arrival(next.place)

            is Shown.WayBack -> wayBack(next.place)

            Shown.After -> after()

            is Shown.Changed -> changed(next)

            Shown.Wait -> {
                titled(R.drawable.ic_volt_set_charging, context.getString(R.string.volt_quick_wait), null)
                body.addView(LinearProgressIndicator(context).apply { isIndeterminate = true })
            }
        }
    }

    private fun titled(@DrawableRes icon: Int, title: String, hint: Int?) {
        view.findViewById<ImageView>(R.id.volt_quick_icon).setImageResource(icon)
        view.findViewById<TextView>(R.id.volt_quick_title).text = title
        view.findViewById<TextView>(R.id.volt_quick_hint).apply {
            isVisible = hint != null
            hint?.let(::setText)
        }
    }

    private fun confirm(text: Int = R.string.volt_battery_picker_ok, answer: () -> Unit) {
        ok.setText(text)
        ok.isVisible = true
        ok.setOnClickListener { answer() }
    }

    private fun battery(preset: Int?) {
        titled(R.drawable.ic_volt_battery, context.getString(R.string.volt_quick_level), R.string.volt_quick_level_hint)
        LayoutInflater.from(context).inflate(R.layout.volt_battery_level, body)
        val slider = VoltBatteryPicker.bindLevel(context, body, preset, null)
        confirm { answers.level(slider.value.roundToInt()) }
    }

    private fun fuel() {
        titled(R.drawable.ic_volt_a451_fuel, context.getString(R.string.volt_quick_fuel), R.string.volt_quick_fuel_hint)
        val levels = context.resources.getStringArray(R.array.volt_a6_fuel_gauge_levels)
        val group = chips(levels.toList(), multiple = false) { chip, i ->
            chip.setOnClickListener { answers.fuel(i) }
        }
        body.addView(group)
    }

    private fun departure() {
        titled(
            R.drawable.ic_volt_clock,
            context.getString(R.string.volt_quick_departure),
            R.string.volt_quick_departure_hint,
        )
        buttons(
            R.string.volt_quick_departure_now to answers::leavesNow,
            R.string.volt_quick_departure_later to answers::leavesLater,
        )
    }

    private fun meal(last: Set<MealKind>) {
        titled(R.drawable.ic_volt_food, context.getString(R.string.volt_quick_meal), R.string.volt_quick_meal_hint)
        val kinds = MealKind.entries
        val group = chips(kinds.map { context.getString(VoltMealText.name(it)) }, multiple = true) { chip, i ->
            chip.isChecked = kinds[i] in last
        }
        val chosen = { kinds.filterIndexed { i, _ -> (group.getChildAt(i) as Chip).isChecked }.toSet() }
        group.setOnCheckedStateChangeListener { _, ids -> ok.isEnabled = ids.isNotEmpty() }
        body.addView(group)
        confirm { answers.meal(chosen()) }
        ok.isEnabled = chosen().isNotEmpty()
        buttons(R.string.volt_meal_no to { answers.meal(emptySet()) })
    }

    private fun arrival(place: String) {
        val title = if (place.isEmpty()) {
            context.getString(R.string.volt_a6_ask_charge_there_unnamed)
        } else {
            context.getString(R.string.volt_a6_ask_charge_there, place)
        }
        titled(R.drawable.ic_volt_set_charging, title, R.string.volt_quick_arrival_hint)
        buttons(
            R.string.volt_a6_yes to { answers.arrival(OnSiteCharge.YES) },
            R.string.volt_a6_no to { answers.arrival(OnSiteCharge.NO) },
            R.string.volt_a6_do_not_know to { answers.arrival(OnSiteCharge.UNKNOWN) },
        )
    }

    private fun wayBack(place: String) {
        titled(R.drawable.ic_volt_route, VoltQuestionText.wayBack(context, place), R.string.volt_quick_way_back_hint)
        buttons(
            R.string.volt_a6_yes to { answers.wayBack(true) },
            R.string.volt_a6_no to { answers.wayBack(false) },
        )
    }

    private fun after() {
        titled(R.drawable.ic_volt_route, context.getString(R.string.volt_quick_after), R.string.volt_quick_after_hint)
        buttons(
            R.string.volt_quick_after_drives to { answers.after(returns = true, DestinationStay.AROUND_KM) },
            R.string.volt_quick_after_parked to { answers.after(returns = true, aroundKm = 0) },
            R.string.volt_quick_after_stays to { answers.after(returns = false, aroundKm = 0) },
            stacked = true,
        )
    }

    private fun changed(charge: Shown.Changed) {
        fun names(all: List<String>) =
            all.joinToString().ifEmpty { context.getString(R.string.volt_quick_changed_none) }
        titled(R.drawable.ic_volt_set_charging, context.getString(R.string.volt_quick_changed), null)
        view.findViewById<TextView>(R.id.volt_quick_hint).apply {
            isVisible = true
            text = context.getString(R.string.volt_quick_changed_text, names(charge.now), names(charge.before))
        }
        confirm(R.string.volt_quick_changed_ok, answers::skip)
    }

    private fun chips(texts: List<String>, multiple: Boolean, each: (Chip, Int) -> Unit) = ChipGroup(context).apply {
        isSingleSelection = !multiple
        texts.forEachIndexed { i, text ->
            val chip = VoltForm.chip(context, text, i)
            addView(chip)
            each(chip, i)
        }
    }

    /** Answers of the same size, as on the question card: none looks already chosen. Sentences are [stacked]. */
    private fun buttons(vararg all: Pair<Int, () -> Unit>, stacked: Boolean = false) {
        val row = (if (stacked) LinearLayout(context) else VoltAdaptiveRow(context, null)).apply {
            orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            isBaselineAligned = false
        }
        val gap = context.resources.getDimensionPixelSize(R.dimen.volt_space_s)
        all.forEachIndexed { i, (text, answer) ->
            val inflater = LayoutInflater.from(context)
            val button = inflater.inflate(R.layout.volt_question_other, row, false) as MaterialButton
            button.setText(text)
            button.setOnClickListener { answer() }
            button.updateLayoutParams<LinearLayout.LayoutParams> {
                if (stacked) width = ViewGroup.LayoutParams.MATCH_PARENT
                if (stacked) weight = 0f
                if (i > 0 && stacked) {
                    topMargin = gap
                } else if (i > 0) {
                    marginStart = gap
                }
            }
            row.addView(button)
        }
        val size = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        body.addView(row, size.apply { if (body.childCount > 0) topMargin = gap })
    }
}

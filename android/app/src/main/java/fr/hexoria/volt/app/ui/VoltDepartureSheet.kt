package fr.hexoria.volt.app.ui

import android.content.Context
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.TimePicker
import androidx.core.view.isVisible
import app.organicmaps.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.ChipGroup
import fr.hexoria.volt.app.VoltDeparture
import fr.hexoria.volt.app.VoltTripPrep
import fr.hexoria.volt.app.smart.VoltArriveBy
import fr.hexoria.volt.app.smart.VoltSmart
import fr.hexoria.volt.ev.trip.PlannedDeparture
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Date

/** The departure of the trip being prepared: its line on the sheet, and the day and time asked when it is touched. */
object VoltDepartureSheet {
    /** Two weeks ahead: the forecast ends before, and nobody scrolls further for a trip. */
    private const val DAYS = 14
    private const val MIN_PER_H = 60
    private const val ROUND_MIN = 5
    private const val MS_PER_MIN = 60_000L

    /** « Départ maintenant », « Départ demain à 08:00 »; a tap changes it. */
    fun bindChip(chip: TextView, plannedMs: Long?) {
        val ctx = chip.context
        chip.text = plannedMs?.let { ctx.getString(R.string.volt_departure_at, text(ctx, it)) }
            ?: ctx.getString(R.string.volt_departure_now)
        val by = VoltArriveBy.targetMs
        val late = VoltArriveBy.lateMs
        if (by != null) {
            chip.text = if (late == null) {
                ctx.getString(
                    R.string.volt_arrive_by_line,
                    text(ctx, plannedMs ?: VoltDeparture.atMs()),
                    clockOf(ctx, by),
                )
            } else {
                ctx.getString(R.string.volt_arrive_by_late, clockOf(ctx, late), clockOf(ctx, by))
            }
        }
        val arriveBy: ((Long) -> Unit)? = { at: Long ->
            VoltArriveBy.set(at)
            VoltTripPrep.notifyChanged()
        }.takeIf { VoltSmart.isOn(ctx) }
        chip.setOnClickListener { show(ctx, onArriveBy = arriveBy) { VoltDeparture.set(it) } }
    }

    private fun clockOf(ctx: Context, ms: Long) = VoltTripSheetView.clock(ctx, ms)

    /** « 18:30 » today, « demain à 08:00 », « mer. 30 déc. à 08:00 ». */
    fun text(ctx: Context, ms: Long, nowMs: Long = System.currentTimeMillis()): String {
        val time = VoltTripSheetView.clock(ctx, ms)
        val days = PlannedDeparture.daysAhead(nowMs, ms, ZoneId.systemDefault())
        if (days == 0) return time
        val day = day(ctx, ms, days).let { if (days == 1) it.lowercase(uiLocale(ctx)) else it }
        return ctx.getString(R.string.volt_departure_day_time, day, time)
    }

    private fun day(ctx: Context, ms: Long, days: Int): String = when (days) {
        0 -> ctx.getString(R.string.volt_departure_today)

        1 -> ctx.getString(R.string.volt_departure_tomorrow)

        else -> uiLocale(ctx).let {
            SimpleDateFormat(DateFormat.getBestDateTimePattern(it, "EEEdMMM"), it).format(Date(ms))
        }
    }

    /**
     * [onChosen] gets the departure, null for now; [onArriveBy] the arrival wanted, null when it cannot be asked for.
     * Returns the form shown.
     */
    fun show(
        context: Context,
        chosenMs: Long? = VoltDeparture.plannedMs,
        nowMs: Long = System.currentTimeMillis(),
        onArriveBy: ((Long) -> Unit)? = null,
        onChosen: (Long?) -> Unit,
    ): View {
        val dialog = BottomSheetDialog(context)
        val view = LayoutInflater.from(context).inflate(R.layout.volt_departure_sheet, null)
        dialog.setContentView(view)
        // Fully open: at half height the actions are off the screen in landscape.
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        val zone = ZoneId.systemDefault()
        // Without a choice yet, a round time a little ahead.
        val step = ROUND_MIN * MS_PER_MIN
        val start = chosenMs ?: ((nowMs / step + 2) * step)
        val days = view.findViewById<ChipGroup>(R.id.volt_departure_days)
        val startDay = PlannedDeparture.daysAhead(nowMs, start, zone)
        for (i in 0 until DAYS) {
            val chip = VoltForm.chip(context, day(context, PlannedDeparture.at(nowMs, i, NOON, 0, zone), i), i)
            days.addView(chip)
            if (i == startDay) days.check(chip.id)
        }
        val time = view.findViewById<TimePicker>(R.id.volt_departure_time)
        time.setIs24HourView(DateFormat.is24HourFormat(context))
        val minute = PlannedDeparture.localTime(start, zone).minute
        time.hour = minute / MIN_PER_H
        time.minute = minute % MIN_PER_H
        time.tag = object : VoltTurnedForm.Held {
            override var value: String
                get() = "${time.hour * MIN_PER_H + time.minute}"
                set(typed) {
                    time.hour = typed.toInt() / MIN_PER_H
                    time.minute = typed.toInt() % MIN_PER_H
                }
        }

        fun chosen(): Long {
            val day = days.findViewById<View>(days.checkedChipId)?.tag as? Int ?: 0
            return PlannedDeparture.at(nowMs, day, time.hour, time.minute, zone)
        }

        val ok = view.findViewById<Button>(R.id.volt_departure_ok)
        val text = view.findViewById<TextView>(R.id.volt_departure_text)
        fun update() {
            ok.isEnabled = chosen() > nowMs
            text.text = when {
                !ok.isEnabled -> context.getString(R.string.volt_departure_past)
                arrival(view) -> context.getString(R.string.volt_arrive_by_note)
                else -> note(context)
            }
        }
        val kind = view.findViewById<MaterialButtonToggleGroup>(R.id.volt_departure_kind)
        kind.isVisible = onArriveBy != null
        kind.tag = object : VoltTurnedForm.Held {
            override var value: String
                get() = arrival(view).toString()
                set(was) = kind.check(if (was.toBoolean()) R.id.volt_departure_by else R.id.volt_departure_leave)
        }
        kind.addOnButtonCheckedListener { _, _, _ -> update() }
        time.setOnTimeChangedListener { _, _, _ -> update() }
        days.setOnCheckedStateChangeListener { _, _ -> update() }
        update()
        ok.setOnClickListener {
            time.clearFocus() // a time being typed counts
            dialog.dismiss()
            if (arrival(view)) onArriveBy?.invoke(chosen()) else onChosen(chosen())
        }
        view.findViewById<View>(R.id.volt_departure_leave_now).setOnClickListener {
            dialog.dismiss()
            onChosen(null)
        }
        dialog.show()
        VoltTurnedForm.keep(dialog, view) { turned ->
            show(turned, chosenMs, onArriveBy = onArriveBy, onChosen = onChosen)
        }
        return view
    }

    /** The time asked is the arrival's. */
    private fun arrival(form: View) =
        form.findViewById<MaterialButtonToggleGroup>(R.id.volt_departure_kind).checkedButtonId == R.id.volt_departure_by

    /** What follows the time and what does not. */
    private fun note(ctx: Context): String = listOfNotNull(
        ctx.getString(R.string.volt_departure_note),
        ctx.getString(R.string.volt_departure_battery).takeIf { VoltTripPrep.applies() },
    ).joinToString("\n")

    private const val NOON = 12
}

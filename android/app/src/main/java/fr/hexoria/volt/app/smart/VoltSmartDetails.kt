package fr.hexoria.volt.app.smart

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import app.organicmaps.R
import fr.hexoria.volt.app.ui.VoltDepartureSheet
import fr.hexoria.volt.app.ui.VoltTripSheetView
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.smart.ChargeOption
import fr.hexoria.volt.ev.smart.ChargeWay
import fr.hexoria.volt.ev.smart.DepartureOption
import fr.hexoria.volt.ev.smart.Headline
import fr.hexoria.volt.ev.smart.Proposal
import fr.hexoria.volt.ev.smart.RouteFigures
import fr.hexoria.volt.ev.smart.SpeedOption
import fr.hexoria.volt.ev.smart.TripAdvice
import fr.hexoria.volt.ev.toll.TollEstimate
import fr.hexoria.volt.ev.trip.TripOption

/** The opened panel of the smart planner: what the shown route costs, then only the choices that bring something. */
object VoltSmartDetails {
    interface Actions {
        fun choose(option: TripOption) = Unit

        fun charge(option: ChargeOption) = Unit

        fun leave(departMs: Long) = Unit

        fun prices() = Unit

        fun preferences() = Unit
    }

    data class Input(
        val advice: TripAdvice,
        val shown: RouteFigures,
        val style: Int,
        val found: VoltSmartStudies.Found? = null,
        val pricing: Boolean = false,
    )

    fun bind(block: View, input: Input?, actions: Actions) {
        block.isVisible = input != null
        if (input == null) return
        val ctx = block.context
        block.findViewById<TextView>(R.id.volt_smart_prefs).apply {
            text = ctx.getString(R.string.volt_smart_prefs, ctx.getString(input.style))
            setOnClickListener { actions.preferences() }
        }
        val list = block.findViewById<ViewGroup>(R.id.volt_smart_sections)
        // Refreshed at each step of the preparation, most often with nothing new to say.
        val said = input to VoltArriveBy.targetMs
        if (list.tag == said) return
        list.tag = said
        list.removeAllViews()
        cost(list, input, actions)
        others(list, input.advice, actions)
        input.found?.let {
            charges(list, it.charges, actions)
            speeds(list, it.speeds)
            // An arrival was asked for: the departure already follows it.
            if (VoltArriveBy.targetMs == null) departures(list, it, actions)
        }
    }

    private fun cost(list: ViewGroup, input: Input, actions: Actions) {
        val ctx = list.context
        val money = input.shown.money
        title(list, R.string.volt_smart_cost_title)
        fun figure(m: Money) = if (m is Money.Known || input.pricing) {
            VoltSmartText.price(ctx, m, input.pricing)
        } else {
            ctx.getString(R.string.volt_smart_cost_unknown)
        }
        val energy = money.energyUsed
        val toll = if (money.toll == TollEstimate.NoToll) {
            ctx.getString(R.string.volt_smart_cost_free)
        } else {
            figure(money.toll.money)
        }
        row(list, ctx.getString(R.string.volt_smart_cost_energy), null, figure(energy)) { actions.prices() }
        row(list, ctx.getString(R.string.volt_smart_cost_toll), null, toll)
        val missing = ctx.getString(R.string.volt_smart_cost_missing)
            .takeIf { money.total is Money.Unknown && !input.pricing }
        row(list, ctx.getString(R.string.volt_smart_cost_total), missing, figure(money.total))
        val spent = input.found?.planned?.takeIf { it.stopCount > 0 }?.money?.spent as? Money.Known ?: return
        val note = ctx.getString(R.string.volt_smart_cost_on_the_way_note)
        row(list, ctx.getString(R.string.volt_smart_cost_on_the_way), note, figure(spent))
    }

    private fun others(list: ViewGroup, advice: TripAdvice, actions: Actions) {
        val ctx = list.context
        val all =
            advice.others.map { it to null } +
                listOfNotNull(advice.withToll).map { it to R.string.volt_smart_toll_offer }
        if (all.isEmpty()) return
        title(list, R.string.volt_smart_others_title)
        all.forEach { (p, words) -> other(list, p, words?.let { ctx.getString(it, sentence(ctx, p)) }, actions) }
    }

    private fun sentence(ctx: Context, p: Proposal) =
        VoltSmartText.sentence(ctx, p.headline, p.route.money.total is Money.Known)

    private fun other(list: ViewGroup, p: Proposal, text: String?, actions: Actions) {
        val ctx = list.context
        val time = VoltTripSheetView.duration(ctx, p.route.totalS)
        val price = VoltSmartText.price(ctx, p.route.money.total, working = false)
        row(list, time, text ?: sentence(ctx, p), price) { actions.choose(p.route.option) }
    }

    private fun charges(list: ViewGroup, options: List<ChargeOption>, actions: Actions) {
        if (options.isEmpty()) return
        val ctx = list.context
        title(list, R.string.volt_smart_charge_title)
        options.forEach { o ->
            val stops = o.studied.figures.stopCount
            val value = if (stops == 0) {
                ctx.getString(R.string.volt_trip_no_stop)
            } else {
                ctx.resources.getQuantityString(R.plurals.volt_trip_stops, stops, stops)
            }
            val text = VoltSmartText.sentence(ctx, o.headline)
            row(list, ctx.getString(name(o.way)), text, value) { actions.charge(o) }
        }
    }

    @StringRes
    private fun name(way: ChargeWay): Int = when (way) {
        ChargeWay.PLANNED, ChargeWay.QUICKEST -> R.string.volt_smart_charge_quickest
        ChargeWay.FEWER_STOPS -> R.string.volt_smart_charge_fewer
        ChargeWay.CHEAPEST -> R.string.volt_smart_charge_cheapest
        ChargeWay.NO_DETOUR -> R.string.volt_smart_charge_no_detour
        ChargeWay.CHARGE_THERE -> R.string.volt_smart_charge_there
    }

    /** Only the speeds that bring something: slower, dearer and no charge less is no advice. */
    private fun speeds(list: ViewGroup, options: List<SpeedOption>) {
        val ctx = list.context
        val usual = options.firstOrNull()?.figures ?: return
        val useful = options.filter { it.kmh != null && brings(it.headline) }
        if (useful.isEmpty()) return
        title(list, R.string.volt_smart_speed_title)
        useful.forEach { o ->
            val arrival = o.figures.option.arrivalSocPercent?.toInt()
                ?.let { ctx.getString(R.string.volt_trip_arrival_soc, it) }
            row(list, ctx.getString(R.string.volt_smart_speed_kmh, o.kmh), speed(ctx, o, usual), arrival)
        }
        row(list, null, ctx.getString(R.string.volt_smart_speed_note), null)
    }

    private fun brings(h: Headline?) = h is Headline.SavesBoth || h is Headline.SavesMoney ||
        h is Headline.SavesTime || h is Headline.FewerStops

    private fun speed(ctx: Context, o: SpeedOption, usual: RouteFigures): String {
        val fewer = usual.stopCount - o.figures.stopCount
        val earlier = ((usual.totalS - o.figures.totalS) / S_PER_MIN).toInt()
        return if (fewer > 0 && earlier >= Headline.WORTH_MINUTES) {
            ctx.resources.getQuantityString(R.plurals.volt_smart_speed_fewer_faster, fewer, o.kmh, fewer, earlier)
        } else {
            VoltSmartText.sentence(ctx, requireNotNull(o.headline))
        }
    }

    /** The hours that change something, or one line that says that none does. */
    private fun departures(list: ViewGroup, found: VoltSmartStudies.Found, actions: Actions) {
        val options = found.departures
        val last = options.lastOrNull() ?: return
        val ctx = list.context
        title(list, R.string.volt_smart_departure_title)
        val told = options.filter { it.matters }
        told.forEach { o ->
            val time = VoltTripSheetView.duration(ctx, o.figures.totalS)
            val sentence = VoltSmartText.sentence(ctx, o.headline, o.figures.money.total is Money.Known)
            row(list, VoltDepartureSheet.text(ctx, o.departMs), sentence, time) { actions.leave(o.departMs) }
        }
        val note = ctx.getString(
            if (found.charging) R.string.volt_smart_departure_note else R.string.volt_smart_departure_note_fuel,
        )
        val same = ctx.getString(R.string.volt_smart_departure_same, VoltDepartureSheet.text(ctx, last.departMs))
        row(list, null, if (told.isEmpty()) "$same $note" else note, null)
    }

    private fun title(list: ViewGroup, @StringRes text: Int) {
        val view = LayoutInflater.from(list.context).inflate(R.layout.volt_smart_title, list, false) as TextView
        view.setText(text)
        list.addView(view)
    }

    private fun row(list: ViewGroup, title: String?, text: String?, value: String?, action: (() -> Unit)? = null) {
        val row = LayoutInflater.from(list.context).inflate(R.layout.volt_smart_row, list, false)
        fun say(id: Int, words: String?) = row.findViewById<TextView>(id).apply {
            isVisible = words != null
            this.text = words
        }
        say(R.id.volt_smart_row_title, title)
        say(R.id.volt_smart_row_text, text)
        say(R.id.volt_smart_row_value, value)
        if (action != null) {
            row.setOnClickListener { action() }
            row.minimumHeight = row.resources.getDimensionPixelSize(R.dimen.volt_touch_min)
            row.findViewById<TextView>(R.id.volt_smart_row_value)
                .setTextColor(ContextCompat.getColor(row.context, R.color.volt_brand))
        }
        list.addView(row)
    }

    private const val S_PER_MIN = 60.0
}

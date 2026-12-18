package fr.hexoria.volt.app.ui

import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.TextAppearanceSpan
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import app.organicmaps.R
import com.google.android.material.button.MaterialButton
import fr.hexoria.volt.app.VoltNavTrip
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.trip.EnergyStatus
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.TripComparison
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripSheet
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Draws the route preparation sheet (Alpha 4) from a [TripSheet]: the summary (destination, total with charging,
 * distance, arrival, charges, level at the destination, energy and toll), the routes as compact cards, one timeline
 * of the trip, then the technical details collapsed. Every figure comes from the shown [TripOption]; nothing here
 * reads the map engine, so the screenshot and binding tests use it as the app does ([VoltTripPanel] gathers inputs).
 */
object VoltTripSheetView {
    /** Everything the sheet needs besides the [TripSheet]; worded parts that depend on app services come ready. */
    data class Input(
        val state: PrepState,
        val sheet: TripSheet?,
        /** Router figures of the route on screen, shown (driving only) until the shown option is checked. */
        val routerDriveS: Long,
        val routerKm: Double,
        val destination: String?,
        val nowMs: Long,
        val assumingFull: Boolean = false,
        /** « OBD2 · il y a 1 min »: where the departure level comes from. */
        val departureNote: String? = null,
        /** Priced toll when matched to a grid (« péage ≈ 31,20 € »); otherwise worded from the option's [TollInfo]. */
        val tollPriced: String? = null,
        /** Longer toll explanation for the details (« péage sur 412 km, prix inconnu (hors APRR/AREA) »). */
        val tollDetail: String? = null,
        val pricesOwn: Boolean = false,
        val reasons: List<String> = emptyList(),
        val carMaxKw: Int? = null,
        val stopCost: (TripSheet.Step.Charge) -> String? = { null },
        val availability: (TripSheet.Step.Charge) -> String? = { null },
    )

    /** What the driver can do from the sheet. */
    interface Actions {
        fun chooseRoute(option: TripOption) = Unit

        fun askLevel() = Unit

        fun setPrices() = Unit

        fun replaceCharger(stationId: String) = Unit

        fun removeStop(stationId: String) = Unit

        fun chargerDetails(step: TripSheet.Step.Charge) = Unit

        fun checkAvailability(button: View) = Unit
    }

    /** Charges the driver opened, kept across the periodic rebinds. */
    private val expanded = mutableSetOf<String>()
    private var moreOpen = false
    private var boundGeneration = -1

    /** Back to everything collapsed (a new trip; screenshot scenes). */
    fun collapseAll() {
        expanded.clear()
        moreOpen = false
    }

    /** The shown option once its route is built and checked for the current request: what every figure reads. */
    fun checked(input: Input): TripOption? = input.sheet?.shown
        ?.takeIf { it.checked && input.state is PrepState.Ready && it.id.generation == input.state.generation }

    /** [header] is volt_trip_header, [details] volt_trip_details (both may be in the same panel). */
    fun bind(header: View, details: View?, input: Input, actions: Actions) {
        // A new request (destination, level, vehicle, route) starts collapsed.
        if (input.state.generation != boundGeneration) {
            boundGeneration = input.state.generation
            expanded.clear()
        }
        bindSummary(header, input, actions)
        details?.let { bindDetails(it, input, actions) }
    }

    private fun bindSummary(header: View, input: Input, actions: Actions) {
        val ctx = header.context
        val option = checked(input)
        header.findViewById<TextView>(R.id.volt_trip_destination).apply {
            isVisible = input.destination != null
            text = input.destination?.let { ctx.getString(R.string.volt_trip_destination, it) }
        }
        val totalS = option?.totalS?.roundToLong() ?: input.routerDriveS
        val km = option?.distanceKm ?: input.routerKm
        header.findViewById<TextView>(R.id.volt_trip_total).text = total(ctx, totalS, km)
        // The rest of the summary sits full width below the headline and its buttons (volt_trip_summary).
        val summary = summaryOf(header)
        summary.isVisible = header.isVisible
        val facts = summary.findViewById<TextView>(R.id.volt_trip_facts)
        val energy = summary.findViewById<TextView>(R.id.volt_trip_energy)
        facts.isVisible = option != null
        energy.isVisible = option != null
        if (option == null) return
        val charges = if (option.stopCount == 0) {
            ctx.getString(R.string.volt_trip_no_stop)
        } else {
            ctx.resources.getQuantityString(
                R.plurals.volt_trip_charges_time,
                option.stopCount,
                option.stopCount,
                duration(ctx, option.chargeS),
            )
        }
        facts.text = ctx.getString(R.string.volt_trip_facts_line, clock(ctx, option.arrivalMs(input.nowMs)), charges)
        energy.text = listOfNotNull(
            option.arrivalSocPercent?.let { arrivalSoc(ctx, it, input.assumingFull) },
            VoltRouteCost.energyText(ctx, option.energyCost),
            input.tollPriced ?: tollShort(ctx, option.toll),
        ).joinToString(SEP)
        energy.setOnClickListener { actions.setPrices() }
    }

    /** The summary block of the sheet [header] belongs to; [header] itself in a layout without one. */
    @JvmStatic
    fun summaryOf(header: View): View = header.rootView.findViewById(R.id.volt_trip_summary) ?: header

    /** « 9 h 42 » in the headline size, then «  681 km » smaller on the same line. */
    private fun total(ctx: Context, seconds: Long, km: Double): CharSequence {
        val text = SpannableStringBuilder(duration(ctx, seconds.toDouble()))
        val start = text.length
        text.append(NBSP).append(NBSP).append(ctx.getString(R.string.volt_trip_km, km.roundToInt()))
        text.setSpan(
            TextAppearanceSpan(ctx, R.style.Volt_TextAppearance_Unit),
            start,
            text.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        return text
    }

    private fun arrivalSoc(ctx: Context, soc: Double, assumed: Boolean): String = ctx.getString(
        if (assumed) R.string.volt_trip_arrival_soc_assumed else R.string.volt_trip_arrival_soc,
        soc.roundToInt().coerceAtLeast(0),
    )

    fun tollShort(ctx: Context, toll: TollInfo): String = ctx.getString(
        when (toll) {
            TollInfo.None -> R.string.volt_trip_alt_no_toll
            is TollInfo.Tolled -> R.string.volt_trip_toll_price_unknown
            TollInfo.Unknown -> R.string.volt_trip_toll_unchecked
        },
    )

    private fun bindDetails(details: View, input: Input, actions: Actions) {
        val ctx = details.context
        val option = checked(input)
        val ready = input.state is PrepState.Ready
        details.isVisible = ready && input.sheet != null
        if (!details.isVisible) return
        bindRoutes(details, input, actions)
        bindTimeline(details, input, actions)
        val more = details.findViewById<TextView>(R.id.volt_trip_more)
        val body = details.findViewById<View>(R.id.volt_trip_more_body)
        fun showMore() {
            body.isVisible = moreOpen
            more.setText(if (moreOpen) R.string.volt_trip_less else R.string.volt_trip_more)
        }
        showMore()
        more.setOnClickListener {
            moreOpen = !moreOpen
            showMore()
        }
        details.findViewById<TextView>(R.id.volt_trip_split).apply {
            isVisible = option != null && option.chargeS > 0
            if (option != null) {
                text = ctx.getString(
                    R.string.volt_trip_split,
                    duration(ctx, option.driveS),
                    duration(ctx, option.chargeS),
                )
            }
        }
        details.findViewById<TextView>(R.id.volt_trip_reasons).apply {
            isVisible = input.reasons.isNotEmpty()
            text = input.reasons.joinToString("\n")
        }
        details.findViewById<TextView>(R.id.volt_trip_prices).text = listOfNotNull(
            input.tollDetail,
            ctx.getString(if (input.pricesOwn) R.string.volt_trip_prices_own else R.string.volt_trip_prices_indicative),
        ).joinToString(SEP)
        details.findViewById<View>(R.id.volt_trip_set_prices).setOnClickListener { actions.setPrices() }
        details.findViewById<MaterialButton>(R.id.volt_trip_check_availability).apply {
            isVisible = option?.stops?.isNotEmpty() == true
            setOnClickListener { actions.checkAvailability(it) }
        }
    }

    private fun bindRoutes(details: View, input: Input, actions: Actions) {
        val ctx = details.context
        val list = details.findViewById<LinearLayout>(R.id.volt_trip_alternatives)
        val cards = input.sheet?.routes.orEmpty()
        details.findViewById<View>(R.id.volt_trip_alternatives_title).isVisible = cards.isNotEmpty()
        details.findViewById<View>(R.id.volt_trip_alternatives_scroll).isVisible = cards.isNotEmpty()
        list.removeAllViews()
        val shownId = input.sheet?.shown?.id
        val inflater = LayoutInflater.from(ctx)
        for (card in cards) {
            val o = card.option
            val row = inflater.inflate(R.layout.volt_trip_alternative, list, false)
            row.findViewById<TextView>(R.id.volt_trip_alt_tag).apply {
                val tag = card.tag?.let { tagText(it) } ?: R.string.volt_trip_card_shown.takeIf { o.id == shownId }
                isInvisible = tag == null
                tag?.let(::setText)
            }
            row.findViewById<TextView>(R.id.volt_trip_alt_title).text = duration(ctx, o.totalS)
            val stops = cardEnergy(ctx, o)
            row.findViewById<TextView>(R.id.volt_trip_alt_text).text = listOf(
                ctx.getString(R.string.volt_trip_km, o.distanceKm.roundToInt()),
                stops,
                listOf(cost(ctx, o.energyCost), tollCard(ctx, o.toll)).joinToString(SEP),
            ).joinToString("\n")
            row.findViewById<TextView>(R.id.volt_trip_alt_delta).apply {
                val line = card.vsShown?.let { delta(ctx, it) }
                isVisible = line != null
                text = line
            }
            val isShown = o.id == shownId
            row.isSelected = isShown
            row.contentDescription = null
            // Every card but the shown route's can be chosen, whatever flag a late estimate carries.
            if (!isShown) row.setOnClickListener { actions.chooseRoute(o) }
            list.addView(row)
        }
    }

    /**
     * The card's energy line, from its verdict against the reserves: « no charging stop » only for a route whose own
     * check keeps them; a route arriving under the reserve says so with both figures; other routes than the shown
     * one are estimates until built and say it.
     */
    fun cardEnergy(ctx: Context, o: TripOption): String {
        val e = o.energy
        return when {
            e is EnergyStatus.BelowReserve -> ctx.getString(
                if (e.atCharger) R.string.volt_trip_card_below_charger else R.string.volt_trip_card_below,
                e.arrivalPercent.roundToInt().coerceAtLeast(0),
                e.reservePercent.roundToInt(),
            )

            e == EnergyStatus.NotKept -> ctx.getString(R.string.volt_trip_card_not_kept)

            !o.feasible || e == EnergyStatus.Unreachable -> ctx.getString(R.string.volt_trip_card_infeasible)

            else -> {
                val stops = if (o.stopCount == 0) {
                    ctx.getString(R.string.volt_trip_no_stop)
                } else {
                    ctx.resources.getQuantityString(R.plurals.volt_trip_stops, o.stopCount, o.stopCount)
                }
                if (o.checked) stops else ctx.getString(R.string.volt_trip_card_estimate, stops)
            }
        }
    }

    private fun tollCard(ctx: Context, toll: TollInfo): String = ctx.getString(
        when (toll) {
            TollInfo.None -> R.string.volt_trip_alt_no_toll
            is TollInfo.Tolled -> R.string.volt_trip_alt_toll
            TollInfo.Unknown -> R.string.volt_trip_alt_toll_unknown
        },
    )

    private fun tagText(tag: TripSheet.Tag): Int = when (tag) {
        TripSheet.Tag.FASTEST -> R.string.volt_trip_tag_fastest
        TripSheet.Tag.NO_TOLL -> R.string.volt_trip_tag_no_toll
        TripSheet.Tag.CHEAPEST -> R.string.volt_trip_tag_cheapest
        TripSheet.Tag.FEWEST_STOPS -> R.string.volt_trip_tag_fewest
    }

    private fun cost(ctx: Context, m: Money): String = when (m) {
        is Money.Known -> ctx.getString(R.string.volt_trip_card_cost, VoltRouteCost.euros(ctx, m.eur))
        is Money.Unknown -> ctx.getString(R.string.volt_trip_card_cost_unknown)
    }

    /** This route against the shown one: « +24 min · −3,20 € · +1 recharge »; « équivalent » when nothing matters. */
    fun delta(ctx: Context, c: TripComparison): String {
        if (c.equivalent) return ctx.getString(R.string.volt_trip_delta_same)
        // minutesSaved > 0: this card is faster than the shown route.
        return listOfNotNull(
            c.minutesSaved.takeIf { c.timeMatters }?.let {
                if (it > 0) {
                    ctx.getString(R.string.volt_trip_delta_min_less, it)
                } else {
                    ctx.getString(R.string.volt_trip_delta_min_more, -it)
                }
            },
            c.energyEurMore.takeIf { c.costMatters }?.let {
                val eur = VoltRouteCost.euros(ctx, abs(it))
                if (it > 0) {
                    ctx.getString(R.string.volt_trip_delta_eur_more, eur)
                } else {
                    ctx.getString(R.string.volt_trip_delta_eur_less, eur)
                }
            },
            c.extraStops.takeIf { it != 0 }?.let {
                if (it > 0) {
                    ctx.resources.getQuantityString(R.plurals.volt_trip_delta_stops_more, it, it)
                } else {
                    ctx.resources.getQuantityString(R.plurals.volt_trip_delta_stops_less, -it, -it)
                }
            },
        ).joinToString(SEP).ifEmpty { ctx.getString(R.string.volt_trip_delta_same) }
    }

    private fun bindTimeline(details: View, input: Input, actions: Actions) {
        val list = details.findViewById<LinearLayout>(R.id.volt_trip_timeline)
        list.removeAllViews()
        val steps = input.sheet?.steps.orEmpty()
        details.findViewById<View>(R.id.volt_trip_timeline_title).isVisible = steps.isNotEmpty()
        steps.forEachIndexed { i, step ->
            val row = when (step) {
                is TripSheet.Step.Departure -> departure(list, step, input, actions)
                is TripSheet.Step.DriverStop -> driverStop(list, step)
                is TripSheet.Step.Charge -> charge(list, step, input, actions)
                is TripSheet.Step.Arrival -> arrival(list, step, input)
            }
            row.findViewById<View>(R.id.volt_trip_stop_rail).isInvisible = i == steps.lastIndex
            list.addView(row)
        }
    }

    private fun baseRow(list: LinearLayout, icon: Int, tint: Int, name: String, line1: String?): View {
        val row = LayoutInflater.from(list.context).inflate(R.layout.volt_trip_stop, list, false)
        row.findViewById<ImageView>(R.id.volt_trip_stop_icon).apply {
            setImageResource(icon)
            ImageViewCompat.setImageTintList(this, ContextCompat.getColorStateList(context, tint))
        }
        row.findViewById<TextView>(R.id.volt_trip_stop_name).text = name
        row.findViewById<TextView>(R.id.volt_trip_stop_line1).apply {
            isVisible = line1 != null
            text = line1
        }
        row.findViewById<View>(R.id.volt_trip_stop_line2).isVisible = false
        row.findViewById<View>(R.id.volt_trip_stop_bar).isVisible = false
        row.findViewById<View>(R.id.volt_trip_stop_actions).isVisible = false
        return row
    }

    private fun departure(list: LinearLayout, step: TripSheet.Step.Departure, input: Input, actions: Actions): View {
        val ctx = list.context
        val soc = if (input.assumingFull) FULL else step.socPercent
        val title = soc?.let { ctx.getString(R.string.volt_trip_start_line, it.roundToInt()) }
            ?: ctx.getString(R.string.volt_trip_departure_unknown)
        val note = if (input.assumingFull) ctx.getString(R.string.volt_route_departure_full) else input.departureNote
        val row = baseRow(list, R.drawable.ic_volt_battery, R.color.volt_energy, title, note)
        row.setOnClickListener { actions.askLevel() }
        return row
    }

    private fun driverStop(list: LinearLayout, step: TripSheet.Step.DriverStop): View = baseRow(
        list,
        R.drawable.ic_volt_pin,
        R.color.volt_on_surface_secondary,
        step.name?.takeIf { it.isNotBlank() } ?: list.context.getString(R.string.volt_trip_user_stop),
        list.context.getString(R.string.volt_trip_user_stop).takeIf { !step.name.isNullOrBlank() },
    )

    private fun arrival(list: LinearLayout, step: TripSheet.Step.Arrival, input: Input): View {
        val ctx = list.context
        val option = checked(input)
        val detail = step.socPercent?.let { soc ->
            option?.let {
                ctx.getString(
                    R.string.volt_trip_arrival_detail,
                    clock(ctx, it.arrivalMs(input.nowMs)),
                    soc.roundToInt().coerceAtLeast(0),
                )
            }
        }
        return baseRow(
            list,
            R.drawable.ic_volt_flag,
            R.color.volt_brand,
            input.destination ?: ctx.getString(R.string.volt_trip_arrival_title),
            detail,
        )
    }

    private fun charge(list: LinearLayout, step: TripSheet.Step.Charge, input: Input, actions: Actions): View {
        val ctx = list.context
        val station = step.stop.charge.stationOnRoute.station
        val name = step.name ?: ctx.getString(R.string.volt_charger_generic_name)
        val km = step.stop.charge.stationOnRoute.routeKm.roundToInt()
        val arrive = step.arrivalSocPercent.roundToInt().coerceAtLeast(0)
        val leave = step.departureSocPercent.roundToInt()
        val reach = clock(ctx, input.nowMs + (step.stop.driveFromStartS * MS).roundToLong())
        val row = baseRow(
            list,
            R.drawable.ic_volt_charging,
            R.color.volt_brand,
            name,
            ctx.getString(R.string.volt_trip_charge_line, km, reach, arrive, leave),
        )
        row.findViewById<TextView>(R.id.volt_trip_stop_line2).apply {
            isVisible = true
            text = if (!step.useful) {
                // A driver's own charger the trip does not need: said, never shown as a 0 % charge.
                ctx.getString(R.string.volt_trip_stop_no_charge, arrive)
            } else {
                listOfNotNull(
                    ctx.getString(R.string.volt_trip_charge_time, duration(ctx, step.chargeS)),
                    input.stopCost(step),
                ).joinToString(SEP)
            }
        }
        row.findViewById<ProgressBar>(R.id.volt_trip_stop_bar).apply {
            isVisible = step.useful
            progress = arrive.coerceIn(0, MAX_PERCENT)
            secondaryProgress = leave.coerceIn(0, MAX_PERCENT)
        }
        row.findViewById<TextView>(R.id.volt_trip_stop_tech).text = listOfNotNull(
            ctx.getString(R.string.volt_trip_station_power, station.maxPowerKw.roundToInt()),
            input.carMaxKw?.takeIf {
                it < station.maxPowerKw
            }?.let { ctx.getString(R.string.volt_trip_stop_car_max, it) },
            input.availability(step),
        ).joinToString(SEP)
        row.findViewById<MaterialButton>(R.id.volt_trip_stop_remove).apply {
            setText(if (step.stop.driverStop) R.string.volt_trip_stop_remove else R.string.volt_trip_stop_replace)
            setOnClickListener {
                if (step.stop.driverStop) actions.removeStop(station.id) else actions.replaceCharger(station.id)
            }
        }
        row.findViewById<View>(R.id.volt_trip_stop_details).setOnClickListener { actions.chargerDetails(step) }
        val body = row.findViewById<View>(R.id.volt_trip_stop_actions)
        body.isVisible = station.id in expanded
        row.setOnClickListener {
            if (!expanded.remove(station.id)) expanded += station.id
            body.isVisible = station.id in expanded
        }
        return row
    }

    /** « 2 h 17 » or « 45 min », with no-break spaces: same wording as the navigation panel. */
    fun duration(ctx: Context, seconds: Double): String = VoltNavTrip.duration(ctx, seconds.roundToLong())

    private fun clock(ctx: Context, ms: Long): String = DateFormat.getTimeFormat(ctx).format(Date(ms))

    private const val SEP = " · "
    private const val NBSP = '\u00A0'
    private const val FULL = 100.0
    private const val MS = 1000.0
    private const val MAX_PERCENT = 100
}

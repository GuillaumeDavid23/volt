package fr.hexoria.volt.app.ui

import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.TextAppearanceSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import androidx.core.widget.TextViewCompat
import app.organicmaps.R
import com.google.android.material.button.MaterialButton
import fr.hexoria.volt.app.VoltNavTrip
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.TopUpChoice
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.trip.EnergyStatus
import fr.hexoria.volt.ev.trip.PrepEnergy
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.TripComparison
import fr.hexoria.volt.ev.trip.TripDistance
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripSheet
import java.util.Date
import java.util.Locale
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
        /** What the destination is (« Bus stop »), for a name that does not say it. */
        val destinationDetail: String? = null,
        val assumingFull: Boolean = false,
        /** « OBD2 · il y a 1 min »: where the departure level comes from. */
        val departureNote: String? = null,
        /** Priced toll when matched to a grid (« péage ≈ 31,20 € »); otherwise worded from the option's [TollInfo]. */
        val tollPriced: String? = null,
        /** Longer toll explanation for the details (« péage sur 412 km, prix inconnu (hors APRR/AREA) »). */
        val tollDetail: String? = null,
        val pricesOwn: Boolean = false,
        val reasons: List<String> = emptyList(),
        /** Where the weather of the estimate comes from (« Météo : prévisions MET Norway »), privacy audit P4. */
        val weatherNote: String? = null,
        val carMaxKw: Int? = null,
        val stopCost: (TripSheet.Step.Charge) -> String? = { null },
        val availability: (TripSheet.Step.Charge) -> String? = { null },
        /** "Access to confirm" on the folded row: a station whose access the router did not verify (22/12). */
        val accessNote: (TripSheet.Step.Charge) -> String? = { null },
        /** A short top-up just before arriving the driver may skip or keep ([fr.hexoria.volt.ev.ChargePlan.topUp]). */
        val topUp: TopUpChoice? = null,
        /** The driver's reserve at the destination, the one [topUp] is about. */
        val reservePercent: Double = PlannerPreferences().arrivalMinSocPercent,
        /** The charge at the destination and the way back; null without anything to say. */
        val stay: String? = null,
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

        /** Opens the sheet on the timeline (« See the full timeline », first charge). */
        fun showTimeline() = Unit

        /** Opens the sheet on the route comparison (« Compare · 3 »). */
        fun showRoutes() = Unit

        /** Keep ([keep]) or skip the short top-up just before arriving. */
        fun chooseTopUp(keep: Boolean) = Unit

        /** Charge at the destination, way back. */
        fun editStay() = Unit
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

    /** [compact] holds volt_trip_compact, always visible; [panel] the opened panel's volt_trip_summary and details. */
    fun bind(compact: View, panel: View, input: Input, actions: Actions) {
        // A new request (destination, level, vehicle, route) starts collapsed.
        if (input.state.generation != boundGeneration) {
            boundGeneration = input.state.generation
            expanded.clear()
        }
        bindCompact(compact, input)
        bindSummary(panel, input, actions)
        bindDetails(panel.findViewById(R.id.volt_trip_details), input, actions)
    }

    private fun bindCompact(compact: View, input: Input) {
        val ctx = compact.context
        val option = checked(input)
        compact.findViewById<TextView>(R.id.volt_trip_destination).apply {
            isVisible = input.destination != null
            text = input.destination?.let {
                listOfNotNull(ctx.getString(R.string.volt_trip_destination, it), input.destinationDetail)
                    .joinToString(SEP)
            }
        }
        val totalS = option?.totalS?.roundToLong() ?: input.routerDriveS
        val km = option?.distanceKm ?: input.routerKm
        compact.findViewById<TextView>(R.id.volt_trip_total).text =
            total(ctx, totalS, km, option?.let { clock(ctx, it.arrivalMs(input.nowMs)) })
        val arrival = option?.arrivalSocPercent?.takeIf { input.state !is PrepState.Unreachable }
        compact.findViewById<TextView>(R.id.volt_trip_arrival).apply {
            isVisible = arrival != null
            if (arrival == null) return@apply
            text = listOfNotNull(
                arrivalSoc(ctx, arrival, input.assumingFull),
                option.stopCount.takeIf { it > 0 }?.let {
                    ctx.resources.getQuantityString(R.plurals.volt_trip_stops, it, it)
                },
            ).joinToString(SEP)
            val low = arrival < input.reservePercent
            val color = ContextCompat.getColorStateList(ctx, if (low) R.color.volt_warning else R.color.volt_energy)
            TextViewCompat.setCompoundDrawableTintList(this, color)
            setTextColor(ContextCompat.getColor(ctx, if (low) R.color.volt_warning else R.color.volt_on_surface))
        }
    }

    private fun bindSummary(panel: View, input: Input, actions: Actions) {
        val ctx = panel.context
        val option = checked(input)
        val summary = panel.findViewById<View>(R.id.volt_trip_summary)
        val facts = summary.findViewById<TextView>(R.id.volt_trip_facts)
        val energy = panel.findViewById<TextView>(R.id.volt_trip_energy)
        val block = summary.findViewById<View>(R.id.volt_prep_energy)
        val routes = input.sheet?.routes.orEmpty()
        summary.findViewById<MaterialButton>(R.id.volt_prep_compare)?.apply {
            isVisible = option != null && routes.size > 1
            text = ctx.getString(R.string.volt_prep_compare, routes.size)
            setOnClickListener { actions.showRoutes() }
        }
        energy.isVisible = option != null
        block?.isVisible = option != null
        if (option == null) {
            facts.isVisible = false
            return
        }
        // « 5 recharges · 2 h 42 de charge »: the levels are in the energy line below, never repeated here.
        facts.isVisible = option.stopCount > 0
        facts.text = if (option.stopCount == 0) {
            null
        } else {
            items(
                listOf(
                    ctx.resources.getQuantityString(R.plurals.volt_trip_stops, option.stopCount, option.stopCount),
                    ctx.getString(R.string.volt_prep_charge_time, duration(ctx, option.chargeS)),
                ),
            )
        }
        energy.text = listOfNotNull(
            VoltRouteCost.energyText(ctx, option.energyCost),
            input.tollPriced ?: tollShort(ctx, option.toll),
        ).joinToString(SEP)
        energy.setOnClickListener { actions.setPrices() }
        val sheet = input.sheet
        if (block != null &&
            sheet != null
        ) {
            bindEnergy(block, PrepEnergy.of(sheet, departureSoc(input), input.nowMs), input, actions)
        }
        block?.let { bindTopUp(it, input, actions) }
    }

    private fun departureSoc(input: Input): Double? = if (input.assumingFull) {
        FULL
    } else {
        input.sheet?.steps?.filterIsInstance<TripSheet.Step.Departure>()?.firstOrNull()?.socPercent
    }

    /** Strip with both levels and the first charge; or the single line of a direct trip (A3 hybrid). */
    private fun bindEnergy(block: View, e: PrepEnergy, input: Input, actions: Actions) {
        val ctx = block.context
        val charges = e as? PrepEnergy.WithCharges
        block.findViewById<VoltEnergyStripView>(R.id.volt_prep_strip).strip = charges?.strip
        listOf(R.id.volt_prep_strip_ends, R.id.volt_prep_first, R.id.volt_prep_timeline_link).forEach {
            block.findViewById<View>(it).isVisible = charges != null
        }
        block.findViewById<View>(R.id.volt_prep_direct).isVisible = charges == null
        val departure = e.departureSocPercent?.roundToInt()
        val arrival = e.arrivalSocPercent?.roundToInt()?.coerceAtLeast(0)
        if (charges == null) {
            block.findViewById<TextView>(R.id.volt_prep_direct_line).text = when {
                arrival == null -> null
                departure == null || input.assumingFull -> arrivalSoc(ctx, arrival.toDouble(), input.assumingFull)
                else -> ctx.getString(R.string.volt_prep_direct, departure, arrival)
            }
            block.findViewById<TextView>(R.id.volt_prep_direct_note).setText(R.string.volt_prep_direct_none)
            // Without a timeline, the departure level is corrected here.
            block.findViewById<View>(R.id.volt_prep_direct).setOnClickListener { actions.askLevel() }
            return
        }
        block.findViewById<TextView>(R.id.volt_prep_strip_start).text = if (input.assumingFull) {
            ctx.getString(R.string.volt_route_departure_full)
        } else {
            end(ctx, departure, R.string.volt_prep_departure)
        }
        block.findViewById<TextView>(R.id.volt_prep_strip_end).text = end(ctx, arrival, R.string.volt_prep_arrival)
        val first = charges.first
        block.findViewById<TextView>(R.id.volt_prep_first_when).text =
            ctx.getString(R.string.volt_prep_first_charge, clock(ctx, charges.firstArrivalMs))
        block.findViewById<TextView>(R.id.volt_prep_first_name).text =
            first.name ?: ctx.getString(R.string.volt_charger_generic_name)
        block.findViewById<TextView>(R.id.volt_prep_first_range).text = ctx.getString(
            R.string.volt_prep_soc_range,
            first.arrivalSocPercent.roundToInt().coerceAtLeast(0),
            first.departureSocPercent.roundToInt(),
        )
        block.findViewById<TextView>(R.id.volt_prep_first_time).text = duration(ctx, first.chargeS)
        block.findViewById<View>(R.id.volt_prep_first).setOnClickListener { actions.showTimeline() }
        block.findViewById<View>(R.id.volt_prep_timeline_link).setOnClickListener { actions.showTimeline() }
    }

    /**
     * Arrival under the reserve unless a short charge just before arriving is kept (Hesdin): both outcomes with their
     * extra time and arrival level, the one shown on the map marked as chosen. Hidden otherwise.
     */
    private fun bindTopUp(block: View, input: Input, actions: Actions) {
        val box = block.findViewById<View>(R.id.volt_prep_topup) ?: return
        val choice = input.topUp
        box.isVisible = choice != null
        if (choice == null) {
            block.findViewById<View>(R.id.volt_prep_direct_note)?.isVisible = true
            return
        }
        val ctx = block.context
        val reserve = input.reservePercent.roundToInt()
        val without = choice.arrivalWithoutPercent.roundToInt().coerceAtLeast(0)
        val with = choice.arrivalWithPercent.roundToInt()
        val km = ctx.getString(
            R.string.volt_assist_km,
            String.format(Locale.getDefault(), "%.1f", choice.kmBeforeArrival),
        )
        box.findViewById<TextView>(R.id.volt_prep_topup_title).text = if (choice.kept) {
            ctx.getString(R.string.volt_topup_title_kept, km, reserve)
        } else {
            ctx.getString(R.string.volt_topup_title_below, without, reserve)
        }
        val name = ChargerNames.readable(choice.stop.stationOnRoute.station)
            ?: ctx.getString(R.string.volt_charger_generic_name)
        box.findViewById<MaterialButton>(R.id.volt_prep_topup_direct).apply {
            text = ctx.getString(R.string.volt_topup_direct, without)
            isAllCaps = false
            setOnClickListener { if (choice.kept) actions.chooseTopUp(false) }
        }
        box.findViewById<MaterialButton>(R.id.volt_prep_topup_keep).apply {
            text = ctx.getString(R.string.volt_topup_keep, name, duration(ctx, choice.extraS), with)
            isAllCaps = false
            setOnClickListener { if (!choice.kept) actions.chooseTopUp(true) }
        }
        // The outcome shown on the map: check mark and accent outline; the other one stays a plain choice.
        listOf(
            R.id.volt_prep_topup_direct to !choice.kept,
            R.id.volt_prep_topup_keep to choice.kept,
        ).forEach { (id, on) ->
            box.findViewById<MaterialButton>(id).let { b ->
                b.icon = if (on) ContextCompat.getDrawable(ctx, R.drawable.ic_check) else null
                b.strokeWidth = ctx.resources.getDimensionPixelSize(
                    if (on) R.dimen.volt_stroke_topup_selected else R.dimen.volt_stroke_accent,
                )
                if (on) {
                    b.strokeColor = ContextCompat.getColorStateList(ctx, R.color.volt_energy_fill)
                    b.iconTint = ContextCompat.getColorStateList(ctx, R.color.volt_energy_fill)
                }
            }
        }
        // « No charging needed » would contradict the arrival under the reserve.
        block.findViewById<View>(R.id.volt_prep_direct_note)?.isVisible = false
    }

    /** « 95 % » in the value size, then « départ » below; the word alone when the level is not known. */
    private fun end(ctx: Context, soc: Int?, label: Int): CharSequence {
        val word = ctx.getString(label)
        if (soc == null) return word
        val text = SpannableStringBuilder(ctx.getString(R.string.volt_percent, soc))
        text.setSpan(
            TextAppearanceSpan(ctx, R.style.Volt_TextAppearance_CellValue),
            0,
            text.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        return text.append('\n').append(word)
    }

    /** « 9 h 42 » in the headline size, then « 681 km · arr. 15:15 » smaller on the same line or the next. */
    private fun total(ctx: Context, seconds: Long, km: Double, arrival: String?): CharSequence {
        val text = SpannableStringBuilder(duration(ctx, seconds.toDouble()))
        val start = text.length
        val rest = arrival?.let { ctx.getString(R.string.volt_prep_km_arrival, TripDistance.number(km), it) }
            ?: ctx.getString(R.string.volt_trip_km, TripDistance.number(km))
        // The distance and arrival go under the duration as one block when the line is too narrow, never split.
        text.append(NBSP).append(' ').append(items(rest.split(SEP)))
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
        details.findViewById<TextView>(R.id.volt_trip_stay)?.apply {
            isVisible = input.stay != null
            text = input.stay
            setOnClickListener { actions.editStay() }
        }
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
            val lines = input.reasons + listOfNotNull(input.weatherNote)
            isVisible = lines.isNotEmpty()
            text = lines.joinToString("\n")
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
        list.isVisible = cards.isNotEmpty()
        list.removeAllViews()
        val shown = input.sheet?.shown
        val shownLetter = cards.indexOfFirst { it.option.id == shown?.id }.takeIf { it >= 0 }?.let(::letter)
        val inflater = LayoutInflater.from(ctx)
        cards.forEachIndexed { i, card ->
            val o = card.option
            val isShown = o.id == shown?.id
            val row = inflater.inflate(R.layout.volt_trip_alternative, list, false)
            row.findViewById<TextView>(R.id.volt_prep_alt_letter).text = letter(i)
            row.findViewById<TextView>(R.id.volt_trip_alt_tag).apply {
                val tag = card.tag?.let { tagText(it) } ?: R.string.volt_trip_card_shown.takeIf { isShown }
                isInvisible = tag == null
                tag?.let(::setText)
            }
            row.findViewById<TextView>(R.id.volt_trip_alt_title).text = duration(ctx, o.totalS)
            val vs = card.vsShown
            row.findViewById<View>(R.id.volt_trip_alt_compare).isVisible = vs != null && shown != null
            if (vs != null && shown != null) {
                row.findViewById<TextView>(R.id.volt_trip_alt_vs).apply {
                    isVisible = shownLetter != null
                    text = shownLetter?.let { ctx.getString(R.string.volt_a451_vs, it) }
                }
                bindDeltas(row.findViewById(R.id.volt_trip_alt_delta), deltas(ctx, vs, o, shown))
            }
            bindFacts(row, o, input)
            row.findViewById<TextView>(R.id.volt_prep_alt_verdict).apply {
                val problem = o.energy != EnergyStatus.WithinReserve || !o.feasible
                isVisible = problem
                text = cardEnergy(ctx, o).takeIf { problem }
                setTextColor(ContextCompat.getColor(ctx, R.color.volt_warning))
            }
            row.isSelected = isShown
            row.contentDescription = null
            // Every card but the shown route's can be chosen, whatever flag a late estimate carries.
            if (!isShown) row.setOnClickListener { actions.chooseRoute(o) }
            list.addView(row)
        }
    }

    /**
     * « arr. 02:49 · 17 % à l'arrivée », then « 4 recharges · 3 h 02 de charge · ≈ 35,20 € · 664 km · sans péage ».
     * Each item keeps its words together (no-break spaces): the lines wrap between items, never inside one.
     */
    private fun bindFacts(row: View, o: TripOption, input: Input) {
        val ctx = row.context
        val soc = o.arrivalSocPercent?.roundToInt()?.coerceAtLeast(0)
        row.findViewById<TextView>(R.id.volt_trip_alt_arrival).apply {
            text = items(
                listOfNotNull(
                    ctx.getString(R.string.volt_a451_arrival, clock(ctx, o.arrivalMs(input.nowMs))),
                    soc?.let { ctx.getString(R.string.volt_trip_arrival_soc, it) },
                ),
            )
            val low = o.energy is EnergyStatus.BelowReserve
            setTextColor(ContextCompat.getColor(ctx, if (low) R.color.volt_warning else R.color.volt_on_surface))
        }
        val stops = if (o.stopCount == 0) {
            ctx.getString(R.string.volt_trip_no_stop)
        } else {
            ctx.resources.getQuantityString(R.plurals.volt_trip_stops, o.stopCount, o.stopCount)
        }
        // A route not built yet is the planner's estimate, and says so where its charges are.
        val charges = if (o.checked) stops else ctx.getString(R.string.volt_trip_card_estimate, stops)
        row.findViewById<TextView>(R.id.volt_trip_alt_text).text = items(
            listOfNotNull(
                charges,
                o.chargeS.takeIf { o.stopCount > 0 }
                    ?.let { ctx.getString(R.string.volt_prep_charge_time, duration(ctx, it)) },
                cost(ctx, o.energyCost),
                ctx.getString(R.string.volt_trip_km, TripDistance.number(o.distanceKm)),
                tollCard(ctx, o.toll),
            ),
        )
    }

    /**
     * Items joined by « · », the separator never starting a line, and each figure kept with its unit (« 3 h 02 »,
     * « 664 km », « ≈ 35,20 € »): narrow lines wrap between words, never inside a figure.
     */
    private fun items(parts: List<String>): String = parts.joinToString("$NBSP· ") { part ->
        part.indices.joinToString("") { i ->
            val c = part[i]
            val glued = c == ' ' && (sticky(part.getOrNull(i - 1)) || sticky(part.getOrNull(i + 1)))
            if (glued) NBSP.toString() else c.toString()
        }
    }

    private fun sticky(c: Char?): Boolean = c != null && (c.isDigit() || c in "≈€%→")

    /** One difference of a route with the shown one; [gain] true in its favour, false against, null neutral. */
    data class Delta(val text: String, val gain: Boolean?)

    private fun bindDeltas(group: ViewGroup, deltas: List<Delta>) {
        group.removeAllViews()
        val inflater = LayoutInflater.from(group.context)
        deltas.forEach { d ->
            val pill = inflater.inflate(R.layout.volt_a451_delta_pill, group, false) as TextView
            pill.text = d.text.replace(' ', NBSP)
            when (d.gain) {
                true -> {
                    pill.setBackgroundResource(R.drawable.bg_volt_a451_delta_gain)
                    pill.setTextColor(ContextCompat.getColor(group.context, R.color.volt_success))
                }

                false -> {
                    pill.setBackgroundResource(R.drawable.bg_volt_a451_delta_loss)
                    pill.setTextColor(ContextCompat.getColor(group.context, R.color.volt_warning))
                }

                null -> Unit
            }
            group.addView(pill)
        }
    }

    /** A, B, C… in the router's order, as the labels on the map. */
    private fun letter(i: Int): String = ('A' + i).toString()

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

    internal fun tollCard(ctx: Context, toll: TollInfo): String = ctx.getString(
        when (toll) {
            TollInfo.None -> R.string.volt_trip_alt_no_toll
            is TollInfo.Tolled -> R.string.volt_trip_alt_toll
            TollInfo.Unknown -> R.string.volt_trip_alt_toll_unknown
        },
    )

    internal fun tagText(tag: TripSheet.Tag): Int = when (tag) {
        TripSheet.Tag.FASTEST -> R.string.volt_trip_tag_fastest
        TripSheet.Tag.NO_TOLL -> R.string.volt_trip_tag_no_toll
        TripSheet.Tag.CHEAPEST -> R.string.volt_trip_tag_cheapest
        TripSheet.Tag.FEWEST_STOPS -> R.string.volt_trip_tag_fewest
    }

    internal fun cost(ctx: Context, m: Money): String = when (m) {
        is Money.Known -> ctx.getString(R.string.volt_trip_card_cost, VoltRouteCost.euros(ctx, m.eur))
        is Money.Unknown -> ctx.getString(R.string.volt_trip_card_cost_unknown)
    }

    /**
     * The card's route [o] against the [shown] one ([c] is their comparison): time, energy cost, charges, then distance
     * and level on arrival, each only when it differs enough to matter; « équivalent » when nothing does.
     */
    fun deltas(ctx: Context, c: TripComparison, o: TripOption, shown: TripOption): List<Delta> {
        val out = mutableListOf<Delta>()
        // minutesSaved > 0: this card is faster than the shown route.
        val minutes = c.minutesSaved
        if (c.timeMatters) {
            out += if (minutes > 0) {
                Delta(ctx.getString(R.string.volt_trip_delta_min_less, minutes), true)
            } else {
                Delta(ctx.getString(R.string.volt_trip_delta_min_more, -minutes), false)
            }
        }
        val eur = c.energyEurMore
        if (c.costMatters && eur != null) {
            val text = VoltRouteCost.euros(ctx, abs(eur))
            out += if (eur > 0) {
                Delta(ctx.getString(R.string.volt_trip_delta_eur_more, text), false)
            } else {
                Delta(ctx.getString(R.string.volt_trip_delta_eur_less, text), true)
            }
        }
        val stops = c.extraStops
        if (stops != 0) {
            val res = if (stops > 0) R.plurals.volt_trip_delta_stops_more else R.plurals.volt_trip_delta_stops_less
            out += Delta(ctx.resources.getQuantityString(res, abs(stops), abs(stops)), stops < 0)
        }
        val km = (o.distanceKm - shown.distanceKm).roundToInt()
        if (km != 0) {
            out +=
                Delta(
                    ctx.getString(
                        if (km >
                            0
                        ) {
                            R.string.volt_a451_km_more
                        } else {
                            R.string.volt_a451_km_less
                        },
                        abs(km),
                    ),
                    null,
                )
        }
        val mine = o.arrivalSocPercent?.roundToInt()?.coerceAtLeast(0)
        val theirs = shown.arrivalSocPercent?.roundToInt()?.coerceAtLeast(0)
        if (mine != null && theirs != null && mine != theirs) {
            val points = mine - theirs
            val res = if (points > 0) R.plurals.volt_a451_soc_more else R.plurals.volt_a451_soc_less
            out += Delta(ctx.resources.getQuantityString(res, abs(points), abs(points)), points > 0)
        }
        return out.ifEmpty { listOf(Delta(ctx.getString(R.string.volt_trip_delta_same), null)) }
    }

    private fun bindTimeline(details: View, input: Input, actions: Actions) {
        val list = details.findViewById<LinearLayout>(R.id.volt_trip_timeline)
        list.removeAllViews()
        // A direct trip has no timeline (A3 hybrid): its one line is in the summary. A driver's stop keeps it.
        val steps = input.sheet?.steps.orEmpty()
            .takeIf { all -> all.any { it is TripSheet.Step.Charge || it is TripSheet.Step.DriverStop } }
            .orEmpty()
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

    /** [tint] null keeps the icon's own colors (charge hexagon, arrival flag). */
    private fun baseRow(list: LinearLayout, icon: Int, tint: Int?, name: String, line1: String?): View {
        val row = LayoutInflater.from(list.context).inflate(R.layout.volt_trip_stop, list, false)
        row.findViewById<ImageView>(R.id.volt_trip_stop_icon).apply {
            setImageResource(icon)
            ImageViewCompat.setImageTintList(this, tint?.let { ContextCompat.getColorStateList(context, it) })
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
            R.drawable.ic_volt_flag_tile,
            null,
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
            R.drawable.ic_volt_hex_charge,
            null,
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
                    input.accessNote(step),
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

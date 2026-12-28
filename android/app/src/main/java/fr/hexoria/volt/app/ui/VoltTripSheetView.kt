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
import androidx.annotation.StringRes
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
import fr.hexoria.volt.ev.trip.RouteWay
import fr.hexoria.volt.ev.trip.TripComparison
import fr.hexoria.volt.ev.trip.TripDistance
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripSheet
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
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
        /** When the trip starts: the clock times of the sheet are counted from it. */
        val nowMs: Long,
        /** The departure the driver chose, null for now. */
        val plannedMs: Long? = null,
        /** What the destination is (« Bus stop »), for a name that does not say it. */
        val destinationDetail: String? = null,
        /** « Vers %1$s », or that the guidance to it is paused ([VoltNavRoutes]). */
        @StringRes val destinationText: Int = R.string.volt_trip_destination,
        val assumingFull: Boolean = false,
        /** « OBD2 · il y a 1 min »: where the departure level comes from. */
        val departureNote: String? = null,
        /** « estimé », « SIM »: said beside the departure level everywhere, null when it was read or typed. */
        val departureOrigin: String? = null,
        /** « Péage 31,20 € » when every station has a price; otherwise worded from the option's [TollInfo]. */
        val tollPriced: String? = null,
        /** Longer toll explanation for the details (« péage sur 412 km, prix inconnu »). */
        val tollDetail: String? = null,
        val pricesOwn: Boolean = false,
        /** Why there is a single route ([VoltCompareLine.alone]): the others are searched, or there is none. */
        @StringRes val alone: Int? = null,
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
        /** The meal during a charge; null when the trip runs over none. */
        val meal: String? = null,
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

        /** Opens the sheet on the choice of the short top-up. */
        fun showTopUp() = Unit

        /** Keep ([keep]) or skip the short top-up just before arriving. */
        fun chooseTopUp(keep: Boolean) = Unit

        /** Charge at the destination, way back. */
        fun editStay() = Unit

        /** What to eat during a charge. */
        fun editMeal() = Unit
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
        VoltDepartureSheet.bindChip(compact.findViewById(R.id.volt_departure), input.plannedMs)
        val ready = checked(input) != null
        VoltCompareLine.bind(
            compact.findViewById(R.id.volt_trip_compare),
            if (ready) input.sheet?.routes.orEmpty().size else 0,
            // Only while they are searched: that there is none is no reason to act, the opened panel says it.
            input.alone?.takeIf { ready && it == R.string.volt_drive_routes_searching },
            actions::showRoutes,
        )
        bindCharges(compact, input, actions)
        bindTopUpLine(compact.findViewById(R.id.volt_trip_topup), input.takeIf { ready }, actions)
        bindSummary(panel, input, actions)
        bindDetails(panel.findViewById(R.id.volt_trip_details), input, actions)
    }

    private fun bindCompact(compact: View, input: Input) {
        val ctx = compact.context
        val option = checked(input)
        compact.findViewById<TextView>(R.id.volt_trip_destination).apply {
            isVisible = input.destination != null
            text = input.destination?.let {
                listOfNotNull(ctx.getString(input.destinationText, it), input.destinationDetail)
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
                // With charges, the strip under this line says it, unless it needs its explanation.
                arrivalSoc(ctx, arrival, input.assumingFull)
                    .takeIf { option.stopCount == 0 || input.assumingFull },
                option.stopCount.takeIf { it > 0 }?.let {
                    ctx.resources.getQuantityString(R.plurals.volt_trip_stops, it, it)
                },
                option.stopCount.takeIf { it > 0 }?.let { VoltMealText.total(ctx, option) },
            ).joinToString(SEP)
            val low = arrival < input.reservePercent
            val color = ContextCompat.getColorStateList(ctx, if (low) R.color.volt_warning else R.color.volt_energy)
            TextViewCompat.setCompoundDrawableTintList(this, color)
            setTextColor(ContextCompat.getColor(ctx, if (low) R.color.volt_warning else R.color.volt_on_surface))
        }
    }

    /** What the folded sheet says of the charges: the strip with both levels, then the first charge. */
    private fun bindCharges(compact: View, input: Input, actions: Actions) {
        val sheet = input.sheet?.takeIf { checked(input) != null }
        val energy = sheet?.let { PrepEnergy.of(it, departureSoc(input), input.nowMs) } as? PrepEnergy.WithCharges
        val strip = compact.findViewById<View>(R.id.volt_prep_strip_block)
        val tile = compact.findViewById<View>(R.id.volt_prep_first)
        strip.isVisible = energy != null
        tile.isVisible = energy != null
        if (energy == null) return
        bindStrip(strip, energy, input)
        bindFirst(tile, energy, several = checked(input)!!.stopCount > 1)
        listOf(strip, tile).forEach { v -> v.setOnClickListener { actions.showTimeline() } }
    }

    private fun bindStrip(block: View, energy: PrepEnergy.WithCharges, input: Input) {
        val ctx = block.context
        block.findViewById<VoltEnergyStripView>(R.id.volt_prep_strip).strip = energy.strip
        val origin = input.departureOrigin?.let { ctx.getString(R.string.volt_prep_departure_origin, it) }
        block.findViewById<TextView>(R.id.volt_prep_strip_start).text = if (input.assumingFull) {
            ctx.getString(R.string.volt_route_departure_full)
        } else {
            end(ctx, energy.departureSocPercent?.roundToInt(), origin ?: ctx.getString(R.string.volt_prep_departure))
        }
        val arrival = energy.arrivalSocPercent?.roundToInt()?.coerceAtLeast(0)
        block.findViewById<TextView>(R.id.volt_prep_strip_end).text =
            end(ctx, arrival, ctx.getString(R.string.volt_prep_arrival))
    }

    private fun bindSummary(panel: View, input: Input, actions: Actions) {
        val ctx = panel.context
        val option = checked(input)
        val block = panel.findViewById<View>(R.id.volt_prep_energy)
        val energy = panel.findViewById<TextView>(R.id.volt_trip_energy)
        energy.isVisible = option != null
        block.isVisible = option != null
        if (option == null) return
        energy.text = listOfNotNull(
            energyCost(ctx, option),
            input.tollPriced ?: tollShort(ctx, option.toll),
            VoltRouteCards.total(ctx, option),
        ).joinToString(SEP)
        energy.setOnClickListener { actions.setPrices() }
        bindDirect(block, option, input, actions)
        bindTopUp(block, input, actions)
    }

    /** With charges, what the drive uses is not what is paid at the chargers: the words tell them apart. */
    private fun energyCost(ctx: Context, option: TripOption): String {
        val known = option.energyCost as? Money.Known
        return if (known == null || option.stopCount == 0) {
            VoltRouteCost.energyText(ctx, option.energyCost)
        } else {
            ctx.getString(R.string.volt_trip_energy_used, VoltRouteCost.euros(ctx, known.eur))
        }
    }

    private fun departureSoc(input: Input): Double? = if (input.assumingFull) {
        FULL
    } else {
        input.sheet?.steps?.filterIsInstance<TripSheet.Step.Departure>()?.firstOrNull()?.socPercent
    }

    /** A direct trip has no timeline: its departure level is said and corrected here. */
    private fun bindDirect(block: View, option: TripOption, input: Input, actions: Actions) {
        val ctx = block.context
        val row = block.findViewById<View>(R.id.volt_prep_direct)
        row.isVisible = option.stopCount == 0
        if (!row.isVisible) return
        val level = departureSoc(input)?.takeUnless { input.assumingFull }?.roundToInt()
        block.findViewById<TextView>(R.id.volt_prep_direct_line).text = when {
            input.assumingFull -> ctx.getString(R.string.volt_route_departure_full)

            level == null -> ctx.getString(R.string.volt_trip_departure_unknown)

            else -> listOfNotNull(ctx.getString(R.string.volt_trip_start_line, level), input.departureOrigin)
                .joinToString(SEP)
        }
        block.findViewById<TextView>(R.id.volt_prep_direct_note).setText(R.string.volt_prep_direct_none)
        row.setOnClickListener { actions.askLevel() }
    }

    /** The first charge, in the folded sheet: the one thing to know besides the figures above it. */
    private fun bindFirst(tile: View, energy: PrepEnergy.WithCharges, several: Boolean) {
        val ctx = tile.context
        val first = energy.first
        tile.findViewById<TextView>(R.id.volt_prep_first_when).text = ctx.getString(
            if (several) R.string.volt_prep_first_charge else R.string.volt_prep_only_charge,
            clock(ctx, energy.firstArrivalMs),
        )
        tile.findViewById<TextView>(R.id.volt_prep_first_name).text =
            first.name ?: ctx.getString(R.string.volt_charger_generic_name)
        tile.findViewById<TextView>(R.id.volt_prep_first_range).text = ctx.getString(
            R.string.volt_prep_soc_range,
            first.arrivalSocPercent.roundToInt().coerceAtLeast(0),
            first.departureSocPercent.roundToInt(),
        )
        tile.findViewById<TextView>(R.id.volt_prep_first_time).text = duration(ctx, first.chargeS)
    }

    /** The choice of [bindTopUp] in one line of the folded sheet: nobody looks for it further down. */
    private fun bindTopUpLine(line: TextView, input: Input?, actions: Actions) {
        val choice = input?.let(::topUp)?.takeIf { it.optional }
        line.isVisible = choice != null
        if (choice == null) return
        val ctx = line.context
        line.text = if (choice.kept) {
            ctx.getString(R.string.volt_topup_line_kept, duration(ctx, choice.extraS))
        } else {
            ctx.getString(R.string.volt_topup_line_skipped, choice.arrivalWithoutPercent.roundToInt().coerceAtLeast(0))
        }
        line.setOnClickListener { actions.showTopUp() }
    }

    /** Margins raised by the route check may ask for more than the reserve: nothing to choose then. */
    private fun topUp(input: Input): TopUpChoice? =
        input.topUp?.takeIf { it.arrivalWithoutPercent < input.reservePercent }

    /**
     * Arrival under the reserve unless a short charge is kept (Hesdin): both outcomes with their
     * extra time and arrival level, the one shown on the map marked as chosen. Hidden otherwise.
     */
    private fun bindTopUp(block: View, input: Input, actions: Actions) {
        val box = block.findViewById<View>(R.id.volt_prep_topup)
        val choice = topUp(input)
        box.isVisible = choice != null
        if (choice == null) {
            block.findViewById<View>(R.id.volt_prep_direct_note).isVisible = true
            return
        }
        val ctx = block.context
        val without = choice.arrivalWithoutPercent.roundToInt().coerceAtLeast(0)
        val with = choice.arrivalWithPercent.roundToInt()
        box.findViewById<TextView>(R.id.volt_prep_topup_title).text = topUpTitle(ctx, choice, input)
        listOf(R.id.volt_prep_topup_direct, R.id.volt_prep_topup_keep).forEach {
            box.findViewById<View>(it).isVisible = choice.optional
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
        markChosen(box, choice.kept)
        // « No charging needed » would contradict the arrival under the reserve.
        block.findViewById<View>(R.id.volt_prep_direct_note).isVisible = false
    }

    private fun topUpTitle(ctx: Context, choice: TopUpChoice, input: Input): String {
        val reserve = input.reservePercent.roundToInt()
        val without = choice.arrivalWithoutPercent.roundToInt()
        return when {
            !choice.optional && without > 0 -> ctx.getString(R.string.volt_topup_title_needed, without)

            !choice.optional -> ctx.getString(R.string.volt_topup_title_needed_empty)

            choice.kept ->
                ctx.getString(R.string.volt_topup_title_kept, ahead(ctx, choice.kmBeforeArrival), reserve)

            else -> ctx.getString(R.string.volt_topup_title_below, without.coerceAtLeast(0), reserve)
        }
    }

    private fun markChosen(box: View, kept: Boolean) {
        val ctx = box.context
        // The outcome shown on the map: check mark and accent outline; the other one stays a plain choice.
        listOf(
            R.id.volt_prep_topup_direct to !kept,
            R.id.volt_prep_topup_keep to kept,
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
    }

    /** « 2,1 km », « 58 km ». */
    private fun ahead(ctx: Context, km: Double): String {
        val number = String.format(Locale.getDefault(), if (km < WHOLE_KM) "%.1f" else "%.0f", km)
        return ctx.getString(R.string.volt_assist_km, number)
    }

    /** « 95 % » over « départ », under an end of the strip. */
    private fun end(ctx: Context, soc: Int?, word: String): CharSequence {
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
    internal fun total(ctx: Context, seconds: Long, km: Double, arrival: String?): CharSequence {
        val text = SpannableStringBuilder(duration(ctx, seconds.toDouble()))
        val start = text.length
        val rest = arrival?.let { ctx.getString(R.string.volt_prep_km_arrival, TripDistance.number(km), it) }
            ?: ctx.getString(R.string.volt_trip_km, TripDistance.number(km))
        // The distance and arrival go under the duration as one block when the line is too narrow, never split.
        text.append(NBSP).append(' ').append(VoltRouteCards.items(rest.split(SEP)))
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

    /** An answer of the driver, changed by a tap. */
    private fun bindLine(line: TextView?, text: String?, edit: () -> Unit) {
        line?.isVisible = text != null
        line?.text = text
        line?.setOnClickListener { edit() }
    }

    private fun bindDetails(details: View, input: Input, actions: Actions) {
        val ctx = details.context
        val option = checked(input)
        val ready = input.state is PrepState.Ready
        details.isVisible = ready && input.sheet != null
        if (!details.isVisible) return
        VoltRouteCards.bind(details, input, actions)
        bindTimeline(details, input, actions)
        details.findViewById<TextView>(R.id.volt_trip_alone).apply {
            val why = input.alone?.takeIf { it != R.string.volt_drive_routes_searching }
            isVisible = why != null && input.sheet?.routes.orEmpty().size < 2
            text = why?.let(ctx::getString)
        }
        bindLine(details.findViewById(R.id.volt_trip_stay), input.stay, actions::editStay)
        bindLine(details.findViewById(R.id.volt_trip_meal), input.meal, actions::editMeal)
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
                    if (VoltMealText.eats(option)) R.string.volt_meal_split else R.string.volt_trip_split,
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
        details.findViewById<TextView>(R.id.volt_trip_prices).text = prices(ctx, input, option)
        details.findViewById<View>(R.id.volt_trip_set_prices).setOnClickListener { actions.setPrices() }
        details.findViewById<MaterialButton>(R.id.volt_trip_check_availability).apply {
            isVisible = option?.stops?.isNotEmpty() == true
            setOnClickListener { actions.checkAvailability(it) }
        }
    }

    /** What the amounts count, then where the prices come from. */
    private fun prices(ctx: Context, input: Input, option: TripOption?): String {
        val used = option?.takeIf { it.stopCount > 0 && it.energyCost is Money.Known }
            ?.let { ctx.getString(R.string.volt_trip_energy_used_note) }
        val source = listOfNotNull(
            input.tollDetail,
            ctx.getString(if (input.pricesOwn) R.string.volt_trip_prices_own else R.string.volt_trip_prices_indicative),
        ).joinToString(SEP)
        return listOfNotNull(used, source).joinToString("\n")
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
                    VoltMealText.time(ctx, step.stop.charge),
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

    internal fun clock(ctx: Context, ms: Long): String = DateFormat.getTimeFormat(ctx).format(Date(ms))

    private const val SEP = " · "

    private const val NBSP = '\u00A0'
    private const val FULL = 100.0
    private const val MS = 1000.0
    private const val MAX_PERCENT = 100
    private const val WHOLE_KM = 10.0
}

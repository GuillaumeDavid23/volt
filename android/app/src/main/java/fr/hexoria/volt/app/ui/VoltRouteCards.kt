package fr.hexoria.volt.app.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import app.organicmaps.R
import fr.hexoria.volt.app.VoltDriveRoutes
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.toll.TollEstimate
import fr.hexoria.volt.ev.trip.EnergyStatus
import fr.hexoria.volt.ev.trip.RouteWay
import fr.hexoria.volt.ev.trip.TollTrade
import fr.hexoria.volt.ev.trip.TripComparison
import fr.hexoria.volt.ev.trip.TripDistance
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripSheet
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** The proposed routes of the preparation sheet ([VoltTripSheetView]), one card per [TripSheet.RouteCard]. */
object VoltRouteCards {
    fun bind(details: View, input: VoltTripSheetView.Input, actions: VoltTripSheetView.Actions) {
        val list = details.findViewById<LinearLayout>(R.id.volt_trip_alternatives)
        val cards = input.sheet?.routes.orEmpty()
        details.findViewById<View>(R.id.volt_trip_alternatives_title).isVisible = cards.isNotEmpty()
        fill(list, cards, input.sheet?.shown, input.nowMs, actions::chooseRoute)
    }

    /** The routes of a trip without any charge to plan ([VoltDriveRoutes]); [block] hides when there is no choice. */
    fun bindDrive(block: View, cards: List<TripSheet.RouteCard>, nowMs: Long, choose: (TripOption) -> Unit) {
        block.isVisible = cards.isNotEmpty()
        val shown = cards.firstOrNull { it.option.active }?.option
        fill(block.findViewById(R.id.volt_drive_routes_list), cards, shown, nowMs, choose)
    }

    private fun fill(
        list: LinearLayout,
        cards: List<TripSheet.RouteCard>,
        shown: TripOption?,
        nowMs: Long,
        choose: (TripOption) -> Unit,
    ) {
        val ctx = list.context
        list.isVisible = cards.isNotEmpty()
        list.removeAllViews()
        val shownLetter = cards.indexOfFirst { it.option.id == shown?.id }.takeIf { it >= 0 }?.let(::letter)
        val inflater = LayoutInflater.from(ctx)
        cards.forEachIndexed { i, card ->
            val o = card.option
            val isShown = o.id == shown?.id
            val row = inflater.inflate(R.layout.volt_trip_alternative, list, false)
            row.findViewById<TextView>(R.id.volt_prep_alt_letter).text = letter(i)
            row.findViewById<TextView>(R.id.volt_trip_alt_tag).apply {
                setText(card.tag?.let(::tagText) ?: untagged(isShown))
            }
            row.findViewById<TextView>(R.id.volt_trip_alt_title).text = VoltTripSheetView.duration(ctx, o.totalS)
            bindWay(row.findViewById(R.id.volt_trip_alt_way), card)
            val vs = card.vsShown
            row.findViewById<View>(R.id.volt_trip_alt_compare).isVisible = vs != null && shown != null
            if (vs != null && shown != null) {
                row.findViewById<TextView>(R.id.volt_trip_alt_vs).apply {
                    isVisible = shownLetter != null
                    text = shownLetter?.let { ctx.getString(R.string.volt_a451_vs, it) }
                }
                bindDeltas(row.findViewById(R.id.volt_trip_alt_delta), deltas(ctx, vs, card, shown))
            }
            bindFacts(row, o, nowMs, card.trade)
            row.findViewById<TextView>(R.id.volt_prep_alt_verdict).apply {
                val problem = o.energy != EnergyStatus.WithinReserve || !o.feasible
                isVisible = problem
                text = cardEnergy(ctx, o).takeIf { problem }
                setTextColor(ContextCompat.getColor(ctx, R.color.volt_warning))
            }
            row.isSelected = isShown
            row.contentDescription = null
            // Every card but the shown route's can be chosen, whatever flag a late estimate carries.
            if (!isShown) row.setOnClickListener { choose(o) }
            list.addView(row)
        }
    }

    /**
     * « arr. 02:49 · 17 % à l'arrivée », then « 4 recharges · 3 h 02 de charge · environ 35 € · 664 km · sans péage ».
     * Each item keeps its words together (no-break spaces): the lines wrap between items, never inside one.
     */
    private fun bindFacts(row: View, o: TripOption, nowMs: Long, trade: TollTrade?) {
        val ctx = row.context
        val soc = o.arrivalSocPercent?.roundToInt()?.coerceAtLeast(0)
        row.findViewById<TextView>(R.id.volt_trip_alt_arrival).apply {
            text = items(
                listOfNotNull(
                    ctx.getString(R.string.volt_a451_arrival, VoltTripSheetView.clock(ctx, o.arrivalMs(nowMs))),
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
        // No level on arrival: a car without any charge to plan.
        val drive = o.checked && o.stopCount == 0 && o.arrivalSocPercent == null
        row.findViewById<TextView>(R.id.volt_trip_alt_text).text = items(
            listOfNotNull(
                charges.takeIf { !drive },
                o.takeIf { it.stopCount > 0 }?.let { VoltMealText.total(ctx, it) },
                energy(ctx, o).takeIf { !drive || o.energyCost is Money.Known },
                ctx.getString(R.string.volt_trip_km, TripDistance.number(o.distanceKm)),
                tollCard(ctx, o.toll, o.tollPrice),
                total(ctx, o),
            ),
        ) + trade?.let { "\n" + trade(ctx, it, o) }.orEmpty()
    }

    /** « environ 2,28 € d'énergie » beside a toll without a price: alone, it would read as the trip's cost. */
    internal fun energy(ctx: Context, o: TripOption): String = energy(ctx, o.energyCost, o.toll, o.tollPrice)

    internal fun energy(ctx: Context, cost: Money, toll: TollInfo, price: TollEstimate? = null): String {
        val known = cost as? Money.Known
        val tollMissing = toll != TollInfo.None && price !is TollEstimate.Priced
        if (known == null || !tollMissing) return cost(ctx, cost)
        return ctx.getString(R.string.volt_energy_cost, VoltRouteCost.euros(ctx, known.eur))
    }

    /** Energy and tolls together, when both are known and there is a toll to add. */
    internal fun total(ctx: Context, o: TripOption): String? {
        if (o.tollPrice !is TollEstimate.Priced) return null
        return (o.totalCost as? Money.Known)?.let {
            ctx.getString(R.string.volt_toll_total, VoltRouteCost.euros(ctx, it.eur))
        }
    }

    /**
     * What the toll brings, energy included: « 22 min gagnées pour 7,30 € de plus, soit 0,33 € par minute » on the
     * tolled route, « 7,30 € économisés pour 22 min de plus » on the toll-free one.
     */
    internal fun trade(ctx: Context, t: TollTrade, o: TripOption): String {
        val eur = VoltRouteCost.euros(ctx, abs(t.eurMore))
        val min = abs(t.minutesSaved)
        val perMinute = t.eurPerMinute
        return when {
            perMinute == null -> ctx.getString(
                if (t.eurMore > 0) R.string.volt_toll_no_time else R.string.volt_toll_no_dearer,
                eur,
            )

            o.toll == TollInfo.None -> ctx.getString(R.string.volt_toll_saved, eur, min)

            else -> ctx.getString(R.string.volt_toll_trade, min, eur, VoltRouteCost.euros(ctx, perMinute))
        }.replace(FIGURE, "$1$NBSP$2")
    }

    /**
     * Items joined by « · », the separator never starting a line, and each figure kept with its unit (« 3 h 02 »,
     * « 664 km », « environ 35,20 € »): narrow lines wrap between words, never inside a figure.
     */
    internal fun items(parts: List<String>): String = parts.joinToString("$NBSP· ") { part ->
        part.indices.joinToString("") { i ->
            val c = part[i]
            val glued = c == ' ' && (sticky(part.getOrNull(i - 1)) || sticky(part.getOrNull(i + 1)))
            if (glued) NBSP.toString() else c.toString()
        }
    }

    private fun sticky(c: Char?): Boolean = c != null && (c.isDigit() || c in "€%→")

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

    /** [price] null while it is worked out: the route is then only « avec péage ». */
    internal fun tollCard(ctx: Context, toll: TollInfo, price: TollEstimate? = null): String = when {
        price is TollEstimate.Priced -> VoltRouteCost.tollPrice(ctx, price)

        toll is TollInfo.Tolled && price != null -> ctx.getString(R.string.volt_trip_toll_price_unknown)

        else -> ctx.getString(
            when (toll) {
                TollInfo.None -> R.string.volt_trip_alt_no_toll
                is TollInfo.Tolled -> R.string.volt_trip_alt_toll
                TollInfo.Unknown -> R.string.volt_trip_alt_toll_unknown
            },
        )
    }

    /** Title of a card nothing sets apart: the shown route, or simply another one. */
    private fun untagged(shown: Boolean): Int =
        if (shown) R.string.volt_trip_card_shown else R.string.volt_trip_card_other

    /** « Par N 25 et D 929 · sans autoroute »: how the driver recognises the route, null when the map says nothing. */
    fun way(ctx: Context, card: TripSheet.RouteCard): String? {
        val roads = card.roads.map { it.replace(' ', NBSP) }
        val via = when (roads.size) {
            0 -> null
            1 -> ctx.getString(R.string.volt_trip_way_one, roads[0])
            else -> ctx.getString(R.string.volt_trip_way_two, roads[0], roads[1])
        }
        return listOfNotNull(via, motorway(ctx, card)).takeIf { it.isNotEmpty() }?.joinToString(SEP)
            ?.replaceFirstChar { it.uppercase() }
    }

    private fun motorway(ctx: Context, card: TripSheet.RouteCard): String? = when (card.motorway) {
        RouteWay.Motorway.NONE -> ctx.getString(R.string.volt_trip_way_no_motorway)
        RouteWay.Motorway.MOSTLY -> ctx.getString(R.string.volt_trip_way_motorway)
        null -> null
    }

    /** The [way] as the driver sees it on the road signs. */
    private fun bindWay(group: ViewGroup, card: TripSheet.RouteCard) {
        val ctx = group.context
        val inflater = LayoutInflater.from(ctx)
        fun add(layout: Int, label: String) {
            val view = inflater.inflate(layout, group, false) as TextView
            view.text = label
            view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            group.addView(view)
        }
        group.removeAllViews()
        card.roads.forEach { add(R.layout.volt_road_badge, it) }
        motorway(ctx, card)?.let { add(R.layout.volt_road_badge_note, it) }
        group.contentDescription = way(ctx, card)
        group.isVisible = group.contentDescription != null
    }

    internal fun tagText(tag: TripSheet.Tag): Int = when (tag) {
        TripSheet.Tag.FASTEST -> R.string.volt_trip_tag_fastest
        TripSheet.Tag.FASTEST_NO_TOLL -> R.string.volt_trip_tag_fastest_no_toll
        TripSheet.Tag.NO_TOLL -> R.string.volt_trip_tag_no_toll
        TripSheet.Tag.TOLL -> R.string.volt_trip_tag_toll
        TripSheet.Tag.CHEAPEST -> R.string.volt_trip_tag_cheapest
        TripSheet.Tag.FEWEST_STOPS -> R.string.volt_trip_tag_fewest
    }

    internal fun cost(ctx: Context, m: Money): String = when (m) {
        is Money.Known -> ctx.getString(R.string.volt_trip_card_cost, VoltRouteCost.euros(ctx, m.eur))
        is Money.Unknown -> ctx.getString(R.string.volt_trip_card_cost_unknown)
    }

    /**
     * The [card]'s route against the [shown] one ([c] is their comparison): time, toll (unless the title already says
     * it), cost with the tolls, charges, then distance and level on arrival, each only when it differs enough to
     * matter; « équivalent » when nothing does.
     */
    fun deltas(ctx: Context, c: TripComparison, card: TripSheet.RouteCard, shown: TripOption): List<Delta> =
        listOfNotNull(
            time(ctx, c),
            toll(ctx, c).takeIf { card.tag !in TOLL_TAGS },
            cost(ctx, c),
            charges(ctx, c),
            distance(ctx, card.option, shown),
            level(ctx, card.option, shown),
        ).ifEmpty { listOf(Delta(ctx.getString(R.string.volt_trip_delta_same), null)) }

    /** [TripComparison.minutesSaved] above 0: this card is faster than the shown route. */
    private fun time(ctx: Context, c: TripComparison): Delta? = when {
        !c.timeMatters -> null
        c.minutesSaved > 0 -> Delta(ctx.getString(R.string.volt_trip_delta_min_less, c.minutesSaved), true)
        else -> Delta(ctx.getString(R.string.volt_trip_delta_min_more, -c.minutesSaved), false)
    }

    private fun toll(ctx: Context, c: TripComparison): Delta? = when (c.toll) {
        TripComparison.TollChange.ADDS_TOLL -> Delta(ctx.getString(R.string.volt_trip_alt_toll), false)
        TripComparison.TollChange.AVOIDS_TOLL -> Delta(ctx.getString(R.string.volt_trip_alt_no_toll), true)
        else -> null
    }

    private fun cost(ctx: Context, c: TripComparison): Delta? {
        val eur = c.eurMore?.takeIf { abs(it) >= TripComparison.MEANINGFUL_EUR } ?: return null
        val res = if (eur > 0) R.string.volt_trip_delta_eur_more else R.string.volt_trip_delta_eur_less
        return Delta(ctx.getString(res, VoltRouteCost.euros(ctx, abs(eur))), eur < 0)
    }

    private fun charges(ctx: Context, c: TripComparison): Delta? {
        val stops = c.extraStops.takeIf { it != 0 } ?: return null
        val res = if (stops > 0) R.plurals.volt_trip_delta_stops_more else R.plurals.volt_trip_delta_stops_less
        return Delta(ctx.resources.getQuantityString(res, abs(stops), abs(stops)), stops < 0)
    }

    private fun distance(ctx: Context, o: TripOption, shown: TripOption): Delta? {
        val km = (o.distanceKm - shown.distanceKm).roundToInt()
        if (abs(km) < max(MIN_DELTA_KM, shown.distanceKm * MIN_DELTA_SHARE)) return null
        return Delta(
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

    private fun level(ctx: Context, o: TripOption, shown: TripOption): Delta? {
        val mine = o.arrivalSocPercent?.roundToInt()?.coerceAtLeast(0) ?: return null
        val theirs = shown.arrivalSocPercent?.roundToInt()?.coerceAtLeast(0) ?: return null
        val points = mine - theirs
        if (abs(points) < MIN_DELTA_SOC) return null
        val res = if (points > 0) R.plurals.volt_a451_soc_more else R.plurals.volt_a451_soc_less
        return Delta(ctx.resources.getQuantityString(res, abs(points), abs(points)), points > 0)
    }

    private const val SEP = " · "

    /** A figure and the unit after it. */
    private val FIGURE = Regex("(\\d) (min|€)")
    private const val NBSP = '\u00A0'

    /** Differences too small to choose a route by. */
    private const val MIN_DELTA_KM = 3.0
    private const val MIN_DELTA_SHARE = 0.1
    private const val MIN_DELTA_SOC = 5
    internal val TOLL_TAGS = setOf(TripSheet.Tag.FASTEST_NO_TOLL, TripSheet.Tag.NO_TOLL, TripSheet.Tag.TOLL)
}

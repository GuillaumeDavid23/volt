package fr.hexoria.volt.app.smart

import android.content.Context
import androidx.annotation.StringRes
import app.organicmaps.R
import fr.hexoria.volt.app.ui.VoltRouteCost
import fr.hexoria.volt.app.ui.VoltTripSheetView
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.smart.Headline
import fr.hexoria.volt.ev.smart.LiveRoute
import fr.hexoria.volt.ev.smart.LiveTopic
import fr.hexoria.volt.ev.smart.Proposal
import fr.hexoria.volt.ev.smart.Role
import fr.hexoria.volt.ev.smart.Saving
import fr.hexoria.volt.ev.smart.TripAdvice
import fr.hexoria.volt.ev.smart.TripStyle
import kotlin.math.abs

/** The words of the smart planner. No figure is worked out here. */
object VoltSmartText {
    /** What the card is for: its first role, the driver's own route said as such only when it is nothing else. */
    fun role(ctx: Context, roles: Set<Role>): String? = when {
        Role.RECOMMENDED in roles -> R.string.volt_smart_role_recommended
        Role.CHEAPEST in roles -> R.string.volt_smart_role_cheapest
        Role.FASTEST in roles -> R.string.volt_smart_role_fastest
        Role.TOLL_FREE in roles -> R.string.volt_smart_role_toll_free
        Role.CHOSEN in roles -> R.string.volt_smart_role_chosen
        else -> null
    }?.let(ctx::getString)

    /** The whole price of the trip, never a part of it passed off as the whole. */
    fun price(ctx: Context, money: Money, working: Boolean): String = when {
        money is Money.Known -> euros(ctx, money.eur, estimated(money))
        working -> ctx.getString(R.string.volt_smart_price_working)
        else -> ctx.getString(R.string.volt_smart_price_unknown)
    }

    private fun estimated(money: Money.Known) =
        money.provenance == Provenance.ESTIMATED || money.provenance == Provenance.SIMULATED

    fun euros(ctx: Context, eur: Double, estimated: Boolean): String {
        val text = VoltRouteCost.euros(ctx, eur)
        return if (estimated) ctx.getString(R.string.volt_smart_about, text) else text
    }

    private fun min(ctx: Context, minutes: Int) = VoltTripSheetView.duration(ctx, minutes * S_PER_MIN)

    @Suppress("CyclomaticComplexMethod")
    fun sentence(ctx: Context, h: Headline, priced: Boolean = true): String = when (h) {
        is Headline.SavesBoth ->
            ctx.getString(R.string.volt_smart_saves_both, min(ctx, h.minutes), euros(ctx, h.eur, h.estimated))

        is Headline.SavesMoney -> savesMoney(ctx, h)

        is Headline.SavesTime -> savesTime(ctx, h)

        is Headline.FewerStops ->
            ctx.resources.getQuantityString(R.plurals.volt_smart_fewer_stops, h.stops, h.stops)

        is Headline.ShorterWithoutToll -> ctx.getString(R.string.volt_smart_shorter_free, h.km)

        is Headline.AvoidsToll -> if (h.moreMinutes == 0) {
            ctx.getString(R.string.volt_smart_avoids_toll_same)
        } else {
            ctx.getString(R.string.volt_smart_avoids_toll, min(ctx, h.moreMinutes))
        }

        is Headline.FewerSmallRoads -> if (h.moreMinutes == 0) {
            ctx.getString(R.string.volt_smart_fewer_small_same, h.km)
        } else {
            ctx.getString(R.string.volt_smart_fewer_small, h.km, min(ctx, h.moreMinutes))
        }

        is Headline.CostsMore -> costsMore(ctx, h)

        Headline.Equivalent -> ctx.getString(R.string.volt_smart_equivalent)

        Headline.BestOfAll ->
            ctx.getString(if (priced) R.string.volt_smart_best else R.string.volt_smart_best_unpriced)

        Headline.OnlyRoute -> ctx.getString(R.string.volt_smart_only)
    }

    private fun savesMoney(ctx: Context, h: Headline.SavesMoney): String {
        val eur = euros(ctx, h.eur, h.estimated)
        val more = min(ctx, h.moreMinutes)
        return when {
            h.moreSmallRoadsKm > 0 && h.moreMinutes > 0 ->
                ctx.getString(R.string.volt_smart_saves_money_small, eur, more, h.moreSmallRoadsKm)

            h.moreMinutes == 0 -> ctx.getString(R.string.volt_smart_saves_money_same, eur)

            h.avoidsToll -> ctx.getString(R.string.volt_smart_saves_money_free, eur, more)

            else -> ctx.getString(R.string.volt_smart_saves_money, eur, more)
        }
    }

    private fun savesTime(ctx: Context, h: Headline.SavesTime): String {
        val more = h.moreEur
        return when {
            more == null -> ctx.getString(R.string.volt_smart_saves_time_unknown, min(ctx, h.minutes))

            more == 0.0 -> ctx.getString(R.string.volt_smart_saves_time_same, min(ctx, h.minutes))

            else ->
                ctx.getString(R.string.volt_smart_saves_time, min(ctx, h.minutes), euros(ctx, more, h.estimated))
        }
    }

    private fun costsMore(ctx: Context, h: Headline.CostsMore): String {
        val eur = h.moreEur?.takeIf { it > 0 }?.let { euros(ctx, it, h.estimated) }
        return when {
            eur == null -> ctx.getString(R.string.volt_smart_costs_more_time, min(ctx, h.moreMinutes))
            h.moreMinutes <= 0 -> ctx.getString(R.string.volt_smart_costs_more_money, eur)
            else -> ctx.getString(R.string.volt_smart_costs_more, min(ctx, h.moreMinutes), eur)
        }
    }

    /** What the sentence of [card] compares it with; null when it compares with nothing. */
    fun against(ctx: Context, advice: TripAdvice, card: Proposal): String? {
        val other = advice.cards.firstOrNull { it.id == card.against } ?: return null
        return when {
            Role.RECOMMENDED in other.roles -> R.string.volt_smart_vs_recommended
            Role.FASTEST in other.roles -> R.string.volt_smart_vs_fastest
            Role.CHEAPEST in other.roles -> R.string.volt_smart_vs_cheapest
            Role.TOLL_FREE in other.roles -> R.string.volt_smart_vs_toll_free
            else -> null
        }?.let(ctx::getString)
    }

    /** « Autre itinéraire : 12 min de moins », or the money when it is what changes. */
    fun otherRoute(ctx: Context, r: LiveRoute): String {
        val saving = r.saving
        val gain = if (r.topic == LiveTopic.CHEAPER_ROUTE && saving != null) {
            euros(ctx, saving.eur, saving.estimated)
        } else {
            min(ctx, (r.savedS / S_PER_MIN).toInt())
        }
        return ctx.getString(R.string.volt_route_other, gain)
    }

    /** Why now, and what is not known of the other route. */
    fun otherRouteDetail(ctx: Context, r: LiveRoute): String {
        val lost = min(ctx, (r.lostS / S_PER_MIN).toInt())
        val km = r.forkKm.toInt().coerceAtLeast(1)
        val saving = r.saving?.takeIf { r.topic == LiveTopic.FASTER_ROUTE && abs(it.eur) >= Saving.WORTH_TELLING_EUR }
        return listOfNotNull(
            ctx.getString(R.string.volt_route_other_why, lost, km),
            saving?.let {
                val text = if (it.eur > 0) R.string.volt_route_other_less else R.string.volt_route_other_more
                ctx.getString(text, euros(ctx, abs(it.eur), it.estimated)).replaceFirstChar(Char::uppercaseChar)
            },
            if (r.measured) null else ctx.getString(R.string.volt_route_other_unmeasured),
        ).joinToString(" ")
    }

    @StringRes
    fun name(style: TripStyle): Int = when (style) {
        TripStyle.FAST -> R.string.volt_smart_style_fast
        TripStyle.SMART -> R.string.volt_smart_style_smart
        TripStyle.ECONOMY -> R.string.volt_smart_style_economy
        TripStyle.COMFORT -> R.string.volt_smart_style_comfort
    }

    @StringRes
    fun text(style: TripStyle): Int = when (style) {
        TripStyle.FAST -> R.string.volt_smart_style_fast_text
        TripStyle.SMART -> R.string.volt_smart_style_smart_text
        TripStyle.ECONOMY -> R.string.volt_smart_style_economy_text
        TripStyle.COMFORT -> R.string.volt_smart_style_comfort_text
    }

    private const val S_PER_MIN = 60.0
}

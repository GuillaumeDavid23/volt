package fr.hexoria.volt.app.smart

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.TextView
import androidx.annotation.VisibleForTesting
import androidx.core.view.children
import androidx.core.view.isVisible
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.app.ui.VoltTripSheetView
import fr.hexoria.volt.ev.smart.Proposal
import fr.hexoria.volt.ev.smart.Role
import fr.hexoria.volt.ev.smart.TripAdvice
import fr.hexoria.volt.ev.trip.TripOption

/**
 * The proposed routes side by side in the folded sheet, the one of the map outlined, and one sentence that says why it
 * is worth taking. A tap, or a sideways swipe, shows another one on the map.
 */
object VoltSmartStrip {
    /** Replaced where a sheet is drawn without the engine. */
    @VisibleForTesting
    internal var toMap: (Array<String>) -> Unit = { Framework.nativeSetVoltRouteLabels(it) }

    /**
     * @param shown the variant on the map (or just asked for).
     * @param searching the router still looks for other routes: a single one says it instead of « the only one ».
     * @param pricing tolls are being worked out.
     */
    data class Input(
        val advice: TripAdvice?,
        val shown: Int?,
        val searching: Boolean = false,
        val pricing: Boolean = false,
    )

    fun bind(strip: View, input: Input, choose: (TripOption) -> Unit) {
        val advice = input.advice
        val card = advice?.cards?.let { cards -> cards.firstOrNull { it.id.variant == input.shown } ?: cards.first() }
        strip.isVisible = card != null
        nameOnMap(strip.context, advice)
        if (advice == null || card == null) return
        val ctx = strip.context
        val several = advice.cards.size > 1
        strip.findViewById<View>(R.id.volt_smart_scroll).isVisible = several
        bindCards(strip.findViewById(R.id.volt_smart_cards), advice, input, choose)
        strip.findViewById<TextView>(R.id.volt_smart_sentence).text = sentence(ctx, advice, card, input.searching)
        strip.findViewById<TextView>(R.id.volt_smart_against).apply {
            text = VoltSmartText.against(ctx, advice, card)
            isVisible = several && text.isNotEmpty()
        }
        val at = advice.cards.indexOf(card)
        (strip as VoltSwipeLayout).onSwipe = if (several) {
            { by -> advice.cards.getOrNull(at + by)?.let { choose(it.route.option) } }
        } else {
            null
        }
    }

    /** The letter and the time of each card on the balloon of its route; a route without a card keeps its time. */
    private fun nameOnMap(ctx: Context, advice: TripAdvice?) {
        val cards = advice?.cards.orEmpty().takeIf { it.size > 1 }.orEmpty()
        val labels = Array((cards.maxOfOrNull { it.id.variant } ?: -1) + 1) { "" }
        cards.forEachIndexed { i, card ->
            val time = VoltTripSheetView.duration(ctx, card.route.totalS)
            labels[card.id.variant] = ctx.getString(R.string.volt_smart_letter, letter(i), time)
        }
        toMap(labels)
    }

    private fun letter(at: Int) = ('A' + at).toString()

    private fun sentence(ctx: Context, advice: TripAdvice, card: Proposal, searching: Boolean) = when {
        advice.cards.size == 1 && searching -> ctx.getString(R.string.volt_smart_searching)
        !advice.limitsKept && Role.RECOMMENDED in card.roles -> ctx.getString(R.string.volt_smart_limits_broken)
        else -> VoltSmartText.sentence(ctx, card.headline, advice.costComplete)
    }

    private fun bindCards(row: ViewGroup, advice: TripAdvice, input: Input, choose: (TripOption) -> Unit) {
        val ctx = row.context
        val inflater = LayoutInflater.from(ctx)
        // The same views from one refresh to the next: the outline fades from a card to the other.
        while (row.childCount > advice.cards.size) row.removeViewAt(row.childCount - 1)
        while (row.childCount < advice.cards.size) inflater.inflate(R.layout.volt_smart_card, row)
        row.children.toList().zip(advice.cards).forEachIndexed { i, (view, card) ->
            val time = VoltTripSheetView.duration(ctx, card.route.totalS)
            val total = card.route.money.total
            val price = VoltSmartText.price(ctx, total, input.pricing)
            val letter = letter(i)
            val role = VoltSmartText.role(ctx, card.roles)
                ?.let { ctx.getString(R.string.volt_smart_letter, letter, it) } ?: letter
            view.findViewById<TextView>(R.id.volt_smart_card_role).text = role
            view.findViewById<TextView>(R.id.volt_smart_card_time).text = time
            view.findViewById<TextView>(R.id.volt_smart_card_price).text = price
            val shown = card.id.variant == input.shown
            if (shown && !view.isSelected) view.post { show(view) }
            view.isSelected = shown
            view.contentDescription = ctx.getString(R.string.volt_smart_card_description, role, time, price)
            view.setOnClickListener { if (!view.isSelected) choose(card.route.option) }
        }
    }

    /** Large letters: the strip scrolls, and the selected card is never out of sight. */
    private fun show(card: View) {
        val scroll = card.parent?.parent as? HorizontalScrollView ?: return
        scroll.smoothScrollTo((card.left - (scroll.width - card.width) / 2).coerceAtLeast(0), 0)
    }
}

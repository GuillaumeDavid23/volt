package fr.hexoria.volt.app.places

import android.content.res.ColorStateList
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.appcompat.widget.TooltipCompat
import androidx.core.content.ContextCompat
import androidx.core.view.children
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import app.organicmaps.R
import com.google.android.material.button.MaterialButton
import kotlin.math.ceil

/**
 * Fixed action bar of the place card (A3 hybrid): one navy CTA for the main routing action, compact icon actions
 * for the others. The upstream PlacePageButtons keeps choosing which actions apply; this only draws them.
 */
object VoltPlaceActionBar {
    @JvmStatic
    fun primary(container: ViewGroup, @DrawableRes icon: Int, title: CharSequence): View {
        val button = LayoutInflater.from(container.context)
            .inflate(R.layout.volt_place_cta, container, false) as MaterialButton
        button.text = title
        // A long label (Add stop, Replace stop…) takes the room of the icon rather than being cut.
        if (title.length <= SHORT_LABEL) button.setIconResource(voltIcon(icon))
        return button
    }

    @JvmStatic
    fun secondary(container: ViewGroup, @DrawableRes icon: Int, title: CharSequence, active: Boolean): View {
        val context = container.context
        val view = LayoutInflater.from(context).inflate(R.layout.volt_place_action, container, false)
        val color = ContextCompat.getColor(context, if (active) R.color.volt_brand else R.color.volt_on_surface)
        view.findViewById<ImageView>(R.id.icon).apply {
            setImageResource(voltIcon(icon))
            imageTintList = ColorStateList.valueOf(color)
        }
        view.findViewById<TextView>(R.id.title).apply {
            text = title
            setTextColor(color)
        }
        view.contentDescription = title
        return view
    }

    /**
     * One row when every word of every label fits in its place, the CTA giving room to the others if needed. Else the
     * CTA takes a full row, with the other actions under it: with their labels when those fit there, as 48dp+ icons
     * with the label as tooltip and content description otherwise. No word is ever cut (« Navigue/r » on a phone with
     * a larger display size). Call once all actions are added.
     */
    @JvmStatic
    fun arrange(container: LinearLayout) {
        val width = container.width.takeIf { it > 0 } ?: container.resources.displayMetrics.widthPixels
        arrange(container, width)
        // The bar of a landscape phone is narrower than the screen: known only once laid out.
        container.doOnLayout {
            if (it.width != width) it.post { arrange(container, it.width) }
        }
    }

    private fun arrange(container: LinearLayout, width: Int) {
        val actions = container.children.flatMap { child ->
            if (child is LinearLayout && child.id == R.id.volt_place_actions) child.children else sequenceOf(child)
        }.toList()
        val cta = actions.firstOrNull { it.id == R.id.volt_place_cta } as MaterialButton?
        val others = actions - setOfNotNull(cta)
        val room = width - container.paddingStart - container.paddingEnd
        val gap = container.resources.getDimensionPixelSize(R.dimen.volt_space_s)
        val large = container.resources.configuration.fontScale >= LARGE_FONT
        val weight = if (large) null else CTA_WEIGHTS.firstOrNull { rowFits(others, cta, it, room - 2 * gap) }
        (container.children + others).toList().forEach { (it.parent as? ViewGroup)?.removeView(it) }
        if (cta == null || weight != null) {
            oneRow(container, others, cta, weight ?: CTA_WEIGHTS.first(), gap)
        } else {
            twoRows(container, others, cta, room, gap)
        }
    }

    private fun oneRow(container: LinearLayout, others: List<View>, cta: MaterialButton?, ctaWeight: Float, gap: Int) {
        container.orientation = LinearLayout.HORIZONTAL
        showLabels(others, true)
        others.forEach { container.addView(it, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f)) }
        if (cta == null) return
        if (ctaWeight != CTA_WEIGHTS.first()) cta.icon = null
        container.addView(cta, ctaParams(0, gap).apply { weight = ctaWeight })
    }

    private fun twoRows(container: LinearLayout, others: List<View>, cta: MaterialButton, room: Int, gap: Int) {
        container.orientation = LinearLayout.VERTICAL
        container.addView(cta, ctaParams(MATCH_PARENT, gap))
        if (others.isEmpty()) return
        val labels = others.all { longestWord(label(it)) <= room / others.size }
        showLabels(others, labels)
        val row = LinearLayout(container.context).apply {
            id = R.id.volt_place_actions
            orientation = LinearLayout.HORIZONTAL
        }
        // Labels may take two lines; icons alone keep a touch target.
        val height = if (labels) MATCH_PARENT else row.resources.getDimensionPixelSize(R.dimen.volt_button_height)
        others.forEach { row.addView(it, LinearLayout.LayoutParams(0, height, 1f)) }
        container.addView(
            row,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = if (labels) gap else 0 },
        )
    }

    private fun ctaParams(width: Int, gap: Int) = LinearLayout.LayoutParams(width, WRAP_CONTENT).apply {
        gravity = Gravity.CENTER_VERTICAL
        marginStart = gap
        marginEnd = gap
    }

    private fun rowFits(others: List<View>, cta: MaterialButton?, weight: Float, room: Int): Boolean {
        val unit = room / (others.size + weight)
        if (others.any { longestWord(label(it)) > unit }) return false
        if (cta == null) return true
        // The lighter CTA drops its icon.
        val icon = if (cta.icon == null || weight != CTA_WEIGHTS.first()) 0 else cta.iconSize + cta.iconPadding
        return longestWord(cta) + icon + cta.paddingStart + cta.paddingEnd <= unit * weight
    }

    private fun label(action: View): TextView = action.findViewById(R.id.title)

    private fun longestWord(text: TextView): Int =
        text.text.split(' ').maxOf { ceil(text.paint.measureText(it)).toInt() } + 1

    private fun showLabels(actions: List<View>, shown: Boolean) = actions.forEach {
        label(it).isVisible = shown
        TooltipCompat.setTooltipText(it, if (shown) null else label(it).text)
    }

    private const val LARGE_FONT = 1.3f

    /** Share of the CTA beside actions of 1 each: with its icon, then without. */
    private val CTA_WEIGHTS = listOf(2f, 1.4f)

    /** The A3 outline icon of an upstream action icon, when there is one. */
    @JvmStatic
    @DrawableRes
    fun voltIcon(@DrawableRes icon: Int): Int = when (icon) {
        R.drawable.ic_route_to -> R.drawable.ic_volt_arrow
        R.drawable.ic_route_from -> R.drawable.ic_volt_pin
        R.drawable.ic_route_via -> R.drawable.ic_volt_route
        R.drawable.ic_bookmarks_off, R.drawable.ic_bookmarks_on -> R.drawable.ic_volt_star
        else -> icon
    }

    private const val SHORT_LABEL = 12

    /** Secondary actions first, the CTA last: on the right, under the thumb, as in the A3 mockups. */
    @JvmStatic
    fun <T> displayOrder(items: List<T>, isPrimary: (T) -> Boolean): List<T> =
        items.filterNot(isPrimary) + items.filter(isPrimary)
}

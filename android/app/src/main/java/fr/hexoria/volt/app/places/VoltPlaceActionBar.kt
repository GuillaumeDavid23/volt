package fr.hexoria.volt.app.places

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.appcompat.widget.TooltipCompat
import androidx.core.content.ContextCompat
import app.organicmaps.R
import com.google.android.material.button.MaterialButton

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
     * Large fonts (130 % and more): the CTA takes a full row and the other actions become 48dp+ icons with their
     * label as tooltip and content description, so no label is cut. Call once all actions are added.
     */
    @JvmStatic
    fun arrange(container: LinearLayout) {
        if (container.resources.configuration.fontScale < LARGE_FONT) {
            narrow(container)
            return
        }
        val cta = (0 until container.childCount).map(container::getChildAt).firstOrNull { it.id == R.id.volt_place_cta }
        val others = (0 until container.childCount).map(container::getChildAt).filter { it !== cta }
        container.removeAllViews()
        container.orientation = LinearLayout.VERTICAL
        cta?.let {
            container.addView(
                it,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply {
                        marginStart = it.marginStartPx()
                        marginEnd = marginStart
                    },
            )
        }
        if (others.isEmpty()) return
        val row = LinearLayout(container.context).apply { orientation = LinearLayout.HORIZONTAL }
        others.forEach { action ->
            action.findViewById<TextView>(R.id.title)?.let { label ->
                label.visibility = View.GONE
                TooltipCompat.setTooltipText(action, label.text)
            }
            row.addView(action, LinearLayout.LayoutParams(0, iconRow(action), 1f))
        }
        container.addView(row)
    }

    /** Below 360dp the CTA gives room to the labels beside it ("Sauvegarder" stays on one line) and drops its icon. */
    private fun narrow(container: LinearLayout) {
        if (container.resources.configuration.screenWidthDp >= NARROW_DP) return
        val cta = container.findViewById<MaterialButton>(R.id.volt_place_cta) ?: return
        (cta.layoutParams as? LinearLayout.LayoutParams)?.weight = NARROW_CTA_WEIGHT
        cta.icon = null
    }

    private fun View.marginStartPx(): Int = resources.getDimensionPixelSize(R.dimen.volt_space_s)

    private fun iconRow(view: View): Int = view.resources.getDimensionPixelSize(R.dimen.volt_button_height)

    private const val LARGE_FONT = 1.3f
    private const val NARROW_DP = 360
    private const val NARROW_CTA_WEIGHT = 1.4f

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

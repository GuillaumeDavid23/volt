package fr.hexoria.volt.app.smart

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.children
import app.organicmaps.R
import kotlin.math.ceil

/**
 * The cards of [VoltSmartStrip]: they share the width of the sheet, and go beyond it (the strip then scrolls) only when
 * a word written in large letters would break in their share.
 */
class VoltSmartCards(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val gaps = resources.getDimensionPixelSize(R.dimen.volt_space_s) * (childCount - 1).coerceAtLeast(0)
        val needed = childCount * (children.maxOfOrNull(::longestWord) ?: 0) + gaps
        val width = maxOf(MeasureSpec.getSize(widthMeasureSpec), needed)
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec)
    }

    private fun longestWord(card: View): Int {
        val role = card.findViewById<TextView>(R.id.volt_smart_card_role)
        val word = role.text.split(' ').maxOf { role.paint.measureText(it) }
        return ceil(word).toInt() + card.paddingStart + card.paddingEnd
    }
}

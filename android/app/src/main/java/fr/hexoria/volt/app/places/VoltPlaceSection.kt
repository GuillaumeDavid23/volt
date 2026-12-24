package fr.hexoria.volt.app.places

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout

/**
 * Titled section of the place card second level ("Information", "More"). The first child is the title;
 * it is shown only when the rows below take some height, so an empty section leaves no orphan title.
 * Upstream code keeps toggling its own rows: the section only follows their measured height.
 */
class VoltPlaceSection @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    LinearLayout(context, attrs) {

    init {
        orientation = VERTICAL
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val title = getChildAt(0) ?: return
        val titleHeight = if (title.visibility == View.GONE) 0 else title.measuredHeight
        val content = measuredHeight - paddingTop - paddingBottom - titleHeight
        val show = showTitle(content)
        if (show != (title.visibility != View.GONE)) {
            title.visibility = if (show) View.VISIBLE else View.GONE
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    companion object {
        internal fun showTitle(contentHeightPx: Int) = contentHeightPx > 0
    }
}

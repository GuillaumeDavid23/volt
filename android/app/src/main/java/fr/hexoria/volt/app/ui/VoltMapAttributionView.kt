package fr.hexoria.volt.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Rect
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.appcompat.widget.AppCompatTextView
import app.organicmaps.MwmActivity
import app.organicmaps.R
import fr.hexoria.volt.app.VoltMapArea
import fr.hexoria.volt.app.VoltMapCovers

/**
 * Map data attribution kept on the map (ODbL): "© OpenStreetMap · Organic Maps".
 * One tap opens About, where the full attribution and its links live.
 *
 * Alpha 4.5.1: with app:voltFitOneLine (guidance), the text shrinks to stay on one line between the map buttons
 * instead of wrapping into a block that reached the buttons on a 320 dp phone or at 200 % font; it never goes below
 * volt_a451_attribution_min_text: past that it says « © OpenStreetMap » alone (the full credit stays in About and
 * in the spoken description). It follows the font size up to 130 %, as a discreet legal mention.
 */
class VoltMapAttributionView
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null) :
    AppCompatTextView(context, attrs) {
    private val fitOneLine: Boolean
    private val baseSizePx: Float = textSize.let { size ->
        val scale = resources.configuration.fontScale
        if (scale > MAX_FONT_SCALE) size / scale * MAX_FONT_SCALE else size
    }
    private val full: CharSequence = context.getString(R.string.volt_fincarto_map_attribution)
    private val short: CharSequence = context.getString(R.string.volt_a451_map_attribution_short)
    private val minSizePx: Float = resources.getDimension(R.dimen.volt_a451_attribution_min_text)
    private var dialog: View? = null

    init {
        val array = context.obtainStyledAttributes(attrs, R.styleable.VoltMapAttributionView)
        fitOneLine = array.getBoolean(R.styleable.VoltMapAttributionView_voltFitOneLine, false)
        array.recycle()
        setText(R.string.volt_fincarto_map_attribution)
        contentDescription = context.getString(R.string.volt_fincarto_map_attribution_description)
        setOnClickListener { context.startActivity(Intent(context, VoltAboutActivity::class.java)) }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (fitOneLine && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            val room = MeasureSpec.getSize(widthMeasureSpec) - totalPaddingLeft - totalPaddingRight
            val current = textSize
            val (label, size) = fit(full, room) ?: fit(short, room) ?: (short to minSizePx)
            paint.textSize = current
            if (text.toString() != label.toString()) text = label
            if (size != current) setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** The engine's scale stays above this text wherever the panels move it ([VoltMapArea.rulerOffset]). */
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (changed) post { (activity() as? MwmActivity)?.updateBottomWidgetsOffset() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Only the real map screen has an engine.
        if (activity() is MwmActivity) VoltMapCovers.attach(this)
    }

    override fun onDetachedFromWindow() {
        VoltMapCovers.detach(this)
        super.onDetachedFromWindow()
    }

    /** Whole above [sheet], which another window shows over the map, or back in place with null. */
    fun keepAbove(sheet: View?) {
        dialog = sheet
        settle()
    }

    /**
     * Whole above or beside the panel that covers its place: the panels slide over the map and its buttons. Called
     * before each drawing of the map screen.
     */
    fun settle() {
        val place = onScreen(this).apply { offset(-translationX.toInt(), -translationY.toInt()) }
        val panels = PANELS.mapNotNull(::boxOf) + listOfNotNull(dialog?.let(::onScreen))
        val panel = panels.filter { Rect.intersects(it, place) }.minByOrNull { it.top }
        val (x, y) = panel?.let { shift(place, it) } ?: (0 to 0)
        if (translationX != x.toFloat()) translationX = x.toFloat()
        if (translationY != y.toFloat()) translationY = y.toFloat()
    }

    private fun shift(place: Rect, panel: Rect): Pair<Int, Int> {
        // A side panel, in landscape.
        val beside = panel.right - place.left
        val end = boxOf(R.id.map_buttons_inner_right)?.left ?: onScreen(rootView).right
        if (place.right + beside <= end) return beside to 0
        val up = panel.top - place.bottom
        // A panel that goes up to the clock leaves no map to credit.
        val top = boxOf(R.id.volt_status_scrim)?.bottom ?: onScreen(rootView).top
        if (place.top + up < top) return 0 to 0
        val moved = Rect(place).apply { offset(0, up) }
        val layers = boxOf(R.id.layers_button)?.takeIf { Rect.intersects(it, moved) } ?: return 0 to up
        return layers.right - place.left to up
    }

    private fun boxOf(id: Int): Rect? = rootView.findViewById<View>(id)?.takeIf { it.isShown }?.let(::onScreen)

    private fun onScreen(view: View): Rect {
        val xy = IntArray(2)
        view.getLocationOnScreen(xy)
        return Rect(xy[0], xy[1], xy[0] + view.width, xy[1] + view.height)
    }

    private fun activity(): Context? =
        generateSequence(context) { (it as? ContextWrapper)?.baseContext }.firstOrNull { it is Activity }

    /** Narrowest width the attribution can take on one line: the short label at the smallest size. */
    fun minFitWidth(): Int {
        val current = paint.textSize
        paint.textSize = minSizePx
        val width = paint.measureText(short, 0, short.length)
        paint.textSize = current
        return kotlin.math.ceil(width).toInt() + totalPaddingLeft + totalPaddingRight
    }

    /** The size at which [label] holds on one line in [room], or null below the smallest size. */
    private fun fit(label: CharSequence, room: Int): Pair<CharSequence, Float>? {
        paint.textSize = baseSizePx
        val width = paint.measureText(label, 0, label.length)
        if (width <= room) return label to baseSizePx
        // A hair below the exact ratio: the measured width is rounded up when laid out.
        val size = baseSizePx * room / width * FIT_MARGIN
        return if (size >= minSizePx) label to size else null
    }

    private companion object {
        const val FIT_MARGIN = 0.98f
        const val MAX_FONT_SCALE = 1.3f

        /** The panels of the map screen that slide over the map buttons. */
        val PANELS = listOf(R.id.routing_sheet_frame, R.id.placepage, R.id.search_page_container)
    }
}

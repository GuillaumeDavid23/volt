package fr.hexoria.volt.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import app.organicmaps.R
import fr.hexoria.volt.ev.ui.EnergyStrip

/**
 * Draws an [EnergyStrip]: one rounded track, a ring at departure, a charge hexagon per stop and the arrival flag.
 * The driven part ([EnergyStrip.progress]) is greyed and marked. Values and names are written by the host layout
 * under or beside the strip, so this view only draws and stays the same in preparation, timeline and guidance.
 */
class VoltEnergyStripView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    View(context, attrs) {
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.volt_energy_fill)
    }
    private val donePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.volt_energy_done)
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ContextCompat.getColor(context, R.color.volt_energy_fill)
    }
    private val ringFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.volt_surface)
    }
    private val carPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ContextCompat.getColor(context, R.color.volt_on_surface)
    }
    private val hex: Drawable = requireNotNull(ContextCompat.getDrawable(context, R.drawable.ic_volt_hex_charge))
    private val flag: Drawable = requireNotNull(ContextCompat.getDrawable(context, R.drawable.ic_volt_flag_tile))
    private val node = resources.getDimension(R.dimen.volt_energy_node)
    private val track = resources.getDimension(R.dimen.volt_energy_track)
    private val rect = RectF()

    var strip: EnergyStrip? = null
        set(value) {
            field = value
            visibility = if (value == null) GONE else VISIBLE
            contentDescription = value?.let {
                resources.getQuantityString(R.plurals.volt_energy_strip_description, it.chargeCount, it.chargeCount)
            }
            invalidate()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = resources.getDimensionPixelSize(R.dimen.volt_energy_strip_height)
        setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, widthMeasureSpec), resolveSize(h, heightMeasureSpec))
    }

    /** X of a strip position, so host layouts can align labels with the nodes. */
    fun xOf(fraction: Double): Float {
        val start = paddingStart + node / 2
        val end = width - paddingEnd - node / 2
        val f = if (layoutDirection == LAYOUT_DIRECTION_RTL) 1 - fraction else fraction
        return (start + (end - start) * f).toFloat()
    }

    override fun onDraw(canvas: Canvas) {
        val s = strip ?: return
        val cy = height / 2f
        rect.set(xOf(0.0), cy - track / 2, xOf(1.0), cy + track / 2)
        canvas.drawRoundRect(rect, track / 2, track / 2, trackPaint)
        s.progress?.let { p ->
            rect.set(xOf(0.0), cy - track / 2, xOf(p), cy + track / 2)
            canvas.drawRoundRect(rect, track / 2, track / 2, donePaint)
        }
        for (n in s.nodes) {
            val x = xOf(n.fraction)
            when (n.kind) {
                EnergyStrip.Kind.START -> {
                    val r = node * 0.33f
                    ringPaint.strokeWidth = r * 0.45f
                    canvas.drawCircle(x, cy, r, ringFill)
                    canvas.drawCircle(x, cy, r, ringPaint)
                }

                EnergyStrip.Kind.CHARGE -> drawCentered(canvas, hex, x, cy)

                EnergyStrip.Kind.END -> drawCentered(canvas, flag, x, cy)
            }
        }
        s.progress?.let { p ->
            val r = node * 0.3f
            carPaint.strokeWidth = r * 0.4f
            canvas.drawCircle(xOf(p), cy, r, ringFill)
            canvas.drawCircle(xOf(p), cy, r, carPaint)
        }
    }

    private fun drawCentered(canvas: Canvas, d: Drawable, x: Float, cy: Float) {
        val w = node
        val h = node * d.intrinsicHeight / d.intrinsicWidth.coerceAtLeast(1)
        d.setBounds((x - w / 2).toInt(), (cy - h / 2).toInt(), (x + w / 2).toInt(), (cy + h / 2).toInt())
        d.draw(canvas)
    }
}

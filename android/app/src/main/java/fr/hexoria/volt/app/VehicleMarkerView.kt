package fr.hexoria.volt.app

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.AnimationUtils
import androidx.core.content.ContextCompat
import app.organicmaps.R
import fr.hexoria.volt.ev.ui.MarkerStyle
import fr.hexoria.volt.ev.ui.VehicleAppearance

/**
 * Live preview of the position marker. With [showMap] it draws a small night map with a route,
 * like the navigation screen; otherwise only the marker (color tiles).
 */
@Suppress("MagicNumber")
class VehicleMarkerView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    View(context, attrs) {
    var showMap = false
        set(value) {
            field = value
            invalidate()
        }

    private val painter = VehicleMarkerPainter()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private var appearance = VehicleAppearance.DEFAULT
    private var bodyColor = appearance.color.argb
    private var haloAlpha = 1f
    private var animator: ValueAnimator? = null
    private val density = resources.displayMetrics.density

    fun setAppearance(value: VehicleAppearance, animate: Boolean) {
        val old = appearance
        appearance = value
        animator?.cancel()
        if (!animate || !isLaidOut) {
            bodyColor = value.color.argb
            haloAlpha = if (value.halo) 1f else 0f
            invalidate()
            return
        }
        val fromColor = bodyColor
        val fromHalo = haloAlpha
        val toHalo = if (value.halo) 1f else 0f
        val evaluator = ArgbEvaluator()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration =
                if (old.style == value.style) resources.getInteger(R.integer.volt_p2sweep_anim_medium).toLong() else 0
            interpolator = AnimationUtils.loadInterpolator(context, android.R.interpolator.fast_out_slow_in)
            addUpdateListener {
                val t = it.animatedFraction
                bodyColor = evaluator.evaluate(t, fromColor, value.color.argb) as Int
                haloAlpha = fromHalo + (toHalo - fromHalo) * t
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (showMap) drawMap(canvas, w, h)
        val length = if (showMap) 64 * density else h * 0.78f
        val halo = scaleAlpha(appearance.color.haloArgb, haloAlpha)
        val keyline = if (showMap ||
            isNightMode()
        ) {
            VehicleMarkerPainter.KEYLINE_NIGHT
        } else {
            VehicleMarkerPainter.KEYLINE_DAY
        }
        val look = VehicleMarkerPainter.Look(appearance.style, bodyColor, halo, keyline)
        painter.draw(canvas, w / 2, h / 2, length, look)
    }

    private fun isNightMode(): Boolean {
        val mode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }

    private fun drawMap(canvas: Canvas, w: Float, h: Float) {
        val radius = resources.getDimension(R.dimen.volt_radius_m)
        rect.set(0f, 0f, w, h)
        path.reset()
        path.addRoundRect(rect, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(path)
        canvas.drawColor(color(R.color.volt_preview_map))

        // Land patches and side roads.
        paint.style = Paint.Style.FILL
        paint.color = color(R.color.volt_preview_land)
        rect.set(-w * 0.1f, h * 0.05f, w * 0.38f, h * 0.55f)
        canvas.drawRoundRect(rect, 24 * density, 24 * density, paint)
        rect.set(w * 0.62f, h * 0.45f, w * 1.1f, h * 1.1f)
        canvas.drawRoundRect(rect, 24 * density, 24 * density, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 3 * density
        paint.color = color(R.color.volt_preview_road)
        canvas.drawLine(-10f, h * 0.78f, w * 0.45f, h * 0.62f, paint)
        canvas.drawLine(w * 0.55f, h * 0.3f, w + 10f, h * 0.18f, paint)
        canvas.drawLine(w * 0.78f, h * 0.2f, w * 0.68f, h + 10f, paint)

        // Route with a soft glow, passing under the vehicle.
        path.reset()
        path.moveTo(w * 0.47f, -10f)
        path.cubicTo(w * 0.47f, h * 0.25f, w * 0.53f, h * 0.3f, w * 0.5f, h * 0.5f)
        path.cubicTo(w * 0.48f, h * 0.7f, w * 0.5f, h * 0.85f, w * 0.5f, h + 10f)
        val route = color(R.color.volt_preview_route)
        paint.color = VehicleMarkerPainter.shade(route, 1f) and 0x40FFFFFF
        paint.strokeWidth = 18 * density
        canvas.drawPath(path, paint)
        paint.color = route
        paint.strokeWidth = 8 * density
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        canvas.restore()
    }

    private fun color(id: Int) = ContextCompat.getColor(context, id)

    private fun scaleAlpha(argb: Int, k: Float): Int {
        if (argb == 0 || k <= 0f) return 0
        val a = ((argb ushr 24) * k).toInt().coerceIn(0, 255)
        return (a shl 24) or (argb and 0xFFFFFF)
    }
}

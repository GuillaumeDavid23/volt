package fr.hexoria.volt.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import app.organicmaps.R

/**
 * Battery gauge of the charging stop (Alpha 4.5.1): a battery outline filled to the current level, the part still to
 * charge up to the target lightly tinted, and a marker on the target. An estimated level is hatched, so it never
 * reads as a measure; an unknown level leaves the battery empty with only the target marker. The screen sets the
 * content description (level, target, measured or estimated).
 */
class VoltChargeGauge @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    View(context, attrs) {
    private val density = resources.displayMetrics.density
    private val energy = ContextCompat.getColor(context, R.color.volt_energy)
    private val track = ContextCompat.getColor(context, R.color.volt_track_off)
    private val ink = ContextCompat.getColor(context, R.color.volt_on_surface)
    private val surface = ContextCompat.getColor(context, R.color.volt_surface)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hatch = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(surface, HATCH_ALPHA)
        strokeWidth = HATCH_WIDTH_DP * density
    }
    private val marker = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val body = RectF()
    private val clip = Path()

    private var level: Int? = null
    private var target: Int = 0
    private var estimate = false

    /** [level] in % (null when unknown), [target] in %, [estimate] true unless measured or typed. */
    fun show(level: Int?, target: Int, estimate: Boolean) {
        this.level = level?.coerceIn(0, MAX)
        this.target = target.coerceIn(0, MAX)
        this.estimate = estimate
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = ((BODY_DP + 2 * OVERHANG_DP) * density).toInt()
        setMeasuredDimension(
            getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
            resolveSize(height, heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        val overhang = OVERHANG_DP * density
        val capWidth = CAP_DP * density
        val radius = RADIUS_DP * density
        body.set(
            paddingLeft.toFloat(),
            overhang,
            width - paddingRight - capWidth - CAP_GAP_DP * density,
            height - overhang,
        )
        // Terminal of the battery.
        fill.color = track
        val capHeight = body.height() * CAP_SHARE
        canvas.drawRoundRect(
            body.right + CAP_GAP_DP * density,
            body.centerY() - capHeight / 2,
            body.right + CAP_GAP_DP * density + capWidth,
            body.centerY() + capHeight / 2,
            capWidth / 2,
            capWidth / 2,
            fill,
        )
        canvas.drawRoundRect(body, radius, radius, fill)

        canvas.save()
        clip.reset()
        clip.addRoundRect(body, radius, radius, Path.Direction.CW)
        canvas.clipPath(clip)
        val levelX = level?.let { x(it) }
        val targetX = x(target)
        // Still to charge: from the level to the target (nothing drawn while the level is unknown).
        if (levelX != null && targetX > levelX) {
            fill.color = ColorUtils.setAlphaComponent(energy, TO_CHARGE_ALPHA)
            canvas.drawRect(levelX, body.top, targetX, body.bottom, fill)
        }
        if (levelX != null && levelX > body.left) {
            fill.color = energy
            canvas.drawRect(body.left, body.top, levelX, body.bottom, fill)
            if (estimate) {
                val step = HATCH_STEP_DP * density
                var x = body.left - body.height()
                while (x < levelX) {
                    canvas.drawLine(x, body.bottom, x + body.height(), body.top, hatch)
                    x += step
                }
            }
        }
        canvas.restore()

        // Target marker, outlined so it reads over the fill and over the track, day and night.
        marker.color = surface
        marker.strokeWidth = (MARKER_DP + 2 * MARKER_OUTLINE_DP) * density
        canvas.drawLine(targetX, overhang / 2, targetX, height - overhang / 2, marker)
        marker.color = ink
        marker.strokeWidth = MARKER_DP * density
        canvas.drawLine(targetX, overhang / 2, targetX, height - overhang / 2, marker)
    }

    private fun x(percent: Int): Float = body.left + body.width() * percent / MAX

    private companion object {
        const val MAX = 100
        const val BODY_DP = 40f
        const val OVERHANG_DP = 8f
        const val RADIUS_DP = 10f
        const val CAP_DP = 6f
        const val CAP_GAP_DP = 3f
        const val CAP_SHARE = 0.4f
        const val MARKER_DP = 3f
        const val MARKER_OUTLINE_DP = 1.5f
        const val HATCH_STEP_DP = 9f
        const val HATCH_WIDTH_DP = 3f
        const val HATCH_ALPHA = 0x66
        const val TO_CHARGE_ALPHA = 0x40
    }
}

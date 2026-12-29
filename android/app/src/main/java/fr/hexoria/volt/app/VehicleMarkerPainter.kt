package fr.hexoria.volt.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import fr.hexoria.volt.ev.ui.MarkerStyle

/**
 * Draws the position marker for Settings previews. Proportions follow the engine mesh
 * (tools/volt/vehicle_marker.py), so the preview matches what the map shows.
 */
@Suppress("MagicNumber")
class VehicleMarkerPainter {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    /**
     * What to draw: [haloArgb] 0 means no halo. [keylineArgb] is the thin contour the map engine draws around the
     * marker ([KEYLINE_DAY] or [KEYLINE_NIGHT], matching the background).
     */
    data class Look(val style: MarkerStyle, val color: Int, val haloArgb: Int, val keylineArgb: Int)

    /** Draws [look] centered on ([cx], [cy]), [length] pixels long, front pointing up. */
    fun draw(canvas: Canvas, cx: Float, cy: Float, length: Float, look: Look) {
        if (look.haloArgb != 0) drawHalo(canvas, cx, cy, length, look.haloArgb)
        drawShadow(canvas, cx, cy, length)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(length, length)
        if (look.style == MarkerStyle.CAR) {
            drawCarKeyline(canvas, look.keylineArgb)
            drawCar(canvas, look.color)
        } else {
            drawArrow(canvas, look.color, look.keylineArgb)
        }
        canvas.restore()
        paint.shader = null
    }

    private fun drawHalo(canvas: Canvas, cx: Float, cy: Float, length: Float, haloArgb: Int) {
        val r = length * 0.5f
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx,
            cy,
            r,
            intArrayOf(haloArgb, haloArgb, Color.TRANSPARENT),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = null
    }

    private fun drawShadow(canvas: Canvas, cx: Float, cy: Float, length: Float) {
        canvas.save()
        canvas.translate(cx, cy + length * 0.03f)
        canvas.scale(0.5f, 1f)
        val r = length * 0.58f
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            0f,
            0f,
            r,
            intArrayOf(0x66000000, 0x33000000, Color.TRANSPARENT),
            floatArrayOf(0f, 0.7f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(0f, 0f, r, paint)
        canvas.restore()
        paint.shader = null
    }

    private fun drawCarKeyline(canvas: Canvas, keyline: Int) {
        val w = CAR_WIDTH
        rect.set(-w / 2, -0.5f, w / 2, 0.5f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = KEYLINE_WIDTH
        paint.color = keyline
        canvas.drawRoundRect(rect, w * 0.46f, 0.15f, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawCar(canvas: Canvas, color: Int) {
        val w = CAR_WIDTH
        val edge = shade(color, 0.72f)
        // Body with rounded corners, darker towards the sides for depth.
        rect.set(-w / 2, -0.5f, w / 2, 0.5f)
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            -w / 2,
            0f,
            w / 2,
            0f,
            intArrayOf(edge, color, shade(color, 1.08f), color, edge),
            floatArrayOf(0f, 0.22f, 0.5f, 0.78f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(rect, w * 0.40f, 0.12f, paint)
        paint.shader = null

        // Mirrors, windshield, sunroof, hatch window and side windows (same layout as car_*.png).
        paint.color = edge
        rect.set(-0.235f, -0.135f, -0.18f, -0.105f)
        canvas.drawOval(rect, paint)
        rect.set(0.18f, -0.135f, 0.235f, -0.105f)
        canvas.drawOval(rect, paint)
        paint.color = GLASS
        trapezoid(canvas, -0.23f, 0.155f, -0.075f, 0.123f)
        rect.set(-0.09f, 0.05f, 0.09f, 0.15f)
        canvas.drawRoundRect(rect, 0.02f, 0.02f, paint)
        trapezoid(canvas, 0.328f, 0.118f, 0.42f, 0.097f)
        rect.set(-0.164f, -0.2f, -0.134f, 0.34f)
        canvas.drawRoundRect(rect, 0.012f, 0.012f, paint)
        rect.set(0.134f, -0.2f, 0.164f, 0.34f)
        canvas.drawRoundRect(rect, 0.012f, 0.012f, paint)

        // White LED headlights joined by a light bar, red light bar across the tail.
        paint.color = Color.WHITE
        rect.set(-0.185f, -0.475f, -0.09f, -0.445f)
        canvas.drawRoundRect(rect, 0.01f, 0.01f, paint)
        rect.set(0.09f, -0.475f, 0.185f, -0.445f)
        canvas.drawRoundRect(rect, 0.01f, 0.01f, paint)
        paint.color = LED_SOFT
        rect.set(-0.09f, -0.465f, 0.09f, -0.457f)
        canvas.drawRect(rect, paint)
        paint.color = TAIL_LIGHT
        rect.set(-0.19f, 0.468f, 0.19f, 0.487f)
        canvas.drawRoundRect(rect, 0.009f, 0.009f, paint)
    }

    private fun trapezoid(canvas: Canvas, y0: Float, halfW0: Float, y1: Float, halfW1: Float) {
        path.reset()
        path.moveTo(-halfW0, y0)
        path.lineTo(halfW0, y0)
        path.lineTo(halfW1, y1)
        path.lineTo(-halfW1, y1)
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun drawArrow(canvas: Canvas, color: Int, keyline: Int) {
        // Two facets, like the 3D arrow lit from the left.
        paint.style = Paint.Style.FILL
        path.reset()
        path.moveTo(0f, -0.5f)
        path.lineTo(0f, 0.17f)
        path.lineTo(-0.36f, 0.33f)
        path.close()
        paint.color = shade(color, 1.12f)
        canvas.drawPath(path, paint)
        path.reset()
        path.moveTo(0f, -0.5f)
        path.lineTo(0.36f, 0.33f)
        path.lineTo(0f, 0.17f)
        path.close()
        paint.color = shade(color, 0.78f)
        canvas.drawPath(path, paint)
        path.reset()
        path.moveTo(0f, -0.5f)
        path.lineTo(0.36f, 0.33f)
        path.lineTo(0f, 0.17f)
        path.lineTo(-0.36f, 0.33f)
        path.close()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = KEYLINE_WIDTH
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = keyline
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
    }

    companion object {
        /** Width / length ratio of the mesh (1.32 / 3.15). */
        const val CAR_WIDTH = 0.42f
        private const val KEYLINE_WIDTH = 0.03f

        /** Same contour colors as the map engine (libs/drape_frontend/arrow3d.cpp). */
        const val KEYLINE_DAY = 0xBE141C28.toInt()
        const val KEYLINE_NIGHT = 0xC8E8F0FA.toInt()
        private const val GLASS = 0xFF121720.toInt()
        private const val LED_SOFT = 0xFFDBEAFF.toInt()
        private const val TAIL_LIGHT = 0xFFDB0F1F.toInt()

        fun shade(color: Int, k: Float): Int = Color.argb(
            Color.alpha(color),
            (Color.red(color) * k).toInt().coerceIn(0, 255),
            (Color.green(color) * k).toInt().coerceIn(0, 255),
            (Color.blue(color) * k).toInt().coerceIn(0, 255),
        )

        fun blend(from: Int, to: Int, t: Float): Int = Color.argb(
            255,
            (Color.red(from) + (Color.red(to) - Color.red(from)) * t).toInt(),
            (Color.green(from) + (Color.green(to) - Color.green(from)) * t).toInt(),
            (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t).toInt(),
        )
    }
}

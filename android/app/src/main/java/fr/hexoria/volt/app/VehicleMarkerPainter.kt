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
        val r = length * 0.62f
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
        val edge = shade(color, 0.7f)
        // Body with rounded nose and tail, darker towards the sides for depth.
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
        canvas.drawRoundRect(rect, w * 0.46f, 0.15f, paint)
        paint.shader = null

        // Panel line keeps the silhouette crisp on any background.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.012f
        paint.color = shade(color, 0.55f)
        canvas.drawRoundRect(rect, w * 0.46f, 0.15f, paint)
        paint.style = Paint.Style.FILL

        // Windshield, rear window, side windows.
        paint.color = GLASS
        trapezoid(canvas, -0.235f, 0.168f, -0.085f, 0.122f)
        trapezoid(canvas, 0.21f, 0.126f, 0.32f, 0.147f)
        rect.set(-0.168f, -0.11f, -0.139f, 0.25f)
        canvas.drawRoundRect(rect, 0.01f, 0.01f, paint)
        rect.set(0.139f, -0.11f, 0.168f, 0.25f)
        canvas.drawRoundRect(rect, 0.01f, 0.01f, paint)

        // Lights.
        paint.color = blend(color, Color.WHITE, 0.75f)
        rect.set(-0.18f, -0.475f, -0.06f, -0.45f)
        canvas.drawRoundRect(rect, 0.012f, 0.012f, paint)
        rect.set(0.06f, -0.475f, 0.18f, -0.45f)
        canvas.drawRoundRect(rect, 0.012f, 0.012f, paint)
        paint.color = TAIL_LIGHT
        rect.set(-0.18f, 0.452f, 0.18f, 0.474f)
        canvas.drawRoundRect(rect, 0.011f, 0.011f, paint)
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
        private const val KEYLINE_WIDTH = 0.045f

        /** Same contour colors as the map engine (libs/drape_frontend/arrow3d.cpp). */
        const val KEYLINE_DAY = 0xDC141C28.toInt()
        const val KEYLINE_NIGHT = 0xE6E8F0FA.toInt()
        private const val GLASS = 0xFF151C27.toInt()
        private const val TAIL_LIGHT = 0xFF7A1F27.toInt()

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

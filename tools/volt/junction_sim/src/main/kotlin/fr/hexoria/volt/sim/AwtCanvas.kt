package fr.hexoria.volt.sim

import fr.hexoria.volt.ev.nav.junction.JunctionCanvas
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RadialGradientPaint
import java.awt.RenderingHints
import java.awt.font.TextAttribute
import java.awt.geom.AffineTransform
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage

/** Draws the junction view into an image, without a screen. */
class AwtCanvas(private val image: BufferedImage) : JunctionCanvas {
    private val g: Graphics2D = image.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
    }
    private val base = g.transform
    private val font = Font("Roboto", Font.PLAIN, 1).deriveFont(mapOf(TextAttribute.WEIGHT to TextAttribute.WEIGHT_BOLD))

    override fun polygon(xy: FloatArray, count: Int, color: Int) {
        val path = Path2D.Float()
        path.moveTo(xy[0], xy[1])
        for (i in 1 until count) path.lineTo(xy[2 * i], xy[2 * i + 1])
        path.closePath()
        g.paint = Color(color, true)
        g.fill(path)
    }

    override fun verticalGradient(top: Float, bottom: Float, from: Int, to: Int) {
        if (bottom <= top) return
        g.paint = GradientPaint(0f, top, Color(from, true), 0f, bottom, Color(to, true))
        g.fill(Rectangle2D.Float(0f, top, image.width.toFloat(), bottom - top))
    }

    override fun glow(x: Float, y: Float, radius: Float, color: Int) {
        if (radius <= 0f) return
        g.paint = RadialGradientPaint(x, y, radius, floatArrayOf(0f, 1f), arrayOf(Color(color, true), Color(color and 0xFFFFFF, true)))
        g.fill(Ellipse2D.Float(x - radius, y - radius, 2 * radius, 2 * radius))
    }

    override fun ellipse(x: Float, y: Float, rx: Float, ry: Float, color: Int) {
        g.paint = Color(color, true)
        g.fill(Ellipse2D.Float(x - rx, y - ry, 2 * rx, 2 * ry))
    }

    override fun transform(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) {
        g.transform(AffineTransform(a, b, c, d, e, f))
    }

    override fun restore() {
        g.transform = base
    }

    override fun roundRect(x: Float, y: Float, w: Float, h: Float, radius: Float, stroke: Float, color: Int) {
        g.paint = Color(color, true)
        val shape = RoundRectangle2D.Float(x, y, w, h, 2 * radius, 2 * radius)
        if (stroke > 0f) {
            g.stroke = BasicStroke(stroke)
            g.draw(shape)
        } else {
            g.fill(shape)
        }
    }

    override fun text(text: String, x: Float, y: Float, size: Float, color: Int) {
        g.paint = Color(color, true)
        g.fill(font.deriveFont(size).createGlyphVector(g.fontRenderContext, text).getOutline(x, y))
    }

    override fun textWidth(text: String, size: Float): Float =
        font.deriveFont(size).getStringBounds(text, g.fontRenderContext).width.toFloat()
}
